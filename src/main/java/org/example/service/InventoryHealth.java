package org.example.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class InventoryHealth {
    public record Lot(int ageDays, int quantity, BigDecimal unitCost) {}
    public record Receipt(String orderNo, int day, int quantity, boolean confirmed) {}
    public record Item(String code, int available, int outbound30, BigDecimal outboundCost30,
                       BigDecimal stockValueSum30, int demand30, List<Lot> lots, List<Receipt> receipts) {}
    public record Snapshot(String tenant, String warehouse, String day, String version, List<Item> items) {}
    public record Aging(String code, int oldestDays, BigDecimal slowValue, int slowQty, BigDecimal turnover) {}
    public record Risk(String code, int available, int demand30, int firstDay, long peakGap,
                       String priority, List<Receipt> orders) {}
    public record Report(String tenant, String warehouse, String day, String version, List<?> rows) {}
    private final HealthData data;
    private final String file;
    private final ObjectMapper json;

    public InventoryHealth(HealthData data, ObjectMapper mapper, @Value("${wms.health.file:}") String file) {
        this.file = file;
        this.data = data;
        json = mapper.copy().enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES, DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES,
                DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
    }

    static void check(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid health snapshot");
    }

    public static Aging aging(Item i) {
        check(i.code.matches("[A-Za-z0-9_-]{1,64}") && i.available >= 0 && i.outbound30 >= 0 &&
              i.demand30 >= 0 && i.outboundCost30.signum() >= 0 && i.stockValueSum30.signum() >= 0);
        int oldest = 0, slow = 0, total = 0;
        BigDecimal amount = BigDecimal.ZERO;
        for (Lot lot : i.lots) {
            check(lot.ageDays >= 0 && lot.quantity > 0 && lot.unitCost.signum() >= 0);
            total = Math.addExact(total, lot.quantity);
            oldest = Math.max(oldest, lot.ageDays);
            if (lot.ageDays >= 90 && i.outbound30 == 0) {
                slow = Math.addExact(slow, lot.quantity);
                amount = amount.add(lot.unitCost.multiply(BigDecimal.valueOf(lot.quantity)));
            }
        }
        check(total >= i.available);
        BigDecimal turnover = i.stockValueSum30.signum() == 0 ? null :
            i.outboundCost30.multiply(BigDecimal.valueOf(30)).divide(i.stockValueSum30, 4, RoundingMode.HALF_UP);
        return new Aging(i.code, oldest, amount.setScale(2, RoundingMode.HALF_UP), slow, turnover);
    }

    public static Risk risk(Item i) {
        Aging age = aging(i);
        long[] arrivals = new long[8];
        var orders = new ArrayList<Receipt>();
        var seen = new HashSet<String>();
        for (Receipt r : i.receipts) {
            check(r.day > 0 && r.quantity > 0 && r.orderNo.matches("[A-Za-z0-9_-]{1,64}")
                  && seen.add(r.orderNo + ":" + r.day));
            if (r.confirmed && r.day <= 7) {
                arrivals[r.day] = Math.addExact(arrivals[r.day], r.quantity);
                orders.add(r);
            }
        }
        // Work in thirtieths to avoid rounding the daily demand.
        long balance = i.available * 30L, peak = 0;
        int first = 0;
        for (int d = 1; d <= 7; d++) {
            balance -= i.demand30;
            if (balance < 0 && first == 0) first = d;
            peak = Math.max(peak, -balance);
            balance = Math.addExact(balance, Math.multiplyExact(arrivals[d], 30L));
        }
        String priority = first > 0 ? (first <= 3 ? "P1" : "P2") : age.slowQty > 0 ? "P3" : "OK";
        return new Risk(i.code, i.available, i.demand30, first, (peak + 29)/30, priority, orders);
    }

    public Report query(String target, boolean aging) throws java.io.IOException {
        var actor = AccessService.current();
        check(actor.warehouse().equals(target));
        Snapshot s=snapshot(actor.tenant(),target);
        return report(s,aging);
    }

    Snapshot snapshot(String tenant,String warehouse) throws java.io.IOException {
        String source = file.replace("{tenant}", tenant).replace("{warehouse}", warehouse);
        Snapshot s;
        if(file.isBlank()) {
            var current=data.load(tenant,warehouse,LocalDate.now());
            try {
                byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(current));
                s=new Snapshot(tenant,warehouse,current.day,HexFormat.of().formatHex(digest),current.items);
            } catch(java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        } else s=json.readValue(Path.of(source).toFile(),Snapshot.class);
        check(tenant.equals(s.tenant) && warehouse.equals(s.warehouse) && LocalDate.now().toString().equals(s.day)
            && !s.version.isBlank() && !s.items.isEmpty() && s.items.stream().map(Item::code).distinct().count() == s.items.size());
        return s;
    }

    static Report report(Snapshot s,boolean aging) {
        List<?> rows = aging ? s.items.stream().map(InventoryHealth::aging)
                .sorted(Comparator.comparing(Aging::slowValue).reversed()).toList()
            : s.items.stream().map(InventoryHealth::risk).sorted(Comparator.comparing(Risk::priority)
                .thenComparingInt(Risk::firstDay)).toList();
        return new Report(s.tenant, s.warehouse, s.day, s.version, rows);
    }
}
