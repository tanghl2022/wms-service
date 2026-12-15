package org.example;

import org.springframework.jdbc.core.JdbcTemplate;

final class AccessFixture {
    static void setup(JdbcTemplate db, String tenant, String warehouse) {
        db.update("INSERT INTO sys_tenant VALUES(?,?,true)",tenant,"示范企业");
        db.update("INSERT INTO sys_warehouse VALUES(?,?,?,true)",tenant,warehouse,"一号仓");
        db.update("INSERT INTO sys_tenant_menu SELECT ?,code FROM sys_menu",tenant);
        for (String role : new String[]{"reader","operator","approver","auditor"}) {
            db.update("INSERT INTO sys_role VALUES(?,?,?,true)",tenant,role,role);
            String extra = switch(role) {
                case "operator" -> "freeze:request";
                case "approver" -> "freeze:approve";
                case "auditor" -> "monitor:read";
                default -> "profile:read";
            };
            db.update("INSERT INTO sys_role_menu SELECT ?,?,code FROM sys_menu WHERE permission_code IN (?,?,?)",
                tenant,role,"profile:read",extra,role.equals("auditor") ? extra : "inventory:read");
        }
        for (String id : new String[]{"reader","u","one","two","owner","other","audit"}) {
            db.update("INSERT INTO sys_user VALUES(?,?,?,true)",tenant,id,id);
            String role = switch(id) {
                case "one","owner" -> "operator";
                case "two","other" -> "approver";
                case "audit" -> "auditor";
                default -> "reader";
            };
            db.update("INSERT INTO sys_user_role VALUES(?,?,?,?)",tenant,warehouse,id,role);
        }
    }
}
