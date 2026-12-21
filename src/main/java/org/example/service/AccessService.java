package org.example.service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class AccessService {
    public record Menu(String code, String section, String label, String permission) {}
    public record Profile(String tenant, String warehouse, String user, String role, String tenantName,
                          String warehouseName, String userName, String roleName, List<Menu> menus,
                          Set<String> permissions) {
        /** 作业复核人可看本仓，其余申请人限本人。调用方仍须校验库存读取权限。 */
        public boolean reviewJobs() {
            boolean review=permissions.contains("posting:approve");
            if(!review) require("posting:request");
            return review;
        }

        public void require(String permission) {
            if (!permissions.contains(permission)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    private static final ThreadLocal<Profile> ACTIVE = new ThreadLocal<>();
    private final JdbcTemplate db;
    public AccessService(JdbcTemplate db) { this.db = db; }

    public static Profile current() {
        var p = ACTIVE.get();
        if (p == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return p;
    }
    public static void clear() { ACTIVE.remove(); }

    public Profile enter(String tenant, String warehouse, String user, String role) {
        clear();
        for (var id : new String[]{tenant, warehouse, user, role})
            if (id == null || !id.matches("[a-zA-Z0-9_-]{1,64}"))
                throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return db.query("""
            SELECT t.id,w.id,u.id,r.id,t.label,w.label,u.label,r.label,m.code,m.section_name,m.label,m.permission_code
            FROM sys_user_role a
            JOIN sys_tenant t ON t.id=a.tenant
            JOIN sys_warehouse w ON w.tenant=t.id AND w.id=a.warehouse
            JOIN sys_user u ON u.tenant=t.id AND u.id=a.user_id
            JOIN sys_role r ON r.tenant=t.id AND r.id=a.role_id
            JOIN sys_role_menu rm ON rm.tenant=r.tenant AND rm.role_id=r.id
            JOIN sys_tenant_menu tm ON tm.tenant=t.id AND tm.menu_code=rm.menu_code
            JOIN sys_menu m ON m.code=tm.menu_code
            WHERE a.tenant=? AND a.warehouse=? AND a.user_id=? AND a.role_id=?
            AND t.enabled AND w.enabled AND u.enabled AND r.enabled AND m.enabled
            ORDER BY m.sort_order,m.code
            """, rs -> {
                if (!rs.next() || !tenant.equals(rs.getString(1)) || !warehouse.equals(rs.getString(2))
                    || !user.equals(rs.getString(3)) || !role.equals(rs.getString(4)))
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN);
                String tn=rs.getString(5), wn=rs.getString(6), un=rs.getString(7), rn=rs.getString(8);
                var menus = new java.util.ArrayList<Menu>();
                do {
                    menus.add(new Menu(rs.getString(9),rs.getString(10),rs.getString(11),rs.getString(12)));
                } while (rs.next());
                var profile = new Profile(tenant,warehouse,user,role,tn,wn,un,rn,List.copyOf(menus),
                    menus.stream().map(Menu::permission).collect(Collectors.toUnmodifiableSet()));
                ACTIVE.set(profile);
                return profile;
            }, tenant,warehouse,user,role);
    }
}
