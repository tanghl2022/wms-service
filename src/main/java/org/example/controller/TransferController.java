package org.example.controller;

import java.time.LocalDate;
import java.util.*;
import org.example.service.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/system/manage/transfers")
public class TransferController {
    private final JdbcTemplate db;
    private final AccountService accounts;
    private final DecisionService decisions;
    public TransferController(JdbcTemplate db,AccountService accounts,DecisionService decisions) {
        this.db=db;
        this.accounts=accounts;
        this.decisions=decisions;
    }
    public record Request(String action,String key,String source,String material,int qty,long id,String remark) {}
    public record Ticket(long id,String source,String material,int qty,String requester,String reviewer,
                         String state,String day,String remark,String orderState) {}
    private AccessService.Profile user(String auth,String grant) {
        if(!auth.startsWith("Bearer ")) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var p=accounts.resolve(auth.substring(7));
        p.require("inventory:read");
        p.require(grant);
        return p;
    }
    private static void check(boolean ok) {
        if(!ok) throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
    @GetMapping
    public List<Ticket> list(@RequestHeader("Authorization") String auth,@RequestParam(defaultValue="false") boolean review) {
        var p=user(auth,review?"transfer:approve":"transfer:request");
        return db.query("""
            SELECT r.id,r.source_id,r.material,r.qty,r.requester,r.reviewer,r.status,r.business_day,r.remark,o.status
            FROM wms_transfer_request r LEFT JOIN wms_transfer_order o ON r.id=o.request_id
            WHERE r.tenant=? AND r.warehouse=? AND (? OR r.requester=?)
            AND EXISTS(SELECT 1 FROM sys_user_role u JOIN sys_warehouse w ON u.tenant=w.tenant AND u.warehouse=w.id
                WHERE u.tenant=r.tenant AND u.user_id=? AND u.role_id=? AND u.warehouse=r.source_id AND w.enabled)
            ORDER BY CASE WHEN r.status='PENDING' THEN 0 ELSE 1 END,r.id DESC LIMIT 200
            """,(r,i)->new Ticket(r.getLong(1),r.getString(2),r.getString(3),r.getInt(4),r.getString(5),
                r.getString(6),r.getString(7),r.getString(8),r.getString(9),r.getString(10)),
                p.tenant(),p.warehouse(),review,p.user(),p.user(),p.role());
    }
    @PostMapping
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void submit(@RequestHeader("Authorization") String auth,@RequestBody Request request) throws java.io.IOException {
        boolean create="create".equals(request.action());
        var p=user(auth,create?"transfer:request":"transfer:approve");
        String t=p.tenant(),w=p.warehouse();
        // Serialize proposals across all destinations sharing the same donor stock.
        db.queryForObject("SELECT id FROM sys_tenant WHERE id=? FOR UPDATE",String.class,t);
        String source=request.source(),material=request.material();
        int qty=request.qty();
        if(create) {
            check(request.key()!=null && request.key().matches("[A-Za-z0-9_-]{1,64}") && qty>0);
            var old=db.queryForList("SELECT * FROM wms_transfer_request WHERE tenant=? AND warehouse=? AND requester=? AND request_key=?",
                t,w,p.user(),request.key());
            if(!old.isEmpty()) {
                var row=old.get(0);
                check(row.get("source_id").equals(source) && row.get("material").equals(material) && row.get("qty").equals(qty));
                return;
            }
        } else {
            check("approve".equals(request.action()) || "reject".equals(request.action()));
            check(request.remark()!=null && !request.remark().isBlank() && request.remark().length()<=500);
            var rows=db.queryForList("SELECT * FROM wms_transfer_request WHERE tenant=? AND warehouse=? AND id=? FOR UPDATE",t,w,request.id());
            check(rows.size()==1);
            var row=rows.get(0);
            check("PENDING".equals(row.get("status")) && !p.user().equalsIgnoreCase((String)row.get("requester")));
            source=(String)row.get("source_id");
            material=(String)row.get("material");
            qty=((Number)row.get("qty")).intValue();
            check(db.queryForObject("SELECT COUNT(*) FROM sys_user_role WHERE tenant=? AND user_id=? AND warehouse=? AND role_id=?",
                Integer.class,t,p.user(),source,p.role())==1);
            if(request.action().equals("reject")) {
                db.update("UPDATE wms_transfer_request SET status='REJECTED',reviewer=?,remark=?,decided=CURRENT_TIMESTAMP WHERE id=?",
                    p.user(),request.remark(),request.id());
                return;
            }
            check(LocalDate.now().toString().equals(row.get("business_day").toString()));
        }
        final String sku=material, donor=source;
        var plan=decisions.analyze(w).rows().stream().filter(r->r.code().equals(sku)).findFirst()
            .orElseThrow(()->new ResponseStatusException(HttpStatus.CONFLICT));
        long offered=plan.offers().stream().filter(r->r.warehouse().equals(donor)).mapToLong(DecisionService.Offer::quantity).sum();
        var active=db.queryForList("""
            SELECT warehouse,source_id,qty FROM wms_transfer_request WHERE tenant=? AND material=? AND id<>?
            AND ((status='PENDING' AND business_day=?) OR status='APPROVED')
            """,t,material,create?0:request.id(),LocalDate.now());
        long need=plan.gap();
        for(var row:active) {
            if(w.equals(row.get("warehouse"))) need-=((Number)row.get("qty")).intValue();
            if(source.equals(row.get("source_id"))) offered-=((Number)row.get("qty")).intValue();
        }
        check(qty<=offered && qty<=need);
        if(create) {
            db.update("""
                INSERT INTO wms_transfer_request(tenant,warehouse,source_id,material,qty,requester,status,business_day,request_key)
                VALUES(?,?,?,?,?,?,'PENDING',?,?)
                """,t,w,source,material,qty,p.user(),LocalDate.now(),request.key());
        } else {
            db.update("UPDATE wms_transfer_request SET status='APPROVED',reviewer=?,remark=?,decided=CURRENT_TIMESTAMP WHERE id=?",
                p.user(),request.remark(),request.id());
            db.update("INSERT INTO wms_transfer_order(request_id,status) VALUES(?,'READY')",request.id());
        }
    }
}
