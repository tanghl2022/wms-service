package org.example.service;

import java.util.*;
import java.math.BigDecimal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import static org.example.service.InventoryHealth.*;

@Service
public class DecisionService {
    private final JdbcTemplate db;
    private final InventoryHealth health;
    public DecisionService(JdbcTemplate db, InventoryHealth health) {
        this.db=db;
        this.health=health;
    }
    public record Offer(String warehouse,long quantity) {}
    public record Plan(String code,BigDecimal value,long gap,List<Offer> offers,long remaining,
                       BigDecimal cost30,String category,Integer safety,Long safetyGap,Scenarios scenarios,List<Delay> delayCurve) {}
    public record Delay(long gap,long transferGap) {}
    public record Scenarios(long demand7,long noOrdersGap,long expeditedGap,long delayedGap,long delayedTransferGap) {}

    public static Scenarios scenarios(Item i,List<Receipt> orders,Delay twoDays) {
        long demand=(7L*i.demand30()+29)/30;
        long uncovered=Math.max(0,demand-i.available());
        long incoming=orders.stream().mapToLong(Receipt::quantity).sum();
        return new Scenarios(demand,uncovered,Math.max(0,uncovered-incoming),twoDays.gap(),twoDays.transferGap());
    }

    public static Delay delay(Item i,List<Receipt> orders,long transfer,int days) {
        var late=orders.stream().map(r->new Receipt(r.orderNo(),r.day()+days,r.quantity(),true)).toList();
        long delayed=risk(new Item(i.code(),i.available(),i.outbound30(),i.outboundCost30(),
            i.stockValueSum30(),i.demand30(),i.lots(),late)).peakGap();
        return new Delay(delayed,Math.max(0,delayed-transfer));
    }

    public static Map<String,String> classify(List<Item> items) {
        var result=new HashMap<String,String>();
        var ordered=items.stream().sorted(Comparator.comparing(Item::outboundCost30).reversed()).toList();
        BigDecimal total=ordered.stream().map(Item::outboundCost30).reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal cumulative=BigDecimal.ZERO,previous=null;
        String category="";
        for(Item item:ordered) {
            BigDecimal cost=item.outboundCost30();
            if(previous==null || previous.compareTo(cost)!=0) {
                category=total.signum()==0?"N":cumulative.compareTo(total.multiply(new BigDecimal("0.80")))<0?"A":
                    cumulative.compareTo(total.multiply(new BigDecimal("0.95")))<0?"B":"C";
            }
            result.put(item.code(),category);
            previous=cost;
            cumulative=cumulative.add(cost);
        }
        return result;
    }

    private Map<String,Integer> safety(String tenant,String warehouse,String day) {
        var levels=new HashMap<String,Integer>();
        db.query("SELECT material_code,safety_qty FROM wms_supply_plan WHERE tenant=? AND warehouse=? AND plan_date=?",
            r->{levels.put(r.getString(1),r.getInt(2));},tenant,warehouse,java.sql.Date.valueOf(day));
        return levels;
    }
    public record Result(String tenant,String warehouse,String day,String version,List<Plan> rows,List<String> unavailable) {}

    public Result analyze(String target) throws java.io.IOException {
        var p=AccessService.current();
        p.require("inventory:read");
        check(p.warehouse().equals(target));
        var main=health.snapshot(p.tenant(),target);
        var classes=classify(main.items());
        var levels=safety(p.tenant(),target,main.day());
        var sources=db.queryForList("""
            SELECT w.id FROM sys_user_role a JOIN sys_warehouse w ON w.tenant=a.tenant AND w.id=a.warehouse
            WHERE a.tenant=? AND a.user_id=? AND a.role_id=? AND w.enabled AND w.id<>? ORDER BY w.id
            """,String.class,p.tenant(),p.user(),p.role(),target);
        var missing=new ArrayList<String>();
        var donors=new TreeMap<String,Map<String,Long>>();
        for(String source:sources) {
            try {
                var snapshot=health.snapshot(p.tenant(),source);
                var supply=new HashMap<String,Long>();
                var minimum=safety(p.tenant(),source,snapshot.day());
                for(var item:snapshot.items()) {
                    var age=aging(item);
                    if(age.slowQty()>0 && item.demand30()==0)
                        supply.put(item.code(),(long)Math.min(age.slowQty(),Math.max(0,item.available()-minimum.getOrDefault(item.code(),0))));
                }
                donors.put(source,supply);
            } catch(java.io.IOException | IllegalArgumentException | ArithmeticException e) {
                missing.add(source);
            }
        }
        var rows=new ArrayList<Plan>();
        for(var item:main.items()) {
            var baseline=risk(item);
            long gap=baseline.peakGap(), remaining=gap;
            var offers=new ArrayList<Offer>();
            for(var entry:donors.entrySet()) {
                long qty=Math.min(remaining,entry.getValue().getOrDefault(item.code(),0L));
                if(qty>0) offers.add(new Offer(entry.getKey(),qty));
                remaining-=qty;
            }
            var amount=item.lots().stream().map(l->l.unitCost().multiply(BigDecimal.valueOf(l.quantity())))
                .reduce(BigDecimal.ZERO,BigDecimal::add);
            Integer floor=levels.get(item.code());
            var curve=new ArrayList<Delay>();
            for(int days=1;days<=7;days++)
                curve.add(delay(item,baseline.orders(),gap-remaining,days));
            rows.add(new Plan(item.code(),amount,gap,offers,remaining,item.outboundCost30(),classes.get(item.code()),
                floor,floor==null?null:Math.max(0L,(long)floor-item.available()),scenarios(item,baseline.orders(),curve.get(1)),curve));
        }
        return new Result(p.tenant(),target,main.day(),main.version(),rows,missing);
    }
}
