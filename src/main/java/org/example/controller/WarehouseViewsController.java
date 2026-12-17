package org.example.controller;

import org.example.service.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@RestController
public class WarehouseViewsController {
    private final AccountService accounts;
    private final NamedParameterJdbcTemplate db;
    public WarehouseViewsController(AccountService accounts,NamedParameterJdbcTemplate db){
        this.accounts=accounts;
        this.db=db;
    }

    @GetMapping("/api/system/views/{code}")
    public Object list(@RequestHeader("Authorization") String auth,@PathVariable String code,
                       @RequestParam(defaultValue="") String q,@RequestParam(defaultValue="1") int page){
        if(!auth.startsWith("Bearer ")) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var p=accounts.resolve(auth.substring(7));
        return query(p,code,q,page,null);
    }

    @GetMapping("/api/wms/records/{code}")
    public Object records(@RequestHeader("X-Wms-Session") String session,@PathVariable String code,
                          @RequestParam String material,@RequestParam(defaultValue="1") int page){
        // InventoryGuard has resolved the session into this request's profile.
        if(!session.matches("ws_[a-f0-9]{64}")) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(!Set.of("boxstock","lotstock","movements","freezes").contains(code)
                || !material.matches("[A-Za-z0-9_-]{1,64}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return query(AccessService.current(),code,"",page,material);
    }

    private Object query(AccessService.Profile p,String code,String q,int page,String material){
        p.require("inventory:read");
        if(p.menus().stream().noneMatch(m->m.code().equals(code))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(page<1 || page>100000 || q.length()>128) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var args=new HashMap<String,Object>();
        args.put("t",p.tenant());args.put("w",p.warehouse());args.put("q",q.strip());args.put("offset",20*(page-1));
        String sql=switch(code){
            case "areas" -> "SELECT area 库区,count(distinct shelf) 货架数,count(*) 库位数 FROM wms_cell WHERE tenant=:t AND warehouse=:w GROUP BY area";
            case "shelves" -> "SELECT area 库区,shelf 货架,count(*) 库位数 FROM wms_cell WHERE tenant=:t AND warehouse=:w GROUP BY area,shelf";
            case "cells" -> "SELECT cell 库位,area 库区,shelf 货架,row_no 排,col_no 列,level_no 层 FROM wms_cell WHERE tenant=:t AND warehouse=:w";
            case "boxes" -> """
                SELECT b.box 料箱,b.cell 库位,count(s.slot) 已用分格,coalesce(sum(s.qty),0) 总数量
                FROM wms_box b LEFT JOIN wms_box_slot s USING(tenant,warehouse,box)
                WHERE b.tenant=:t AND b.warehouse=:w GROUP BY b.box,b.cell
                """;
            case "materials" -> "SELECT material_code 物料编码,warehouse 所属仓库,create_time 建账时间,update_time 更新时间 FROM wms_inventory WHERE tenant=:t AND warehouse=:w";
            case "stocks" -> """
                SELECT material_code 物料,total_qty 总量,reserved_qty 预占,frozen_qty 冻结,
                total_qty-reserved_qty-frozen_qty 可用,update_time 更新时间 FROM wms_inventory WHERE tenant=:t AND warehouse=:w
                """;
            case "cellstock" -> "SELECT location_code 库位,material_code 物料,quantity 数量 FROM wms_inventory_location WHERE tenant=:t AND warehouse=:w";
            case "lotstock" -> "SELECT material 物料,lot 批次,sum(qty) 数量,count(distinct box) 料箱数 FROM wms_box_slot WHERE tenant=:t AND warehouse=:w GROUP BY material,lot";
            case "boxstock" -> """
                SELECT s.box 料箱,s.slot 分格,b.cell 库位,s.material 物料,s.lot 批次,s.qty 数量
                FROM wms_box_slot s JOIN wms_box b USING(tenant,warehouse,box) WHERE s.tenant=:t AND s.warehouse=:w
                """;
            case "movements" -> """
                SELECT x.posted 过账时间,coalesce(j.order_no,'TR-'||j.transfer_id,j.id::text) 单号,j.material 物料,
                CASE j.kind WHEN 'IN' THEN '入库' WHEN 'OUT' THEN '出库' WHEN 'MOVE' THEN '移库' ELSE '盘点' END 作业,
                j.lot 批次,j.box 料箱,j.slot 分格,j.qty 作业数量,x.before_total 期初,x.after_total 期末,j.creator 经办人,j.id 作业号
                FROM wms_movement x JOIN wms_job j ON j.tenant=x.tenant AND j.warehouse=x.warehouse AND j.id=x.job
                WHERE x.tenant=:t AND x.warehouse=:w
                """;
            case "freezes" -> {
                boolean review=p.permissions().contains("freeze:approve");
                if(!review)p.require("freeze:request");
                args.put("review",review);args.put("user",p.user());
                yield """
                    SELECT created_at 申请时间,proposal_id 编号,material 物料,qty 数量,status 状态,requester 申请人,reviewer 审批人,remark 备注
                    FROM wms_freeze_proposal WHERE tenant=:t AND warehouse=:w AND (:review OR requester=:user)
                    """;
            }
            case "receiptlines","shipmentlines","putaway","picking","countplan","countorders" -> {
                args.put("kind",switch(code){
                    case "receiptlines","putaway" -> "inbound";
                    case "shipmentlines","picking" -> "outbound";
                    default -> "counting";
                });
                String lines="""
                    SELECT a.business_day 业务日,a.order_no 单号,a.material 物料,d.lot 批次,a.expected 计划或账面,
                    a.actual 完成或实盘,a.due_day 应完成日,
                    CASE WHEN d.cancelled_at IS NOT NULL THEN '已撤销' WHEN a.completed_day IS NOT NULL THEN '已完成'
                         ELSE coalesce(d.step,'待执行') END 状态,d.blocker 异常说明
                    FROM wms_activity a LEFT JOIN wms_order_detail d USING(tenant,warehouse,kind,order_no,material)
                    WHERE a.tenant=:t AND a.warehouse=:w AND a.kind=:kind
                    """;
                if(code.equals("countorders")) lines+="""
                    UNION ALL SELECT decided::date,id::text,material,lot,before_qty,qty,NULL,'已过账',posting_note
                    FROM wms_job WHERE tenant=:t AND warehouse=:w AND kind='COUNT' AND state='DONE'
                    """;
                if(code.equals("putaway")||code.equals("picking"))
                    lines+=" AND a.completed_day IS NULL AND d.cancelled_at IS NULL AND a.actual<a.expected";
                yield lines;
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        };
        String order=switch(code){
            case "movements" -> "1 DESC,12";
            case "freezes" -> "1 DESC,2";
            case "areas" -> "1";
            case "receiptlines","shipmentlines","putaway","picking","countplan","countorders" -> "1 DESC,2,3";
            default -> "1,2";
        };
        String filter=q.isBlank()?"":" WHERE strpos(lower(v::text),lower(:q))>0";
        if(material!=null){
            filter=" WHERE v.物料=:material";
            args.put("material",material);
        }
        var rows=db.queryForList("SELECT * FROM ("+sql+") v"+filter+" ORDER BY "+order+" LIMIT 21 OFFSET :offset",args);
        return Map.of("warehouse",p.warehouse(),"rows",rows.subList(0,Math.min(20,rows.size())),"more",rows.size()>20);
    }
}
