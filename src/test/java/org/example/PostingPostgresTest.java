package org.example;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.service.WorkbenchService;
import org.example.service.AccessService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.UUID;
import org.example.controller.TransferController;
import org.example.service.AccountService;
import org.example.service.DecisionService;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="WMS_TEST_PG",matches="true")
class PostingPostgresTest {
    @Test void isolatedPosting() {
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:5432/std_wms_ai",
                "postgres", System.getenv("WMS_TEST_PASSWORD"));
        var db=new JdbcTemplate(ds);
        var tx=new TransactionTemplate(new JdbcTransactionManager(ds));
        tx.executeWithoutResult(status->{
            status.setRollbackOnly();
            try {
                for(String table: new String[]{"wms_inventory","wms_inventory_location","wms_box","wms_box_slot",
                        "wms_job","wms_movement","wms_followup","wms_order_detail","wms_activity","wms_line_history","wms_reservation","wms_transfer_order","wms_transfer_request"}){
                    db.execute("CREATE TEMP TABLE "+table+" (LIKE public."+table+" INCLUDING ALL) ON COMMIT DROP");
                }
                db.execute("SET LOCAL search_path=pg_temp");
                for(String table:new String[]{"sys_tenant","sys_warehouse","sys_user","sys_role","sys_user_role","sys_role_menu","sys_tenant_menu","sys_menu"}){
                    db.execute("CREATE TEMP TABLE "+table+" ON COMMIT DROP AS SELECT * FROM public."+table);
                }
                db.update("INSERT INTO wms_inventory(tenant,warehouse,material_code,total_qty,reserved_qty,frozen_qty) VALUES('sztrial','WH001','TEST',10,2,1)");
                db.update("INSERT INTO wms_box VALUES('sztrial','WH001','B1','C1'),('sztrial','WH001','B2','C2')");
                db.update("INSERT INTO wms_box_slot VALUES('sztrial','WH001','B1',1,'TEST','L',10)");
                var service=new WorkbenchService(db,null);
                var access=new AccessService(db);
                var mapper=new ObjectMapper();
                var stale=mapper.createObjectNode().put("id",UUID.randomUUID().toString()).put("material","TEST")
                    .put("kind","OUT").put("lot","L").put("box","B1").put("slot",1).put("qty",1);
                access.enter("sztrial","WH001","operator","requester");
                stale.put("version",db.queryForObject("SELECT version FROM wms_inventory",Integer.class)).put("confirmed",true);
                assertThrows(ResponseStatusException.class,()->service.run("propose",stale));
                for(String kind:new String[]{"IN","OUT","MOVE","COUNT"}){
                    var n=stale.deepCopy().put("kind",kind).put("id",UUID.randomUUID().toString()).put("qty",kind.equals("COUNT")?7:2)
                            .put("dest","B2").put("destSlot",1);
                    access.enter("sztrial","WH001","operator","requester");
                    n.put("version",db.queryForObject("SELECT version FROM wms_inventory",Integer.class)).put("note","实盘");
                    service.run("post",n);
                    service.run("post",n);
                    assertEquals(db.queryForObject("SELECT total_qty FROM wms_inventory",Integer.class),
                            db.queryForObject("SELECT sum(qty) FROM wms_box_slot",Integer.class));
                }
                assertEquals(409,assertThrows(ResponseStatusException.class,()->service.run("post",stale)).getStatusCode().value());

                assertEquals(4,db.queryForObject("SELECT count(*) FROM wms_movement",Integer.class));
                assertEquals(9,db.queryForObject("SELECT total_qty FROM wms_inventory",Integer.class));
                var line=stale.deepCopy().put("orderNo","SO51").put("due","2026-12-31").put("qty",4);
                service.run("order",line);
                service.run("reserve",line.put("revision",1));
                assertEquals(6,db.queryForObject("SELECT reserved_qty FROM wms_inventory",Integer.class));
                assertThrows(ResponseStatusException.class,()->service.run("reserve",line));
                service.run("release",line.put("revision",2).put("qty",1));
                for(int qty:new int[]{3,1}){
                    line.put("qty",qty).put("revision",qty==3?3:4).put("id",UUID.randomUUID().toString())
                        .put("version",db.queryForObject("SELECT version FROM wms_inventory",Integer.class));
                    service.run("post",line);
                    service.run("post",line);
                }
                assertEquals(2,db.queryForObject("SELECT reserved_qty FROM wms_inventory",Integer.class));
                assertEquals(4,db.queryForObject("SELECT actual FROM wms_activity WHERE completed_day IS NOT NULL",Integer.class));
                service.run("order",line.put("kind","IN").put("orderNo","PO51"));
                service.run("post",line.put("revision",1).put("id",UUID.randomUUID().toString())
                    .put("version",db.queryForObject("SELECT version FROM wms_inventory",Integer.class)));
                assertEquals(6,db.queryForObject("SELECT total_qty FROM wms_inventory",Integer.class));
                service.run("order",line.put("kind","OUT").put("orderNo","SO52"));
                service.run("reserve",line);
                service.run("cancel",line.put("revision",2));
                assertEquals(2,db.queryForObject("SELECT reserved_qty FROM wms_inventory",Integer.class));
                var task=stale.deepCopy().put("decision","复核").put("due",java.time.LocalDate.now().toString()).put("outcome","已核对");
                service.run("track",task);
                service.run("close",task);
                assertEquals(409,assertThrows(ResponseStatusException.class,()->service.run("close",task)).getStatusCode().value());
                access.enter("sim37","WH001","admin","platform");
                db.update("INSERT INTO wms_inventory(tenant,warehouse,material_code,total_qty,reserved_qty,frozen_qty) VALUES('sim37','WH001','TEST',0,0,0),('sim37','WH002','TEST',7,2,1)");
                db.update("INSERT INTO wms_box VALUES('sim37','WH001','B1','C1'),('sim37','WH002','B2','C2')");
                db.update("INSERT INTO wms_box_slot VALUES('sim37','WH002','B2',1,'TEST','L',7)");
                var accounts=mock(AccountService.class);
                when(accounts.resolve("test")).thenReturn(AccessService.current());
                var plan=mock(DecisionService.Plan.class);
                when(plan.code()).thenReturn("TEST");
                when(plan.gap()).thenReturn(3L);
                when(plan.offers()).thenReturn(List.of(new DecisionService.Offer("WH002",3)));
                var decisions=mock(DecisionService.class);
                when(decisions.analyze("WH001")).thenReturn(new DecisionService.Result("sim37","WH001","","",List.of(plan),List.of()));
                var transfers=new TransferController(db,accounts,decisions);
                var req=new TransferController.Request("create","K51","WH002","TEST",3,0,null);
                transfers.submit("Bearer test",req);
                transfers.submit("Bearer test",req);
                assertEquals("READY",db.queryForObject("SELECT status FROM wms_transfer_order",String.class));
                long tid=db.queryForObject("SELECT request_id FROM wms_transfer_order",Long.class);
                assertThrows(ResponseStatusException.class,()->transfers.submit("Bearer test",
                    new TransferController.Request("create","duplicate","WH002","TEST",3,0,null)));
                var move=mapper.createObjectNode().put("transferId",tid).put("confirmed",true).put("box","B2").put("slot",1).put("lot","L").put("dest","missing").put("destSlot",1);
                var options=mapper.valueToTree(service.run("transferSlots",move));
                move.set("sourceVersion",options.get("sourceVersion"));
                move.set("version",options.get("version"));
                Object point=status.createSavepoint();
                assertThrows(ResponseStatusException.class,()->service.run("execute",move));
                status.rollbackToSavepoint(point);
                move.put("dest","B1");
                service.run("execute",move);
                service.run("execute",move);
                assertEquals(2,db.queryForObject("SELECT count(*) FROM wms_job WHERE transfer_id=? AND state='DONE'",Integer.class,tid));
                assertThrows(ResponseStatusException.class,()->transfers.submit("Bearer test",
                    new TransferController.Request("cancel",null,null,null,0,tid,null)));
                transfers.submit("Bearer test",new TransferController.Request("create","K52","WH002","TEST",1,0,null));
                long tid2=db.queryForObject("SELECT request_id FROM wms_transfer_order WHERE status='READY'",Long.class);
                transfers.submit("Bearer test",new TransferController.Request("cancel",null,null,null,0,tid2,null));
                assertEquals("CANCELLED",db.queryForObject("SELECT status FROM wms_transfer_order WHERE request_id=?",String.class,tid2));
                assertEquals(3,db.queryForObject("SELECT total_qty FROM wms_inventory WHERE tenant='sim37' AND warehouse='WH001'",Integer.class));
                assertEquals(4,db.queryForObject("SELECT total_qty FROM wms_inventory WHERE tenant='sim37' AND warehouse='WH002'",Integer.class));
            }catch(Exception e){throw new AssertionError(e);}
            finally{AccessService.clear();}
        });
    }
}
