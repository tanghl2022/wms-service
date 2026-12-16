package org.example.controller;

import java.util.*;
import org.example.service.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/system/manage")
public class OperationsController {
    private final AccountService accounts;
    private final JdbcTemplate db;
    private final RiskMonitor monitor;
    public OperationsController(AccountService accounts,JdbcTemplate db,RiskMonitor monitor) {
        this.accounts=accounts;
        this.db=db;
        this.monitor=monitor;
    }
    private AccessService.Profile user(String auth,String permission) {
        if(!auth.startsWith("Bearer ")) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var p=accounts.resolve(auth.substring(7));
        p.require(permission);
        p.require("inventory:read");
        return p;
    }
    public record Action(long id,String action,String note) {}
    @PostMapping("/inbox")
    public void handle(@RequestHeader("Authorization") String auth,@RequestBody Action action) {
        var p=user(auth,"admin:risk");
        if("scan".equals(action.action())) {
            try { monitor.refresh(p.tenant(),p.warehouse()); }
            catch(IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE); }
            return;
        }
        int updated;
        if("claim".equals(action.action())) updated=db.update("""
            UPDATE wms_risk_event SET owner_id=?,state='CLAIMED',updated=CURRENT_TIMESTAMP
            WHERE tenant=? AND warehouse=? AND id=? AND state='OPEN'
            """,p.user(),p.tenant(),p.warehouse(),action.id());
        else if("close".equals(action.action()) && action.note()!=null && !action.note().isBlank() && action.note().length()<=500)
            updated=db.update("""
                UPDATE wms_risk_event SET state='CLOSED',note=?,updated=CURRENT_TIMESTAMP
                WHERE tenant=? AND warehouse=? AND id=? AND state='CLAIMED' AND owner_id=?
                """,action.note(),p.tenant(),p.warehouse(),action.id(),p.user());
        else throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(updated!=1) throw new ResponseStatusException(HttpStatus.CONFLICT);
    }

    @GetMapping("/inbox")
    public Object inbox(@RequestHeader("Authorization") String auth) {
        var p=user(auth,"admin:risk");
        return db.query("""
            SELECT id,business_day,material_code,priority,gap,slow_qty,state,owner_id,note,updated FROM wms_risk_event
            WHERE tenant=? AND warehouse=? ORDER BY CASE WHEN state IN ('OPEN','CLAIMED') THEN 0 ELSE 1 END,
            business_day DESC,priority,id DESC LIMIT 300
            """,(r,i)->Map.of("id",r.getLong(1),"day",r.getString(2),"code",r.getString(3),"priority",r.getString(4),
                "gap",r.getLong(5),"slow",r.getInt(6),"state",r.getString(7),"owner",Objects.toString(r.getString(8),""),
                "note",Objects.toString(r.getString(9),""),"updated",r.getString(10)),p.tenant(),p.warehouse());
    }

    @GetMapping("/trends")
    public Object trends(@RequestHeader("Authorization") String auth) {
        var p=user(auth,"admin:reports");
        return db.query("""
            SELECT business_day,item_count,shortages,slow_amount,updated FROM wms_health_report
            WHERE tenant=? AND warehouse=? ORDER BY business_day DESC LIMIT 90
            """,(r,i)->Map.of("day",r.getString(1),"items",r.getInt(2),"shortages",r.getInt(3),
                "slow",r.getBigDecimal(4),"updated",r.getString(5)),p.tenant(),p.warehouse());
    }

    @GetMapping("/proposals")
    public Object proposals(@RequestHeader("Authorization") String auth) {
        var p=user(auth,"inventory:read");
        boolean reviewer=p.role().equals("approver");
        p.require(reviewer?"freeze:approve":"freeze:request");
        if(!reviewer && !p.role().equals("operator")) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return db.query("""
            SELECT proposal_id,requester,material,qty,status,expires_at,reviewer,remark FROM wms_freeze_proposal
            WHERE tenant=? AND warehouse=? AND (? OR requester=?) ORDER BY created_at DESC LIMIT 100
            """,(r,i)->Map.of("id",r.getString(1),"requester",r.getString(2),"material",r.getString(3),
                "qty",r.getInt(4),"status","WAITING_APPROVAL".equals(r.getString(5)) &&
                r.getLong(6)<=java.time.Instant.now().getEpochSecond()?"EXPIRED":r.getString(5),
                "reviewer",Objects.toString(r.getString(7),""),"remark",Objects.toString(r.getString(8),"")),
                p.tenant(),p.warehouse(),reviewer,p.user());
    }
}
