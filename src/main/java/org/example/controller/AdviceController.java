package org.example.controller;

import static org.example.service.AccessService.current;
import org.example.service.HealthData;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/wms/advice")
public class AdviceController {
    private final org.example.service.DecisionService decisions;
    private final JdbcTemplate db;
    private final org.example.service.InventoryHealth health;
    private final String token;
    private final org.example.service.ReplenishmentService replenishment;

    public AdviceController(org.example.service.DecisionService decisions, org.example.service.InventoryHealth health, JdbcTemplate db, @Value("${wms.advice.token:}") String token,
                            org.example.service.ReplenishmentService replenishment) {
        this.replenishment = replenishment;
        this.db = db;
        this.decisions = decisions;
        this.health = health;
        this.token = token;
    }

    private void authorize(String authorization) {
        if (token.isBlank() || !MessageDigest.isEqual(
                ("Bearer " + token).getBytes(StandardCharsets.UTF_8),
                authorization.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    /** 仅返回受控健康数据诊断，保留原 503 失败语义。 */
    @ExceptionHandler(HealthData.Unavailable.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public java.util.Map<String,String> unavailable(HealthData.Unavailable ex) {
        if(ex.lastDay==null) return java.util.Map.of("error",ex.issue.name());
        return java.util.Map.of("error",ex.issue.name(),"lastDay",ex.lastDay.toString());
    }

    @GetMapping("/{kind:aging|shortage}/{warehouse}")
    public org.example.service.InventoryHealth.Report health(@PathVariable String kind, @PathVariable String warehouse,
            @RequestHeader(value="Authorization", defaultValue="") String authorization) {
        authorize(authorization);
        try {
            return health.query(warehouse, kind.equals("aging"));
        } catch (HealthData.Unavailable ex) {
            throw ex;
        } catch (java.io.IOException | IllegalArgumentException | ArithmeticException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }
    @GetMapping("/decisions/{warehouse}")
    public Object decisions(@PathVariable String warehouse,@RequestHeader("Authorization") String auth) {
        authorize(auth);
        try { return decisions.analyze(warehouse); }
        catch(java.io.IOException | IllegalArgumentException | ArithmeticException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    @GetMapping("/access/self")
    public org.example.service.AccessService.Profile profile(@RequestHeader(value="Authorization", defaultValue="") String authorization) {
        authorize(authorization);
        return current();
    }

    public record Sop(String topic, int revision, String title, String content) {}

    @GetMapping("/replenishment/{code}")
    public org.example.service.ReplenishmentService.Advice replenish(@PathVariable("code") String code,
            @RequestHeader(value="Authorization", defaultValue="") String authorization) {
        authorize(authorization);
        return replenishment.query(code);
    }

    @GetMapping("/sop/{code}")
    public Sop sop(@PathVariable("code") String code,
                   @RequestHeader(value="Authorization", defaultValue="") String authorization) {
        authorize(authorization);
        return db.query("""
                SELECT topic, revision, title, content FROM wms_sop
                WHERE tenant=? AND warehouse=? AND topic=? AND published=TRUE ORDER BY revision DESC LIMIT 1
                """, (rs, row) -> new Sop(rs.getString(1), rs.getInt(2), rs.getString(3), rs.getString(4)), current().tenant(), current().warehouse(), code)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
