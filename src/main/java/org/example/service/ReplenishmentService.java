package org.example.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class ReplenishmentService {
    private final InventoryService inventory;
    private final JdbcTemplate db;

    public ReplenishmentService(InventoryService inventory, JdbcTemplate db) {
        this.inventory = inventory;
        this.db = db;
    }

    public record Advice(String materialCode, String planDate, int availableQty, int dailyQty,
                         int safetyQty, int leadDays, long incoming7d, long suggestedQty, long peakGap) {}
    private record Plan(java.sql.Date date, int daily, int safety, int lead) {}

    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Advice query(String code) {
        Plan plan = db.query("""
                SELECT plan_date, daily_qty, safety_qty, lead_days FROM wms_supply_plan
                WHERE tenant=? AND warehouse=? AND material_code=? AND plan_date=CURRENT_DATE
                """, (rs, row) -> new Plan(rs.getDate(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)), AccessService.current().tenant(), AccessService.current().warehouse(), code)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        int available = inventory.queryInventory(code).getAvailableQty();
        long[] arrivals = new long[Math.max(7, plan.lead()) + 1];
        db.query("""
                SELECT arrival_day, quantity FROM wms_supply_receipt
                WHERE tenant=? AND warehouse=? AND material_code=? AND plan_date=? AND arrival_day<=?
                """, rs -> { arrivals[rs.getInt(1)] = rs.getLong(2); }, AccessService.current().tenant(), AccessService.current().warehouse(), code, plan.date(), arrivals.length - 1);
        long balance = available, gap = 0, incoming = 0;
        for (int day = 1; day < arrivals.length; day++) {
            balance -= plan.daily();
            // Consumption first. A day-end receipt cannot repair an earlier stockout.
            if (day <= plan.lead()) gap = Math.max(gap, -balance);
            balance += arrivals[day];
            if (day <= 7) incoming += arrivals[day];
        }
        long suggested = Math.max(0L, 7L * plan.daily() + plan.safety() - available - incoming);
        return new Advice(code, plan.date().toString(), available, plan.daily(), plan.safety(),
                plan.lead(), incoming, suggested, gap);
    }
}
