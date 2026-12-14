package org.example;

import org.example.controller.ProposalController;
import org.example.controller.ProposalController.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.example.controller.AdviceController;
import org.springframework.web.server.ResponseStatusException;
import org.example.service.InventoryService;
import org.example.exception.WmsBusinessException;
import static org.junit.jupiter.api.Assertions.*;

public class ReleaseTest {
    public static void main(String[] args) {
        new ReleaseTest().release();
        System.out.println("Release checks passed");
    }

    static Envelope sign(String id, String actor, Boolean approve) {
        try {
            var cmd = new Command(approve==null?"create":"decide",id,"T","W",actor,
                approve==null?"operator":"approver",System.currentTimeMillis()/1000+30,"M001",2,approve,"test");
            String payload = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(cmd);
            var mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec("x".repeat(32).getBytes(),"HmacSHA256"));
            return new Envelope(payload,java.util.HexFormat.of().formatHex(mac.doFinal(payload.getBytes())));
        } catch(Exception e) {throw new RuntimeException(e);}
    }

    @Test
    void release() {
        var app = new SpringApplication(Main.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        try (var ctx = app.run("--spring.config.name=isolated-test",
                "--spring.datasource.url=jdbc:h2:mem:release;MODE=MySQL",
                "--spring.datasource.driver-class-name=org.h2.Driver",
                "--spring.sql.init.mode=always",
                "--wms.advice.token=isolated",
                "--spring.sql.init.schema-locations=classpath:db/release/V1.sql,classpath:db/release/V3.sql,classpath:db/release/V4.sql,classpath:db/release/V25.sql",
                "--wms.tenant=T","--wms.warehouse=W","--wms.proposal.key="+"x".repeat(32),
                "--logging.level.root=WARN")) {
            var db = ctx.getBean(JdbcTemplate.class);
            var advice = ctx.getBean(AdviceController.class);
            db.update("insert into wms_sop values('F',1,'old','old',true),('F',2,'t','rule',true),('F',3,'draft','draft',false)");
            assertEquals(2, advice.sop("F","Bearer isolated").revision());
            assertThrows(ResponseStatusException.class, () -> advice.sop("F",""));
            assertThrows(ResponseStatusException.class, () -> advice.sop("unknown","Bearer isolated"));
            db.update("insert into wms_inventory(material_code,total_qty,reserved_qty,frozen_qty) values('M001',42,20,10)");
            db.update("insert into wms_inventory_location values('M001','A',null)");
            var inventory = ctx.getBean(InventoryService.class);
            db.update("insert into wms_inventory(material_code,total_qty,reserved_qty,frozen_qty) values('MAT001',100,0,0)");
            db.update("insert into wms_supply_plan values('MAT001',CURRENT_DATE,50,50,3),('M001','2000-01-01',1,0,1)");
            assertThrows(ResponseStatusException.class, () -> advice.replenish("M001","Bearer isolated"));
            var initial = advice.replenish("MAT001","Bearer isolated");
            assertEquals(300, initial.suggestedQty());
            assertEquals(50, initial.peakGap());
            db.update("insert into wms_supply_receipt values('MAT001',CURRENT_DATE,3,400)");
            var late = advice.replenish("MAT001","Bearer isolated");
            assertEquals(0, late.suggestedQty());
            assertEquals(50, late.peakGap());
            db.update("update wms_supply_receipt set arrival_day=1 where material_code='MAT001'");
            assertEquals(0, advice.replenish("MAT001","Bearer isolated").peakGap());
            assertEquals(12, inventory.queryStock("M001").getAvailableQty());
            assertEquals(42, inventory.queryInventoryDetail("M001").getTotalQty());
            assertNull(inventory.queryLocation("M001").getLocations().get(0).getQuantity());
            assertThrows(WmsBusinessException.class, () -> inventory.queryLocation("missing"));
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> db.update("update wms_inventory set frozen_qty=30 where material_code='M001'"));
            var api = ctx.getBean(ProposalController.class);
            assertThrows(ResponseStatusException.class,()->api.execute("create", new Envelope("{}","00")));
            for(String id:java.util.List.of("a","b","c","d"))
                assertEquals("WAITING_APPROVAL",api.execute("create",sign(id,"owner",null)).get("status"));
            assertThrows(ResponseStatusException.class,()->api.execute("decide",sign("a","owner",true)));
            assertEquals("REJECTED",api.execute("decide",sign("b","other",false)).get("status"));
            db.update("update wms_freeze_proposal set expires_at=0 where proposal_id='d'");
            assertEquals("EXPIRED",api.execute("decide",sign("d","other",true)).get("status"));
            for(int i=0;i<2;i++) assertEquals("APPROVED",api.execute("decide",sign("a","other",true)).get("status"));
            assertEquals("STALE",api.execute("decide",sign("c","other",true)).get("status"));
            assertEquals(10,inventory.queryStock("M001").getAvailableQty());
            assertEquals(1,db.queryForObject("select count(*) from wms_inventory_operation",Integer.class));
        }
    }
}
