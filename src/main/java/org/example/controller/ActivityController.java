package org.example.controller;

import java.time.LocalDate;
import java.util.*;
import org.example.service.AccessService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ActivityController {
    private final JdbcTemplate db;
    public ActivityController(JdbcTemplate db) { this.db=db; }
    public record Metric(String kind,long lines,long pending,long late,long differences,long expected,long actual) {}

    @GetMapping("/api/wms/advice/activity/{warehouse}")
    public Object activity(@PathVariable String warehouse) {
        var p=AccessService.current();
        p.require("inventory:read");
        if(!p.warehouse().equals(warehouse)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        LocalDate today=LocalDate.now();
        var rows=db.query("""
            SELECT kind,COUNT(*),SUM(CASE WHEN completed_day IS NULL THEN 1 ELSE 0 END),
            SUM(CASE WHEN COALESCE(completed_day,?)>due_day THEN 1 ELSE 0 END),
            SUM(CASE WHEN completed_day IS NOT NULL AND actual<>expected THEN 1 ELSE 0 END),
            SUM(expected),SUM(actual) FROM wms_activity a
            WHERE tenant=? AND warehouse=? AND business_day BETWEEN ? AND ?
            AND NOT EXISTS(SELECT FROM wms_order_detail d WHERE (d.tenant,d.warehouse,d.kind,d.order_no,d.material)=(a.tenant,a.warehouse,a.kind,a.order_no,a.material) AND d.cancelled_at IS NOT NULL)
            GROUP BY kind ORDER BY kind
            """,(r,i)->new Metric(r.getString(1),r.getLong(2),r.getLong(3),r.getLong(4),r.getLong(5),
                r.getLong(6),r.getLong(7)),today,p.tenant(),warehouse,today.minusDays(29),today);
        return Map.of("tenant",p.tenant(),"warehouse",warehouse,"day",today.toString(),"rows",rows);
    }
}
