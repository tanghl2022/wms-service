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
        new ReleaseTest().classification();
        new ReleaseTest().healthBoundaries();
        new ReleaseTest().release();
        System.out.println("Release checks passed");
    }

    private org.example.service.InventoryHealth.Item item(String name,int cost) {
        return new org.example.service.InventoryHealth.Item(name,0,0,java.math.BigDecimal.valueOf(cost),
            java.math.BigDecimal.ZERO,0,java.util.List.of(),java.util.List.of());
    }

    @Test
    void classification() {
        var grades=org.example.service.DecisionService.classify(java.util.List.of(
            item("1",80),item("2",15),item("3",5)));
        assertEquals(java.util.Map.of("1","A","2","B","3","C"),grades);
        var tied=org.example.service.DecisionService.classify(java.util.List.of(
            item("1",75),item("2",10),item("3",10),item("4",5)));
        assertEquals("A",tied.get("3"));
        assertEquals("N",org.example.service.DecisionService.classify(java.util.List.of(item("1",0))).get("1"));
    }

    @Test
    void healthBoundaries() {
        var lots = java.util.List.of(new org.example.service.InventoryHealth.Lot(90, 3, java.math.BigDecimal.TEN));
        var receipts = java.util.List.of(new org.example.service.InventoryHealth.Receipt("PO", 3, 20, true));
        var item = new org.example.service.InventoryHealth.Item("M", 2, 0, java.math.BigDecimal.ZERO,
            java.math.BigDecimal.ZERO, 30, lots, receipts);
        var age = org.example.service.InventoryHealth.aging(item);
        assertEquals(3, age.slowQty());
        assertNull(age.turnover());
        var risk = org.example.service.InventoryHealth.risk(item);
        assertEquals("P1", risk.priority());
        assertEquals(3, risk.firstDay());
        assertEquals(1, risk.peakGap());
        assertEquals(new org.example.service.DecisionService.Scenarios(7,5,0,3,2),
            org.example.service.DecisionService.scenarios(item,risk.orders(),
                org.example.service.DecisionService.delay(item,risk.orders(),1,2)));
        assertEquals(2, org.example.service.DecisionService.delay(item,risk.orders(),1,1).gap());
        assertEquals(4, org.example.service.DecisionService.delay(item,risk.orders(),1,7).transferGap());
        var fractional = new org.example.service.InventoryHealth.Item("M", 1, 1, java.math.BigDecimal.TEN,
            java.math.BigDecimal.TEN, 8, lots, java.util.List.of());
        assertEquals(0, org.example.service.InventoryHealth.aging(fractional).slowQty());
        assertEquals(4, org.example.service.InventoryHealth.risk(fractional).firstDay());
        assertEquals("P2", org.example.service.InventoryHealth.risk(fractional).priority());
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
                "--spring.sql.init.schema-locations=classpath:db/release/V6_fresh.sql,classpath:db/release/V7_admin.sql,classpath:db/release/V8_knowledge.sql,classpath:db/release/V9_health.sql,classpath:db/release/V10_history.sql,classpath:db/release/V11_knowledge_access.sql,classpath:db/release/V14_operations.sql,classpath:db/release/V19_ai.sql,classpath:db/release/V24_business.sql",
                "--wms.tenant=T","--wms.warehouse=W","--wms.proposal.key="+"x".repeat(32),
                "--logging.level.root=WARN")) {
            var db = ctx.getBean(JdbcTemplate.class);
            AdminChecks.run(ctx);
            KnowledgeChecks.run(ctx);
            IterationChecks.run(ctx);
            String tenant="T", warehouse="W";
            AccessFixture.setup(db,tenant,warehouse);
            AccessFixture.setup(db,"B","W");
            var access = ctx.getBean(org.example.service.AccessService.class);
            assertThrows(ResponseStatusException.class, () -> access.enter("T","W","reader","approver"));
            db.update("insert into sys_warehouse values('T','W2','二号仓',true)");
            db.update("insert into sys_user_role values('T','W2','reader','reader')");
            db.update("insert into wms_inventory(tenant,warehouse,material_code,total_qty,reserved_qty,frozen_qty) values('B','W','M001',88,0,0),('T','W2','M001',66,0,0)");
            var scoped = ctx.getBean(InventoryService.class);
            access.enter("B","W","reader","reader");
            assertEquals(88,scoped.queryStock("M001").getAvailableQty());
            access.enter("T","W2","reader","reader");
            assertEquals(66,scoped.queryStock("M001").getAvailableQty());
            db.update("update sys_tenant set enabled=false where id='B'");
            assertThrows(ResponseStatusException.class, () -> access.enter("B","W","reader","reader"));
            assertThrows(ResponseStatusException.class, org.example.service.AccessService::current);
            access.enter("T","W","owner","operator");
            var advice = ctx.getBean(AdviceController.class);
            db.update("insert into wms_sop values(?,?,'F',1,'old','old',true),(?,?,'F',2,'t','rule',true),(?,?,'F',3,'draft','draft',false)", tenant, warehouse, tenant, warehouse, tenant, warehouse);
            assertEquals(2, advice.sop("F","Bearer isolated").revision());
            assertThrows(ResponseStatusException.class, () -> advice.sop("F",""));
            assertThrows(ResponseStatusException.class, () -> advice.sop("unknown","Bearer isolated"));
            db.update("insert into wms_inventory(tenant,warehouse,material_code,total_qty,reserved_qty,frozen_qty) values(?,?,'M001',42,20,10)", tenant, warehouse);
            db.update("insert into wms_inventory_location values(?,?,'M001','A',null)", tenant, warehouse);
            var inventory = ctx.getBean(InventoryService.class);
            db.update("insert into wms_inventory(tenant,warehouse,material_code,total_qty,reserved_qty,frozen_qty) values(?,?,'MAT001',100,0,0)", tenant, warehouse);
            db.update("insert into wms_supply_plan values(?,?,'MAT001',CURRENT_DATE,50,50,3),(?,?,'M001','2000-01-01',1,0,1)", tenant, warehouse, tenant, warehouse);
            assertThrows(ResponseStatusException.class, () -> advice.replenish("M001","Bearer isolated"));
            var initial = advice.replenish("MAT001","Bearer isolated");
            assertEquals(300, initial.suggestedQty());
            assertEquals(50, initial.peakGap());
            db.update("insert into wms_supply_receipt values(?,?,'MAT001',CURRENT_DATE,3,400)", tenant, warehouse);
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
                    () -> db.update("update wms_inventory set frozen_qty=30 where tenant='T' and warehouse='W' and material_code='M001'"));
            var api = ctx.getBean(ProposalController.class);
            assertThrows(ResponseStatusException.class,()->api.execute("create", new Envelope("{}","00")));
            for(String id:java.util.List.of("a","b","c","d"))
                assertEquals("WAITING_APPROVAL",api.execute("create",sign(id,"owner",null)).get("status"));
            assertThrows(ResponseStatusException.class,()->api.execute("decide",sign("a","owner",true)));
            access.enter("T","W","other","approver");
            assertEquals("REJECTED",api.execute("decide",sign("b","other",false)).get("status"));
            db.update("update wms_freeze_proposal set expires_at=0 where proposal_id='d'");
            assertEquals("EXPIRED",api.execute("decide",sign("d","other",true)).get("status"));
            for(int i=0;i<2;i++) assertEquals("APPROVED",api.execute("decide",sign("a","other",true)).get("status"));
            assertEquals("STALE",api.execute("decide",sign("c","other",true)).get("status"));
            assertEquals(10,inventory.queryStock("M001").getAvailableQty());
            assertEquals(1,db.queryForObject("select count(*) from wms_inventory_operation",Integer.class));
            access.enter("T","W2","reader","reader");
            assertEquals(66,inventory.queryStock("M001").getAvailableQty());
            assertTrue(inventory.queryLocation("M001").getLocations().isEmpty());
            org.example.service.AccessService.clear();
        }
    }
}
