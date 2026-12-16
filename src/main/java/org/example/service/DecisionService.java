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
    public record Plan(String code,BigDecimal value,long gap,List<Offer> offers,long remaining) {}
    public record Result(String tenant,String warehouse,String day,String version,List<Plan> rows,List<String> unavailable) {}

    public Result analyze(String target) throws java.io.IOException {
        var p=AccessService.current();
        p.require("inventory:read");
        check(p.warehouse().equals(target));
        var main=health.snapshot(p.tenant(),target);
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
                for(var item:snapshot.items()) {
                    var age=aging(item);
                    if(age.slowQty()>0 && item.demand30()==0)
                        supply.put(item.code(),(long)Math.min(age.slowQty(),item.available()));
                }
                donors.put(source,supply);
            } catch(java.io.IOException | IllegalArgumentException | ArithmeticException e) {
                missing.add(source);
            }
        }
        var rows=new ArrayList<Plan>();
        for(var item:main.items()) {
            long gap=risk(item).peakGap(), remaining=gap;
            var offers=new ArrayList<Offer>();
            for(var entry:donors.entrySet()) {
                long qty=Math.min(remaining,entry.getValue().getOrDefault(item.code(),0L));
                if(qty>0) offers.add(new Offer(entry.getKey(),qty));
                remaining-=qty;
            }
            var amount=item.lots().stream().map(l->l.unitCost().multiply(BigDecimal.valueOf(l.quantity())))
                .reduce(BigDecimal.ZERO,BigDecimal::add);
            rows.add(new Plan(item.code(),amount,gap,offers,remaining));
        }
        return new Result(p.tenant(),target,main.day(),main.version(),rows,missing);
    }
}
