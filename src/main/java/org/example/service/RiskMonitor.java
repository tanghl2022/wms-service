package org.example.service;

import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import static org.example.service.InventoryHealth.*;

@Service
@EnableScheduling
public class RiskMonitor {
    private final JdbcTemplate db;
    private final InventoryHealth health;
    private final TransactionTemplate transaction;
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(RiskMonitor.class);

    public RiskMonitor(JdbcTemplate db,InventoryHealth health,TransactionTemplate transaction) {
        this.db=db;
        this.health=health;
        this.transaction=transaction;
    }

    @Scheduled(initialDelay=30000,fixedDelay=300000)
    public void scan() {
        var scopes=db.query("""
            SELECT t.id,w.id FROM sys_tenant t JOIN sys_warehouse w ON w.tenant=t.id
            WHERE t.enabled AND w.enabled
            """,(r,n)->new String[]{r.getString(1),r.getString(2)});
        for(var scope:scopes) {
            try { refresh(scope[0],scope[1]); }
            catch(HealthData.Unavailable ex) {
                log.warn("Health scan skipped for {}/{} reason={} lastDay={}",scope[0],scope[1],ex.issue,ex.lastDay);
            }
            catch(Exception ex) { log.warn("Health scan failed for {}/{} ({})",scope[0],scope[1],ex.getClass().getSimpleName()); }
        }
    }

    public void refresh(String tenant,String warehouse) {
        transaction.executeWithoutResult(tx->{
            var locks=db.queryForList("SELECT id FROM sys_warehouse WHERE tenant=? AND id=? AND enabled FOR UPDATE",tenant,warehouse);
            check(locks.size()==1);
            Snapshot snapshot;
            try { snapshot=health.snapshot(tenant,warehouse); }
            catch(java.io.IOException e) { throw new IllegalArgumentException("Missing snapshot",e); }
            var day=java.sql.Date.valueOf(snapshot.day());
            var existing=db.queryForList("SELECT version FROM wms_health_report WHERE tenant=? AND warehouse=? AND business_day=?",
                String.class,tenant,warehouse,day);
            if(existing.contains(snapshot.version())) return;
            int shortages=0;
            BigDecimal slow=BigDecimal.ZERO;
            var active=new HashSet<String>();
            for(var item:snapshot.items()) {
                var risk=risk(item);
                var age=aging(item);
                slow=slow.add(age.slowValue());
                if(risk.firstDay()>0) shortages++;
                if(risk.priority().equals("OK")) continue;
                active.add(item.code());
                var old=db.queryForList("""
                    SELECT id,priority,gap,slow_qty,state FROM wms_risk_event
                    WHERE tenant=? AND warehouse=? AND business_day=? AND material_code=? FOR UPDATE
                    """,tenant,warehouse,day,item.code());
                if(old.isEmpty()) {
                    db.update("""
                        INSERT INTO wms_risk_event(tenant,warehouse,business_day,material_code,priority,gap,slow_qty,state)
                        VALUES(?,?,?,?,?,?,?,'OPEN')
                        """,tenant,warehouse,day,item.code(),risk.priority(),risk.peakGap(),age.slowQty());
                } else {
                    var row=old.get(0);
                    if(!risk.priority().equals(row.get("priority")) || risk.peakGap()!=((Number)row.get("gap")).longValue()
                            || age.slowQty()!=((Number)row.get("slow_qty")).intValue() || "RESOLVED".equals(row.get("state")))
                        db.update("""
                            UPDATE wms_risk_event SET priority=?,gap=?,slow_qty=?,state='OPEN',owner_id=NULL,note=NULL,updated=CURRENT_TIMESTAMP
                            WHERE id=?
                            """,risk.priority(),risk.peakGap(),age.slowQty(),row.get("id"));
                }
            }
            var open=db.queryForList("""
                SELECT material_code FROM wms_risk_event WHERE tenant=? AND warehouse=? AND business_day=? AND state IN ('OPEN','CLAIMED')
                """,String.class,tenant,warehouse,day);
            for(var code:open) if(!active.contains(code)) db.update("""
                UPDATE wms_risk_event SET state='RESOLVED',updated=CURRENT_TIMESTAMP
                WHERE tenant=? AND warehouse=? AND business_day=? AND material_code=? AND state IN ('OPEN','CLAIMED')
                """,tenant,warehouse,day,code);
            db.update("DELETE FROM wms_health_report WHERE tenant=? AND warehouse=? AND business_day=?",tenant,warehouse,day);
            db.update("""
                INSERT INTO wms_health_report(tenant,warehouse,business_day,version,item_count,shortages,slow_amount)
                VALUES(?,?,?,?,?,?,?)
                """,tenant,warehouse,day,snapshot.version(),snapshot.items().size(),shortages,slow);
        });
    }
}
