package org.example;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/** Loopback-only contract fixture. No production configuration or data. */
public class ReleaseProvider {
    public static void main(String[] args) throws Exception {
        boolean lab = args.length == 1 && "--lab".equals(args[0]);
        String token = lab ? System.getenv("WMS_LAB_JAVA_TOKEN") : "fixture-only";
        if (token == null || token.isBlank()) throw new IllegalArgumentException("Missing lab token");
        try (var ctx = SpringApplication.run(Main.class,
                "--spring.config.name=isolated-provider", "--server.address=127.0.0.1", "--server.port=0",
                "--spring.datasource.url=jdbc:h2:mem:contract;MODE=MySQL",
                "--spring.datasource.driver-class-name=org.h2.Driver",
                "--wms.advice.token=" + token,
                "--spring.sql.init.mode=always",
                "--spring.sql.init.schema-locations=classpath:db/release/V6_fresh.sql,classpath:db/release/V7_admin.sql,classpath:db/release/V8_knowledge.sql,classpath:db/release/V9_health.sql,classpath:db/release/V10_history.sql,classpath:db/release/V11_knowledge_access.sql,classpath:db/release/V14_operations.sql,classpath:db/release/V19_ai.sql,classpath:db/release/V24_business.sql",
                lab ? "--wms.tenant=lab" : "--wms.tenant=T",lab ? "--wms.warehouse=demo" : "--wms.warehouse=W","--wms.proposal.key="+(lab?"":"x".repeat(32)),
                "--logging.level.root=WARN")) {
            var db = ctx.getBean(JdbcTemplate.class);
            String tenant=lab?"lab":"T", warehouse=lab?"demo":"W";
            AccessFixture.setup(db,tenant,warehouse);
            if (lab) {
                var admin=ctx.getBean(org.example.service.AdminService.class);
                admin.provision("sandbox","管理演示","A","admin","Demo-Admin-2026",true);
                var accounts=ctx.getBean(org.example.service.AccountService.class);
                var session=accounts.login("sandbox","admin","Demo-Admin-2026");
                admin.save(session.token(),"warehouses",new org.example.service.AdminService.Edit(
                    "B","二号仓",true,null,null,null,null,null,null,true));
                for(String[] pair:new String[][]{{"lab","demo"},{"sandbox","A"}}) {
                    db.update("INSERT INTO kb_base VALUES(?,?,?,true)",pair[0],pair[1],"仓储制度");
                    db.update("INSERT INTO kb_version(tenant,warehouse,base_id,title,rev,state,author,body) VALUES(?,?,?, ?,1,'live','demo',?)",pair[0],pair[1],"仓储制度","盘点示例","[{\"page\":1,\"enabled\":true,\"text\":\"演示制度：盘点差异须双人复核，并登记差异原因。\"}]");
                }
                admin.save(session.token(),"roles",new org.example.service.AdminService.Edit(
                    "reviewer","调拨复核",true,null,null,null,null,java.util.List.of("home","reviews"),null,true));
                for(String wh:new String[]{"A","B"}) admin.save(session.token(),"users",new org.example.service.AdminService.Edit(
                    "checker","调拨复核员",true,null,wh.equals("A")?"Demo-Check-2026":null,wh,"reviewer",null,null,wh.equals("A")));
                accounts.logout(session.token());
                db.update("insert into wms_inventory(tenant,warehouse,material_code,total_qty,reserved_qty,frozen_qty) values('sandbox','A','MAT001',130,20,10),('sandbox','A','MAT002',100,80,15),('sandbox','A','MAT003',0,0,0),('sandbox','A','MAT004',15,0,0),('sandbox','A','MAT005',5,0,0),('sandbox','B','MAT002',100,80,15)");
                org.example.service.AccessService.clear();
            }
            db.update("insert into wms_inventory(tenant,warehouse,material_code,total_qty,reserved_qty,frozen_qty) values(?,?,'MAT001',130,20,10)", tenant, warehouse);
            db.update("insert into wms_inventory_location values(?,?,'MAT001','A-01',null)", tenant, warehouse);
            db.update("insert into wms_supply_plan values(?,?,'MAT001',CURRENT_DATE,50,50,3)", tenant, warehouse);
            db.update("insert into wms_sop values(?,?,'F',2,'review','check',true)", tenant, warehouse);
            if (lab) {
                db.update("insert into wms_inventory(tenant,warehouse,material_code,total_qty,reserved_qty,frozen_qty) values(?,?,'MAT002',100,80,15),(?,?,'MAT003',0,0,0)", tenant, warehouse, tenant, warehouse);
                db.update("insert into wms_inventory_location values(?,?,'MAT002','B-01',100)", tenant, warehouse);
                db.update("insert into wms_supply_plan values(?,?,'MAT002',CURRENT_DATE,10,5,2)", tenant, warehouse);
                db.update("insert into wms_supply_receipt values(?,?,'MAT002',CURRENT_DATE,2,70)", tenant, warehouse);
                db.update("insert into wms_sop values(?,?,'FREEZE',1,'冻结核查','先核对冻结记录和业务单据。解除冻结须经审批。',true)", tenant, warehouse);
                db.update("insert into wms_sop values(?,?,'SUPPLY',2,'补货复核','先核查有效在途和到货前缺口，再由采购员复核计划。',true)", tenant, warehouse);
            }
            for(String[] pair:lab?new String[][]{{"sandbox","A"},{"lab","demo"}}:new String[][]{{tenant,warehouse}}) {
                var day=java.time.LocalDate.now();
                for(String kind:new String[]{"inbound","outbound","purchase","counting"}) {
                    db.update("INSERT INTO wms_activity VALUES(?,?,?,?,?,?,?,?,?,?)",pair[0],pair[1],kind,"D01","MAT001",
                        day.minusDays(4),day.minusDays(2),kind.equals("purchase")?null:day.minusDays(1),10,kind.equals("counting")?8:kind.equals("purchase")?0:10);
                }
            }
            if(lab) db.update("INSERT INTO wms_supply_plan VALUES('sandbox','A','MAT002',CURRENT_DATE,10,12,2)");
            if(lab) ctx.getBean(org.example.service.RiskMonitor.class).scan();
            int port = ((ServletWebServerApplicationContext) ctx).getWebServer().getPort();
            System.out.println("PROVIDER_PORT=" + port);
            Thread.sleep(lab ? 14400000L : 90000L);
        }
    }
}
