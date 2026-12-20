package org.example.service;

import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static org.example.service.InventoryHealth.*;

@Service
public class HealthData {
    public enum Issue { HEALTH_MISSING, HEALTH_STALE, HEALTH_HISTORY, HEALTH_LOTS, HEALTH_MANIFEST }

    /** 对外只暴露固定原因和本仓最近历史发布日期，不返回物料或底层异常。 */
    public static final class Unavailable extends IllegalArgumentException {
        public final Issue issue;
        public final LocalDate lastDay;

        Unavailable(Issue issue, LocalDate lastDay) {
            super(issue.name());
            this.issue=issue;
            this.lastDay=lastDay;
        }
    }

    private final JdbcTemplate db;
    public HealthData(JdbcTemplate db) { this.db=db; }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Snapshot load(String tenant,String warehouse,LocalDate today) {
        var batch=db.queryForList("""
            SELECT batch_id,material_count,order_count FROM wms_health_release
            WHERE tenant=? AND warehouse=? AND business_day=?
            """,tenant,warehouse,today);
        if(batch.isEmpty()) {
            LocalDate last=db.queryForObject("""
                SELECT max(business_day) FROM wms_health_release
                WHERE tenant=? AND warehouse=? AND business_day<?
                """,LocalDate.class,tenant,warehouse,today);
            throw new Unavailable(last==null ? Issue.HEALTH_MISSING : Issue.HEALTH_STALE,last);
        }
        if(batch.size()!=1) throw new Unavailable(Issue.HEALTH_MANIFEST,null);
        var lots=new HashMap<String,List<Lot>>();
        var orders=new HashMap<String,List<Receipt>>();
        db.query("""
            SELECT material_code,received_on,qty,unit_cost FROM wms_health_lot
            WHERE tenant=? AND warehouse=? AND business_day=? ORDER BY material_code,lot_no
            """,r->{
                int age=Math.toIntExact(today.toEpochDay()-r.getDate(2).toLocalDate().toEpochDay());
                lots.computeIfAbsent(r.getString(1),k->new ArrayList<>()).add(new Lot(age,r.getInt(3),r.getBigDecimal(4)));
            },tenant,warehouse,today);
        db.query("""
            SELECT material_code,order_no,due_on,remaining_qty,confirmed FROM wms_health_order
            WHERE tenant=? AND warehouse=? AND business_day=? ORDER BY material_code,due_on,order_no
            """,r->{
                int due=Math.toIntExact(r.getDate(3).toLocalDate().toEpochDay()-today.toEpochDay());
                orders.computeIfAbsent(r.getString(1),k->new ArrayList<>()).add(new Receipt(r.getString(2),due,r.getInt(4),r.getBoolean(5)));
            },tenant,warehouse,today);
        var release=batch.get(0);
        if(orders.values().stream().mapToInt(List::size).sum()!=((Number)release.get("order_count")).intValue())
            throw new Unavailable(Issue.HEALTH_MANIFEST,null);
        var items=db.query("""
            SELECT i.material_code,i.total_qty,i.reserved_qty,i.frozen_qty,
              COUNT(d.business_day),SUM(d.outbound_qty),SUM(d.outbound_cost),SUM(d.stock_value),SUM(d.demand_qty)
            FROM wms_inventory i LEFT JOIN wms_health_day d ON i.tenant=d.tenant AND i.warehouse=d.warehouse
              AND i.material_code=d.material_code AND d.business_day BETWEEN ? AND ?
            WHERE i.tenant=? AND i.warehouse=?
            GROUP BY i.material_code,i.total_qty,i.reserved_qty,i.frozen_qty ORDER BY i.material_code
            """,(r,n)->{
                String code=r.getString(1);
                var stock=lots.getOrDefault(code,List.of());
                if(r.getInt(5)!=30) throw new Unavailable(Issue.HEALTH_HISTORY,null);
                if(stock.stream().mapToLong(Lot::quantity).sum()!=r.getInt(2))
                    throw new Unavailable(Issue.HEALTH_LOTS,null);
                var item=new Item(code,r.getInt(2)-r.getInt(3)-r.getInt(4),r.getBigDecimal(6).intValueExact(),
                    r.getBigDecimal(7),r.getBigDecimal(8),r.getBigDecimal(9).intValueExact(),stock,orders.getOrDefault(code,List.of()));
                lots.remove(code);
                orders.remove(code);
                return item;
            },today.minusDays(29),today,tenant,warehouse);
        if(items.size()!=((Number)release.get("material_count")).intValue() || !lots.isEmpty() || !orders.isEmpty())
            throw new Unavailable(Issue.HEALTH_MANIFEST,null);
        return new Snapshot(tenant,warehouse,today.toString(),(String)release.get("batch_id"),items);
    }
}
