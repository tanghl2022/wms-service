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
                "--spring.sql.init.schema-locations=classpath:db/release/V1.sql,classpath:db/release/V3.sql,classpath:db/release/V4.sql,classpath:db/release/V25.sql",
                "--wms.tenant=T","--wms.warehouse=W","--wms.proposal.key="+(lab?"":"x".repeat(32)),
                "--logging.level.root=WARN")) {
            var db = ctx.getBean(JdbcTemplate.class);
            db.update("insert into wms_inventory(material_code,total_qty,reserved_qty,frozen_qty) values('MAT001',130,20,10)");
            db.update("insert into wms_inventory_location values('MAT001','A-01',null)");
            db.update("insert into wms_supply_plan values('MAT001',CURRENT_DATE,50,50,3)");
            db.update("insert into wms_sop values('F',2,'review','check',true)");
            if (lab) {
                db.update("insert into wms_inventory(material_code,total_qty,reserved_qty,frozen_qty) values('MAT002',100,80,15),('MAT003',0,0,0)");
                db.update("insert into wms_inventory_location values('MAT002','B-01',100)");
                db.update("insert into wms_supply_plan values('MAT002',CURRENT_DATE,10,5,2)");
                db.update("insert into wms_supply_receipt values('MAT002',CURRENT_DATE,2,70)");
                db.update("insert into wms_sop values('FREEZE',1,'冻结核查','先核对冻结记录和业务单据。解除冻结须经审批。',true)");
                db.update("insert into wms_sop values('SUPPLY',2,'补货复核','先核查有效在途和到货前缺口，再由采购员复核计划。',true)");
            }
            int port = ((ServletWebServerApplicationContext) ctx).getWebServer().getPort();
            System.out.println("PROVIDER_PORT=" + port);
            Thread.sleep(lab ? 14400000L : 90000L);
        }
    }
}
