package org.example.service;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.example.service.AccessService.Profile;
import static org.example.service.AccountService.*;

@Service
public class AdminService {
    public record Edit(String id,String label,Boolean enabled,String category,String password,
                       String warehouse,String role,List<String> menus,Integer sortOrder,Boolean create) {}
    private final JdbcTemplate db;
    private final AccountService accounts;
    private static final Set<String> PROTECTED = Set.of("platform","tenant_admin");
    private static final Map<String,String> TABLES = Map.of("users","sys_user","roles","sys_role",
        "warehouses","sys_warehouse","tenants","sys_tenant","dictionary","sys_dictionary","menus","sys_menu");

    public AdminService(JdbcTemplate db, AccountService accounts) {
        this.db=db;
        this.accounts=accounts;
    }

    private Profile authorize(String token,String page) {
        Profile p=accounts.resolve(token);
        boolean platform=page.equals("tenants")||page.equals("menus");
        if (!PROTECTED.contains(p.role()) || (platform && !"platform".equals(p.role())))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        p.require((platform?"platform:":"admin:")+page);
        return p;
    }
    private List<Map<String,Object>> list(String sql,Object...args) {
        return db.query(sql,(rs,n)->{
            Map<String,Object> row=new LinkedHashMap<>();
            var meta=rs.getMetaData();
            for(int i=1;i<=meta.getColumnCount();i++) {
                String key=meta.getColumnLabel(i).toLowerCase(Locale.ROOT);
                row.put(key, key.equals("enabled")||key.equals("succeeded") ? rs.getBoolean(i):rs.getObject(i));
            }
            return row;
        },args);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> load(String token,String page) {
        Profile p=authorize(token,page);
        String tenant=p.tenant();
        Map<String,Object> result=new HashMap<>();
        var rows=switch(page) {
            case "tenants" -> list("SELECT id,label,enabled FROM sys_tenant ORDER BY id");
            case "menus" -> list("SELECT code AS id,label,section_name AS category,permission_code,sort_order,enabled FROM sys_menu ORDER BY sort_order");
            case "operations","logins" -> list("""
                SELECT id,actor,warehouse,event_name,target,succeeded,occurred_at FROM sys_event
                WHERE tenant=? AND kind=? ORDER BY id DESC LIMIT 200
                """,tenant,page.equals("logins")?"login":"operation");
            case "dictionary" -> list("SELECT id,category,label,enabled FROM sys_dictionary WHERE tenant=? ORDER BY category,id",tenant);
            case "users","roles","warehouses" -> list("SELECT id,label,enabled FROM "+TABLES.get(page)+" WHERE tenant=? ORDER BY id",tenant);
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
        result.put("rows",rows);
        if (page.equals("users")) {
            result.put("warehouses",list("SELECT id,label FROM sys_warehouse WHERE tenant=? AND enabled ORDER BY id",tenant));
            result.put("roles",list("SELECT id,label FROM sys_role WHERE tenant=? AND enabled AND id NOT IN ('platform','tenant_admin') ORDER BY id",tenant));
            result.put("assignments",list("SELECT user_id,warehouse,role_id FROM sys_user_role WHERE tenant=? ORDER BY warehouse",tenant));
        }
        if (page.equals("roles")) {
            result.put("menus",list("""
                SELECT m.code,m.label,m.section_name FROM sys_menu m JOIN sys_tenant_menu t ON t.menu_code=m.code
                WHERE t.tenant=? AND m.enabled AND m.permission_code NOT LIKE 'admin:%'
                AND m.permission_code NOT LIKE 'platform:%' ORDER BY m.sort_order
                """,tenant));
            result.put("grants",list("SELECT role_id,menu_code FROM sys_role_menu WHERE tenant=?",tenant));
        }
        return result;
    }

    // Operator-only provisioning. Never mapped to a public registration endpoint.
    @Transactional
    public void provision(String tenant,String name,String warehouse,String user,String password,boolean platform) {
        id(tenant); id(warehouse); id(user);
        String role=platform?"platform":"tenant_admin";
        db.update("INSERT INTO sys_tenant VALUES(?,?,true)",tenant,name);
        db.update("INSERT INTO sys_warehouse VALUES(?,?,?,true)",tenant,warehouse,"默认仓");
        db.update("INSERT INTO sys_user VALUES(?,?,?,true)",tenant,user,"管理员");
        db.update("INSERT INTO sys_role VALUES(?,?,?,true)",tenant,role,platform?"平台管理员":"租户管理员");
        db.update("INSERT INTO sys_user_role VALUES(?,?,?,?)",tenant,warehouse,user,role);
        db.update("INSERT INTO sys_tenant_menu SELECT ?,code FROM sys_menu WHERE enabled AND (? OR permission_code NOT LIKE 'platform:%')",tenant,platform);
        db.update("""
            INSERT INTO sys_role_menu SELECT ?,?,code FROM sys_menu WHERE enabled AND
            (permission_code IN ('inventory:read','profile:read','transfer:request','transfer:approve') OR permission_code LIKE 'admin:%'
             OR (? AND permission_code LIKE 'platform:%'))
            """,tenant,role,platform);
        accounts.password(tenant,user,password);
    }

    @Transactional
    public void save(String token,String page,Edit edit) {
        Profile p=authorize(token,page);
        String t=p.tenant(), key=id(edit.id());
        String name=edit.label()==null?"":edit.label().trim();
        check(!name.isBlank() && name.length()<=128 && edit.enabled()!=null && edit.create()!=null);
        boolean add=edit.create(), enabled=edit.enabled();
        String table=TABLES.get(page);
        check(table!=null);
        switch(page) {
            case "tenants" -> {
                check(!key.equalsIgnoreCase(t));
                if (add) {
                    check(enabled);
                    provision(key,name,edit.warehouse(),"admin",edit.password(),false);
                } else {
                    check(db.update("UPDATE sys_tenant SET label=?,enabled=? WHERE id=?",name,enabled,key)==1);
                    if(!enabled) db.update("DELETE FROM sys_session WHERE tenant=?",key);
                }
            }
            case "menus" -> {
                // Page codes and permissions are tied to compiled routes, never arbitrary URLs.
                check(!add && name.length()<=64 && edit.category()!=null && !edit.category().isBlank()
                    && edit.category().length()<=64 && edit.sortOrder()!=null && edit.sortOrder()>=0);
                check(db.update("""
                    UPDATE sys_menu SET label=?,section_name=?,sort_order=?,enabled=?
                    WHERE code=? AND (permission_code NOT LIKE 'platform:%' OR ?)
                    """,name,edit.category(),edit.sortOrder(),enabled,key,enabled)==1);
            }
            case "dictionary" -> {
                String category=id(edit.category());
                if(add) db.update("INSERT INTO sys_dictionary VALUES(?,?,?,?,?)",t,category,key,name,enabled);
                else check(db.update("UPDATE sys_dictionary SET label=?,enabled=? WHERE tenant=? AND category=? AND id=?",
                    name,enabled,t,category,key)==1);
            }
            default -> {
                if (page.equals("roles")) check(!PROTECTED.contains(key.toLowerCase(Locale.ROOT)));
                if (page.equals("warehouses")) check(enabled || !key.equalsIgnoreCase(p.warehouse()));
                if (page.equals("users")) {
                    check(!key.equalsIgnoreCase(p.user()) && db.queryForObject("""
                        SELECT count(*) FROM sys_user_role WHERE tenant=? AND user_id=? AND role_id IN ('platform','tenant_admin')
                        """,Integer.class,t,key)==0);
                }
                if(add) db.update("INSERT INTO "+table+"(tenant,id,label,enabled) VALUES(?,?,?,?)",t,key,name,enabled);
                else check(db.update("UPDATE "+table+" SET label=?,enabled=? WHERE tenant=? AND id=?",name,enabled,t,key)==1);
                if(page.equals("warehouses")) {
                    if(add) db.update("INSERT INTO sys_user_role VALUES(?,?,?,?)",t,key,p.user(),p.role());
                    if(!enabled) db.update("DELETE FROM sys_session WHERE tenant=? AND warehouse=?",t,key);
                }
                if(page.equals("roles")) {
                    check(edit.menus()!=null && (!enabled || !edit.menus().isEmpty()));
                    db.update("DELETE FROM sys_role_menu WHERE tenant=? AND role_id=?",t,key);
                    for(String menu:new HashSet<>(edit.menus())) {
                        check(db.update("""
                            INSERT INTO sys_role_menu SELECT ?,?,m.code FROM sys_menu m
                            JOIN sys_tenant_menu tm ON tm.menu_code=m.code AND tm.tenant=?
                            WHERE m.code=? AND m.enabled AND m.permission_code NOT LIKE 'platform:%'
                            AND m.permission_code NOT LIKE 'admin:%'
                            """,t,key,t,id(menu))==1);
                    }
                    db.update("DELETE FROM sys_session WHERE tenant=? AND role_id=?",t,key);
                }
                if(page.equals("users")) {
                    if(add || (edit.password()!=null && !edit.password().isEmpty())) accounts.password(t,key,edit.password());
                    if(!enabled) db.update("DELETE FROM sys_session WHERE tenant=? AND user_id=?",t,key);
                    if(add || (edit.warehouse()!=null && !edit.warehouse().isBlank())) {
                        String w=id(edit.warehouse());
                        db.update("DELETE FROM sys_user_role WHERE tenant=? AND warehouse=? AND user_id=?",t,w,key);
                        if(add || (edit.role()!=null && !edit.role().isBlank())) {
                            String role=id(edit.role());
                            check(!PROTECTED.contains(role.toLowerCase(Locale.ROOT)));
                            check(db.update("""
                                INSERT INTO sys_user_role SELECT ?,w.id,?,r.id FROM sys_warehouse w
                                JOIN sys_role r ON r.tenant=w.tenant WHERE w.tenant=? AND w.id=? AND w.enabled
                                AND r.id=? AND r.enabled AND r.id NOT IN ('platform','tenant_admin')
                                """,t,key,t,w,role)==1);
                        }
                    }
                }
            }
        }
        String target=key;
        if(page.equals("users") && edit.warehouse()!=null) target+="/"+edit.warehouse()+"/"+Objects.toString(edit.role(),"");
        if(page.equals("dictionary")) target=edit.category()+"/"+key;
        accounts.event(t,p.warehouse(),p.user(),"operation",(add?"新增":enabled?"更新":"停用")+" "+page,target,true);
    }
}
