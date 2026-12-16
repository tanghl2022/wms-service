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
                        "wms_job","wms_movement","wms_followup"}){
                    db.execute("CREATE TEMP TABLE "+table+" (LIKE public."+table+" INCLUDING ALL) ON COMMIT DROP");
                }
                db.execute("SET LOCAL search_path=pg_temp");
                for(String table:new String[]{"sys_tenant","sys_warehouse","sys_user","sys_role","sys_user_role","sys_role_menu","sys_tenant_menu","sys_menu"}){
                    db.execute("CREATE TEMP VIEW "+table+" AS SELECT * FROM public."+table);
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
                service.run("propose",stale);
                for(String kind:new String[]{"IN","OUT","MOVE","COUNT"}){
                    var n=stale.deepCopy().put("kind",kind).put("id",UUID.randomUUID().toString()).put("qty",kind.equals("COUNT")?7:2)
                            .put("dest","B2").put("destSlot",1);
                    access.enter("sztrial","WH001","operator","requester");
                    service.run("propose",n);
                    service.run("propose",n);
                    assertEquals(403,assertThrows(ResponseStatusException.class,()->service.run("approve",n)).getStatusCode().value());
                    access.enter("sztrial","WH001","reviewer","reviewer");
                    service.run("approve",n);
                    service.run("approve",n);
                    assertEquals(db.queryForObject("SELECT total_qty FROM wms_inventory",Integer.class),
                            db.queryForObject("SELECT sum(qty) FROM wms_box_slot",Integer.class));
                }
                assertEquals(409,assertThrows(ResponseStatusException.class,()->service.run("approve",stale)).getStatusCode().value());
                service.run("reject",stale);
                assertEquals(4,db.queryForObject("SELECT count(*) FROM wms_movement",Integer.class));
                assertEquals(9,db.queryForObject("SELECT total_qty FROM wms_inventory",Integer.class));
                var task=stale.deepCopy().put("decision","复核").put("due",java.time.LocalDate.now().toString()).put("outcome","已核对");
                service.run("track",task);
                service.run("close",task);
                assertEquals(409,assertThrows(ResponseStatusException.class,()->service.run("close",task)).getStatusCode().value());
            }catch(Exception e){throw new AssertionError(e);}
            finally{AccessService.clear();}
        });
    }
}
