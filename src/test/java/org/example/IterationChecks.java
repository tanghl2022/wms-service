package org.example;

import java.time.LocalDate;
import java.util.*;
import org.example.controller.*;
import org.example.service.*;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

final class IterationChecks {
    static void run(ApplicationContext ctx) {
        try { verify(ctx); }
        catch(Exception ex) { throw new AssertionError(ex); }
        finally { AccessService.clear(); }
    }

    static void verify(ApplicationContext ctx) throws Exception {
        var db=ctx.getBean(JdbcTemplate.class);
        var access=ctx.getBean(AccessService.class);
        var account=ctx.getBean(AccountService.class);
        var mapper=ctx.getBean(com.fasterxml.jackson.databind.ObjectMapper.class);
        var today=LocalDate.now();
        for(String w:List.of("A","B")) {
            int qty=w.equals("A")?1:8;
            db.update("INSERT INTO wms_inventory(tenant,warehouse,material_code,total_qty,reserved_qty,frozen_qty) VALUES('demo7',?,'TEST',?,0,0)",w,qty);
            db.update("INSERT INTO wms_health_release VALUES('demo7',?,?,'test',1,?)",w,today,w.equals("A")?1:0);
            db.update("INSERT INTO wms_health_lot VALUES('demo7',?,?,'TEST','L',?,?,10)",w,today,today.minusDays(90),qty);
            for(int i=0;i<30;i++) db.update("INSERT INTO wms_health_day VALUES('demo7',?,?,'TEST',0,0,10,?)",w,today.minusDays(i),w.equals("A")?2:0);
        }
        db.update("INSERT INTO wms_health_order VALUES('demo7','A',?,'TEST','PO',?,2,true)",today,today.plusDays(2));
        var data=ctx.getBean(HealthData.class);
        var health=new InventoryHealth(data,mapper,"");
        var monitor=new RiskMonitor(db,health,ctx.getBean(TransactionTemplate.class));
        var operations=new OperationsController(account,db,monitor);
        var history=ctx.getBean(HistoryController.class);
        var session=account.login("demo7","root","fixture-only-strong");
        String a="Bearer "+session.token();
        assertEquals("A",session.profile().warehouse());
        access.enter("demo7","A","root","platform");
        var result=new DecisionService(db,health).analyze("A");
        var plan=result.rows().get(0);
        assertEquals(11,plan.gap());
        assertEquals(8,plan.offers().get(0).quantity());
        assertEquals(3,plan.remaining());
        assertThrows(IllegalArgumentException.class,()->health.query("B",true));
        assertEquals(result.version(),health.query("A",true).version());
        var kb=ctx.getBean(KnowledgeController.class);
        var body=mapper.createObjectNode().put("base","制度");
        body.putArray("roles").add("platform");
        kb.run("acl",body);
        db.update("UPDATE sys_role SET enabled=true WHERE tenant='demo7' AND id='staff'");
        db.update("INSERT INTO sys_role_menu VALUES('demo7','staff','home')");
        access.enter("demo7","A","test","staff");
        assertEquals("[]",kb.run("corpus",body).toString());
        assertThrows(ResponseStatusException.class,()->kb.run("acl",body));
        monitor.refresh("demo7","A");
        monitor.refresh("demo7","A");
        var inbox=(List<?>)operations.inbox(a);
        assertEquals(1,inbox.size());
        long id=(Long)((Map<?,?>)inbox.get(0)).get("id");
        var claim=new OperationsController.Action(id,"claim",null);
        operations.handle(a,claim);
        assertThrows(ResponseStatusException.class,()->operations.handle(a,claim));
        operations.handle(a,new OperationsController.Action(id,"close","已核对"));
        assertTrue(operations.inbox(a).toString().contains("CLOSED"));
        assertEquals(1,((List<?>)operations.trends(a)).size());
        history.append(a,new HistoryController.Turn("test","one","问题","回答",null));
        assertEquals("回答",history.recent(a).get(0).answer());
        String other="Bearer "+account.change(session.token(),"B","platform").token();
        assertTrue(history.recent(other).isEmpty());
        assertThrows(ResponseStatusException.class,()->history.recent(a));
        assertEquals(0,((List<?>)operations.inbox(other)).size());
        assertThrows(ResponseStatusException.class,()->operations.handle(other,claim));
        assertThrows(ResponseStatusException.class,()->operations.proposals(other));
        String restored="Bearer "+account.change(other.substring(7),"A","platform").token();
        assertEquals(1,history.recent(restored).size());
        db.update("DELETE FROM wms_health_day WHERE tenant='demo7' AND warehouse='B' AND business_day=?",today);
        assertEquals(HealthData.Issue.HEALTH_HISTORY,
            assertThrows(HealthData.Unavailable.class,()->data.load("demo7","B",today)).issue);
        var stale=assertThrows(HealthData.Unavailable.class,()->data.load("demo7","B",today.plusDays(1)));
        assertEquals(HealthData.Issue.HEALTH_STALE,stale.issue);
        assertEquals(today,stale.lastDay);
        assertEquals(HealthData.Issue.HEALTH_MISSING,
            assertThrows(HealthData.Unavailable.class,()->data.load("other","B",today.plusDays(1))).issue);
        assertEquals(List.of("B"),new DecisionService(db,health).analyze("A").unavailable());
        benchmark(db,data,today);
    }

    // Synthetic H2 only. Report elapsed time without environment-dependent thresholds.
    private static void benchmark(JdbcTemplate db,HealthData data,LocalDate today) {
        db.update("INSERT INTO sys_warehouse VALUES('demo7','PERF','性能样本',true)");
        db.update("""
            INSERT INTO wms_inventory(tenant,warehouse,material_code,total_qty,reserved_qty,frozen_qty)
            SELECT 'demo7','PERF',CONCAT('SKU',X),30,0,0 FROM SYSTEM_RANGE(1,1000)
            """);
        db.update("""
            INSERT INTO wms_health_lot SELECT 'demo7','PERF',?,material_code,'L',?,30,1
            FROM wms_inventory WHERE tenant='demo7' AND warehouse='PERF'
            """,today,today.minusDays(30));
        for(int n=0;n<30;n++) db.update("""
            INSERT INTO wms_health_day SELECT 'demo7','PERF',?,material_code,1,1,30,1
            FROM wms_inventory WHERE tenant='demo7' AND warehouse='PERF'
            """,today.minusDays(n));
        db.update("INSERT INTO wms_health_release VALUES('demo7','PERF',?,'perf',1000,0)",today);
        long start=System.nanoTime();
        var sample=data.load("demo7","PERF",today);
        assertEquals(1000,sample.items().size());
        assertTrue(sample.items().stream().allMatch(i->i.demand30()==30 && InventoryHealth.risk(i).firstDay()==0));
        System.out.println("H2 / 1000 SKUs / 30000 daily rows / load and risk ms: "+(System.nanoTime()-start)/1_000_000);
    }
}
