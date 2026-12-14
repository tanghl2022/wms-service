package org.example.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import static java.nio.charset.StandardCharsets.UTF_8;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/wms/proposal")
public class ProposalController {
    private final JdbcTemplate db;
    private final String key, tenant, warehouse;
    public ProposalController(JdbcTemplate db, @Value("${wms.proposal.key:}") String key,
            @Value("${wms.tenant:}") String tenant, @Value("${wms.warehouse:}") String warehouse) {
        this.db=db;
        this.key=key;
        this.tenant=tenant;
        this.warehouse=warehouse;
    }

    public record Envelope(String payload, String signature) {}
    public record Command(String action, String id, String tenant, String warehouse, String actor,
            String role, long exp, String material, int qty, Boolean approved, String remark) {}

    private static void check(boolean ok) {
        if (!ok) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }

    private Command verify(String action, Envelope body) {
        try {
            check(key.getBytes(UTF_8).length >= 32 && !tenant.isBlank() && !warehouse.isBlank());
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(UTF_8), "HmacSHA256"));
            check(MessageDigest.isEqual(mac.doFinal(body.payload.getBytes(UTF_8)),
                    HexFormat.of().parseHex(body.signature)));
            var c = new ObjectMapper().readValue(body.payload, Command.class);
            long now = Instant.now().getEpochSecond();
            check(c.exp > now && c.exp <= now+60 && tenant.equals(c.tenant) && warehouse.equals(c.warehouse)
                && action.equals(c.action) && c.actor.matches("[a-zA-Z0-9_-]{1,64}")
                && c.id.matches("[a-zA-Z0-9_-]{1,96}"));
            return c;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    @PostMapping("/inspect")
    public Map<String,Object> inspect(@RequestBody Envelope body) {
        Command c = verify("inspect", body);
        check("approver".equals(c.role) || "operator".equals(c.role));
        var rows = db.queryForList("SELECT * FROM wms_freeze_proposal WHERE proposal_id=?",c.id);
        check(rows.size()==1);
        var r = rows.get(0);
        check(tenant.equals(r.get("tenant")) && warehouse.equals(r.get("warehouse"))
                && c.id.equals(r.get("proposal_id")) && ("approver".equals(c.role) || c.actor.equals(r.get("requester"))));
        return Map.of("id",c.id,"material",r.get("material"),"quantity",r.get("qty"),
                "requester",r.get("requester"),"status",r.get("status"),"expires",r.get("expires_at"));
    }

    @PostMapping("/{action:create|decide}")
    @Transactional
    public Map<String,String> execute(@PathVariable("action") String action, @RequestBody Envelope body) {
        Command c = verify(action, body);
        boolean create = action.equals("create");
        check(create ? "operator".equals(c.role) && c.qty>0 && c.material!=null &&
                c.material.matches("[A-Za-z0-9_-]{1,64}") :
                "decide".equals(action) && "approver".equals(c.role) && c.approved!=null);
        var rows = db.queryForList("SELECT * FROM wms_freeze_proposal WHERE proposal_id=? FOR UPDATE", c.id);
        long now = Instant.now().getEpochSecond();
        if (rows.isEmpty()) {
            check(create);
            var stock = db.queryForList("SELECT version,total_qty-reserved_qty-frozen_qty AS avail FROM wms_inventory WHERE material_code=? FOR UPDATE", c.material);
            check(stock.size()==1 && ((Number)stock.get(0).get("avail")).longValue() >= c.qty);
            db.update("INSERT INTO wms_freeze_proposal(proposal_id,tenant,warehouse,requester,material,qty,stock_version,available,status,expires_at) VALUES(?,?,?,?,?,?,?,?,?,?)",
                c.id,tenant,warehouse,c.actor,c.material,c.qty,stock.get(0).get("version"),stock.get(0).get("avail"),"WAITING_APPROVAL",now+900);
            return Map.of("status","WAITING_APPROVAL","id",c.id);
        }
        var row = rows.get(0);
        check(c.id.equals(row.get("proposal_id")) && tenant.equals(row.get("tenant")) && warehouse.equals(row.get("warehouse")));
        String status = (String)row.get("status");
        int qty = ((Number)row.get("qty")).intValue();
        if (create) {
            check(c.actor.equals(row.get("requester")) && c.material.equals(row.get("material")) && qty==c.qty);
        } else {
            check(!c.actor.equalsIgnoreCase((String)row.get("requester")));
            if ("WAITING_APPROVAL".equals(status)) {
                if (((Number)row.get("expires_at")).longValue()<=now) status="EXPIRED";
                else if (!c.approved) status="REJECTED";
                else {
                    int updated = db.update("UPDATE wms_inventory SET frozen_qty=frozen_qty+?, version=version+1, update_time=CURRENT_TIMESTAMP WHERE material_code=? AND version=? AND total_qty-reserved_qty-frozen_qty=? AND total_qty-reserved_qty-frozen_qty>=?",
                        qty,row.get("material"),row.get("stock_version"),row.get("available"),qty);
                    status = updated==1 ? "APPROVED" : "STALE";
                    if (updated==1) db.update("INSERT INTO wms_inventory_operation(idempotency_key,operation_type,material_code,quantity,status) VALUES(?,?,?,?,?)",
                        "proposal-"+c.id,"FREEZE",row.get("material"),qty,"SUCCESS");
                }
                db.update("UPDATE wms_freeze_proposal SET reviewer=?,remark=?,status=?,decided_at=CURRENT_TIMESTAMP WHERE proposal_id=?",
                    c.actor,c.remark,status,c.id);
            } else check(c.actor.equals(row.get("reviewer")) && !("APPROVED".equals(status) && !c.approved)
                    && !("REJECTED".equals(status) && c.approved));
        }
        return Map.of("status",status,"id",c.id);
    }
}
