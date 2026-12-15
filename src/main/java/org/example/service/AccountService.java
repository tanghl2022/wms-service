package org.example.service;

import java.security.*;
import java.time.Instant;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.example.service.AccessService.Profile;

@Service
public class AccountService {
    private final JdbcTemplate db;
    private final AccessService access;
    private final SecureRandom random = new SecureRandom();
    public record Choice(String warehouse, String label, String role) {}
    public record Login(String token, Profile profile, List<Choice> choices) {}

    public AccountService(JdbcTemplate db, AccessService access) {
        this.db = db;
        this.access = access;
    }

    static void check(boolean ok) {
        if (!ok) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
    static String id(String s) {
        check(s != null && s.matches("[A-Za-z0-9_-]{1,64}"));
        return s;
    }
    private static long now() { return Instant.now().getEpochSecond(); }
    private String secret() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
    private static String digest(String token) {
        if (token == null || !token.matches("ws_[0-9a-f]{64}"))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
    private byte[] derive(String password, String salt) {
        var spec = new PBEKeySpec(password.toCharArray(), HexFormat.of().parseHex(salt),600000,256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
        finally { spec.clearPassword(); }
    }
    void password(String tenant, String user, String password) {
        check(password != null && password.length() >= 12 && password.length() <= 128 && !password.isBlank());
        String salt = secret();
        db.update("DELETE FROM sys_session WHERE tenant=? AND user_id=?",tenant,user);
        db.update("DELETE FROM sys_password WHERE tenant=? AND user_id=?",tenant,user);
        db.update("INSERT INTO sys_password(tenant,user_id,salt,verifier) VALUES(?,?,?,?)",
            tenant,user,salt,HexFormat.of().formatHex(derive(password,salt)));
    }
    void event(String tenant,String warehouse,String user,String kind,String action,String target,boolean ok) {
        db.update("INSERT INTO sys_event(tenant,warehouse,actor,kind,event_name,target,succeeded) VALUES(?,?,?,?,?,?,?)",
            tenant,warehouse,user,kind,action,target,ok);
    }
    public Profile resolve(String token) {
        return db.query("SELECT tenant,warehouse,user_id,role_id FROM sys_session WHERE digest=? AND expires_at>?",
            rs -> {
                if (!rs.next()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
                return access.enter(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4));
            },digest(token),now());
    }
    private List<Choice> choices(String tenant,String user) {
        return db.query("""
            SELECT DISTINCT w.id,w.label,r.id FROM sys_user_role a
            JOIN sys_warehouse w ON w.tenant=a.tenant AND w.id=a.warehouse
            JOIN sys_role r ON r.tenant=a.tenant AND r.id=a.role_id
            JOIN sys_role_menu rm ON rm.tenant=a.tenant AND rm.role_id=r.id
            JOIN sys_menu m ON m.code=rm.menu_code
            WHERE a.tenant=? AND a.user_id=? AND r.enabled AND w.enabled AND m.enabled ORDER BY w.id,r.id
            """,(rs,n)->new Choice(rs.getString(1),rs.getString(2),rs.getString(3)),tenant,user);
    }
    private Login issue(String tenant, String user, Choice c, List<Choice> choices) {
        Profile profile = access.enter(tenant,c.warehouse,user,c.role);
        String token = "ws_"+secret();
        db.update("INSERT INTO sys_session VALUES(?,?,?,?,?,?)",digest(token),tenant,c.warehouse,user,c.role,now()+28800);
        return new Login(token,profile,choices);
    }
    @Transactional(noRollbackFor=ResponseStatusException.class)
    public Login login(String tenant,String user,String password) {
        id(tenant); id(user);
        check(password != null && password.length()<=128);
        var auth = db.query("""
            SELECT p.salt,p.verifier,p.locked_until,t.id,u.id FROM sys_password p
            JOIN sys_tenant t ON t.id=p.tenant JOIN sys_user u ON u.tenant=p.tenant AND u.id=p.user_id
            WHERE p.tenant=? AND p.user_id=? AND t.enabled AND u.enabled FOR UPDATE
            """,rs -> {
                boolean found=rs.next();
                byte[] hash = derive(password,found?rs.getString(1):secret());
                return found && tenant.equals(rs.getString(4)) && user.equals(rs.getString(5))
                    && rs.getLong(3)<=now() && MessageDigest.isEqual(hash,HexFormat.of().parseHex(rs.getString(2)));
            },tenant,user);
        List<Choice> list = auth ? choices(tenant,user) : List.of();
        if (list.isEmpty()) {
            db.update("""
                UPDATE sys_password SET locked_until=CASE WHEN failures>=4 THEN ? ELSE 0 END,
                failures=CASE WHEN failures>=4 THEN 0 ELSE failures+1 END
                WHERE tenant=? AND user_id=? AND locked_until<=?
                """,now()+900,tenant,user,now());
            event(tenant,"-",user,"login","登录","-",false);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        db.update("UPDATE sys_password SET failures=0,locked_until=0 WHERE tenant=? AND user_id=?",tenant,user);
        db.update("DELETE FROM sys_session WHERE tenant=? AND user_id=? AND expires_at<=?",tenant,user,now());
        Login result = issue(tenant,user,list.get(0),list);
        event(tenant,result.profile.warehouse(),user,"login","登录",result.profile.role(),true);
        return result;
    }
    @Transactional
    public Login change(String token,String warehouse,String role) {
        Profile p=resolve(token);
        var options=choices(p.tenant(),p.user());
        var choice=options.stream().filter(c->c.warehouse.equals(warehouse)&&c.role.equals(role))
            .findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.FORBIDDEN));
        check(db.update("DELETE FROM sys_session WHERE digest=?",digest(token))==1);
        var result=issue(p.tenant(),p.user(),choice,options);
        event(p.tenant(),p.warehouse(),p.user(),"operation","切换仓库",warehouse+"/"+role,true);
        return result;
    }
    @Transactional
    public void logout(String token) {
        var key=digest(token);
        db.update("""
            INSERT INTO sys_event(tenant,warehouse,actor,kind,event_name,target,succeeded)
            SELECT tenant,warehouse,user_id,'login','退出',role_id,true FROM sys_session WHERE digest=?
            """,key);
        db.update("DELETE FROM sys_session WHERE digest=?",key);
    }
}
