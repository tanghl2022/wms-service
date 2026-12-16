package org.example.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.LocalDate;
import java.util.*;
import static org.example.service.WorkbenchService.*;

// Runs inside the workbench transaction, after locking the inventory row.
final class OrderLines {
    private final JdbcTemplate db;
    private final String t,w,u,m;
    OrderLines(JdbcTemplate db,String material){
        this.db=db;
        var p=AccessService.current();
        p.require("posting:request");
        t=p.tenant();w=p.warehouse();u=p.user();m=material;
    }

    Object run(String action,JsonNode n,int available,int reserved){
        if(action.equals("lines")) return db.queryForList("""
            SELECT a.order_no,a.kind,a.expected,a.actual,a.due_day,coalesce(d.revision,0) revision,
                   d.lot,d.step,d.blocker,coalesce(h.qty,0) held
            FROM wms_activity a LEFT JOIN wms_order_detail d USING(tenant,warehouse,kind,order_no,material)
            LEFT JOIN wms_reservation h ON h.tenant=a.tenant AND h.warehouse=a.warehouse AND h.kind=a.kind
                AND h.order_no=a.order_no AND h.material=a.material AND h.released IS NULL
            WHERE a.tenant=? AND a.warehouse=? AND a.material=? AND a.kind IN ('inbound','outbound')
              AND a.completed_day IS NULL AND d.cancelled_at IS NULL AND (?='' OR a.order_no=?)
            ORDER BY a.business_day DESC,a.order_no,a.kind LIMIT 100
            """,t,w,m,n.path("filter").asText(""),n.path("filter").asText(""));
        String code=text(n,"kind",3),doc=text(n,"orderNo",64);
        check(Set.of("IN","OUT").contains(code) && m.length()<=64);
        String kind=code.equals("IN")?"inbound":"outbound";
        Object[] key={t,w,kind,doc,m};
        int qty=action.equals("cancel")?0:number(n,"qty",1);
        if(action.equals("order")){
            LocalDate due;
            try{due=LocalDate.parse(text(n,"due",10));}
            catch(java.time.DateTimeException e){throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST);}
            fresh(db.update("""
                INSERT INTO wms_activity(tenant,warehouse,kind,order_no,material,business_day,due_day,expected,actual)
                VALUES(?,?,?,?,?,current_date,?,?,0) ON CONFLICT DO NOTHING
                """,t,w,kind,doc,m,due,qty)==1);
        }
        var rows=db.queryForList("""
            SELECT a.expected-a.actual remaining,a.actual,d.lot,coalesce(d.revision,0) rev
            FROM wms_activity a LEFT JOIN wms_order_detail d USING(tenant,warehouse,kind,order_no,material)
            WHERE a.tenant=? AND a.warehouse=? AND a.kind=? AND a.order_no=? AND a.material=?
              AND a.completed_day IS NULL AND d.cancelled_at IS NULL FOR UPDATE OF a
            """,key);
        fresh(rows.size()==1);
        var row=rows.get(0);
        int rev=(int)row.get("rev"),remaining=(int)row.get("remaining");
        if(!action.equals("order")) fresh(rev==number(n,"revision",0));
        int held=db.queryForObject("""
            SELECT coalesce(sum(qty),0) FROM wms_reservation
            WHERE tenant=? AND warehouse=? AND kind=? AND order_no=? AND material=? AND released IS NULL
            """,Integer.class,key);
        fresh(held<=reserved && held<=remaining);
        int next=held;
        String step;
        switch(action){
            case "order" -> step=code.equals("IN")?"待收货":"待拣货";
            case "reserve" -> {
                check(code.equals("OUT") && qty<=available && qty<=remaining-held);
                next+=qty;step="已预占";
            }
            case "release" -> {
                check(code.equals("OUT") && qty<=held);
                next-=qty;step=next==0?"已释放":"部分释放";
            }
            case "cancel" -> {
                fresh((int)row.get("actual")==0);
                next=0;step="已撤销";
            }
            case "post" -> {
                fresh(qty<=remaining && (row.get("lot")==null || row.get("lot").equals(text(n,"lot",128))));
                next=Math.max(0,held-qty);
                db.update("""
                    UPDATE wms_activity SET actual=actual+?,completed_day=CASE WHEN actual+?=expected THEN current_date END
                    WHERE tenant=? AND warehouse=? AND kind=? AND order_no=? AND material=?
                    """,qty,qty,t,w,kind,doc,m);
                step=code.equals("IN")?(qty==remaining?"已上架":"部分收货"):(qty==remaining?"已发货":"部分发货");
            }
            default -> throw new IllegalArgumentException();
        }
        if(next!=held){
            if(next==0) db.update("""
                UPDATE wms_reservation SET released=clock_timestamp()
                WHERE tenant=? AND warehouse=? AND kind=? AND order_no=? AND material=? AND released IS NULL
                """,key);
            else db.update("""
                INSERT INTO wms_reservation(tenant,warehouse,order_no,material,qty) VALUES(?,?,?,?,?)
                ON CONFLICT(tenant,warehouse,order_no,material) DO UPDATE SET qty=excluded.qty,
                  created=CASE WHEN wms_reservation.released IS NULL THEN wms_reservation.created ELSE now() END,released=NULL
                """,t,w,doc,m,next);
            db.update("""
                UPDATE wms_inventory SET reserved_qty=reserved_qty+?,version=version+1,update_time=now()
                WHERE tenant=? AND warehouse=? AND material_code=?
                """,next-held,t,w,m);
        }
        db.update("""
            INSERT INTO wms_order_detail(tenant,warehouse,kind,order_no,material,step,revision,owner_id,cancelled_at)
            VALUES(?,?,?,?,?,?,?,?,CASE WHEN ? THEN now() END)
            ON CONFLICT(tenant,warehouse,kind,order_no,material) DO UPDATE SET
            step=excluded.step,revision=excluded.revision,observed_at=now(),cancelled_at=excluded.cancelled_at,
            blocker=CASE WHEN ? THEN NULL ELSE wms_order_detail.blocker END
            """,t,w,kind,doc,m,step,rev+1,u,action.equals("cancel"),action.equals("post"));
        db.update("INSERT INTO wms_line_history(tenant,warehouse,kind,order_no,material,revision,action,qty,actor) VALUES(?,?,?,?,?,?,?,?,?)",
            t,w,kind,doc,m,rev+1,action,qty,u);
        return Map.of("state",step,"revision",rev+1,"held",next);
    }
}
