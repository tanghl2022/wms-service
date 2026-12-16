package org.example.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@Service
public class WorkbenchService {
    private final JdbcTemplate db;
    private final DecisionService decisions;
    public WorkbenchService(JdbcTemplate db,DecisionService decisions){
        this.db=db;
        this.decisions=decisions;
    }
    private static void check(boolean ok){
        if(!ok) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
    private static void fresh(boolean ok){
        if(!ok) throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
    private static String text(JsonNode n,String field,int limit){
        String value=n.path(field).asText("").strip();
        check(n.path(field).isTextual() && !value.isBlank() && value.length()<=limit);
        return value;
    }
    private static int number(JsonNode n,String field,int min){
        var value=n.path(field);
        check(value.isIntegralNumber() && value.canConvertToInt() && value.intValue()>=min);
        return value.intValue();
    }
    private static UUID id(JsonNode n){
        try{return UUID.fromString(text(n,"id",36));}
        catch(IllegalArgumentException ex){throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}
    }
    private record Stock(int total,int reserved,int frozen,int version){}
    private Stock stock(String t,String w,String m,boolean lock){
        var rows=db.query("SELECT total_qty,reserved_qty,frozen_qty,version FROM wms_inventory WHERE tenant=? AND warehouse=? AND material_code=?"+(lock?" FOR UPDATE":""),
            (r,i)->new Stock(r.getInt(1),r.getInt(2),r.getInt(3),r.getInt(4)),t,w,m);
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.get(0);
    }
    private long located(String t,String w,String m){
        return db.queryForObject("SELECT COALESCE(SUM(qty),0) FROM wms_box_slot WHERE tenant=? AND warehouse=? AND material=?",Long.class,t,w,m);
    }
    @Transactional(rollbackFor=Exception.class, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Object run(String action,JsonNode n) throws Exception {
        var p=AccessService.current();
        p.require("inventory:read");
        String t=p.tenant(),w=p.warehouse(),u=p.user();
        if(action.equals("jobs")){
            boolean review=p.permissions().contains("posting:approve");
            if(!review) p.require("posting:request");
            return db.queryForList("""
                SELECT *,created<=now()-interval '24 hours' AS expired FROM wms_job WHERE tenant=? AND warehouse=? AND (? OR creator=?)
                ORDER BY (state='PENDING') DESC,created DESC LIMIT 100
                """,t,w,review,u);
        }
        if(action.equals("approve") || action.equals("reject")){
            p.require("posting:approve");
            return decide(t,w,u,id(n),action.equals("approve"));
        }
        if(action.equals("tasks")){
            return db.queryForList("""
                SELECT f.*,i.total_qty-i.reserved_qty-i.frozen_qty AS available,
                    (closed IS NULL AND due<current_date) AS overdue
                FROM wms_followup f JOIN wms_inventory i USING(tenant,warehouse)
                WHERE f.tenant=? AND f.warehouse=? AND f.owner_id=? AND i.material_code=f.material
                ORDER BY (closed IS NULL) DESC,due LIMIT 100
                """,t,w,u);
        }
        String m=text(n,"material",128);
        if(action.equals("catalog")){
                check(m.length()<=64);
                String filter=m.equals("*") ? "" : m;
                return db.queryForList("""
                    SELECT i.material_code AS material,i.total_qty AS total,i.total_qty-i.reserved_qty-i.frozen_qty AS available,
                           c.area,c.shelf,c.cell,c.row_no,c.col_no,c.level_no,s.box,s.slot,s.lot,s.qty
                    FROM wms_inventory i
                    LEFT JOIN wms_box_slot s ON s.tenant=i.tenant AND s.warehouse=i.warehouse AND s.material=i.material_code
                    LEFT JOIN wms_box b ON b.tenant=s.tenant AND b.warehouse=s.warehouse AND b.box=s.box
                    LEFT JOIN wms_cell c ON c.tenant=b.tenant AND c.warehouse=b.warehouse AND c.cell=b.cell
                    WHERE i.tenant=? AND i.warehouse=? AND
                    (?='' OR strpos(lower(concat_ws(' ',i.material_code,c.area,c.shelf,c.cell,s.box,s.lot)),lower(?))>0)
                    ORDER BY i.material_code,c.cell,s.box,s.slot LIMIT 101
                    """,t,w,filter,filter);
            }
        var s=stock(t,w,m,Set.of("propose","track","close").contains(action));
        int available=s.total-s.reserved-s.frozen;
        switch(action){
            case "ledger" -> {
                var entries=db.queryForList("""
                    SELECT x.*,j.kind,j.lot,j.box,j.slot,j.dest,j.dest_slot,j.qty,j.creator,j.reviewer
                    FROM wms_movement x JOIN wms_job j ON x.tenant=j.tenant AND x.warehouse=j.warehouse AND x.job=j.id
                    WHERE x.tenant=? AND x.warehouse=? AND x.material=? ORDER BY posted DESC LIMIT 50
                    """,t,w,m);
                var slots=db.queryForList("""
                    SELECT b.cell,s.box,s.slot,s.lot,s.qty FROM wms_box_slot s JOIN wms_box b USING(tenant,warehouse,box)
                    WHERE s.tenant=? AND s.warehouse=? AND s.material=? ORDER BY b.cell,s.box,s.slot LIMIT 100
                    """,t,w,m);
                var issues=db.queryForList("""
                    SELECT kind,order_no,due_day,expected,actual,completed_day FROM wms_activity
                    WHERE tenant=? AND warehouse=? AND material=? AND business_day BETWEEN current_date-29 AND current_date
                    AND ((completed_day IS NULL AND due_day<current_date) OR (completed_day IS NOT NULL AND actual<>expected))
                    ORDER BY due_day DESC LIMIT 10
                    """,t,w,m);
                long located=located(t,w,m);
                return Map.of("material",m,"stock",s,"available",available,"located",located,
                    "difference",s.total-located,"entries",entries,"slots",slots,"issues",issues);
            }
            case "propose" -> {
                p.require("posting:request");
                String kind=text(n,"kind",12),box=text(n,"box",64),lot=text(n,"lot",128);
                check(Set.of("IN","OUT","MOVE","COUNT").contains(kind));
                int slot=number(n,"slot",1),qty=number(n,"qty",kind.equals("COUNT")?0:1);
                boolean move=kind.equals("MOVE");
                String dest=move?text(n,"dest",64):null;
                Integer destSlot=move?number(n,"destSlot",1):null;
                check(!move || !box.equals(dest) || slot!=destSlot);
                UUID key=id(n);
                var prior=db.queryForList("SELECT * FROM wms_job WHERE tenant=? AND warehouse=? AND id=?",t,w,key);
                if(!prior.isEmpty()){
                    var a=prior.get(0);
                    fresh(u.equals(a.get("creator")) && m.equals(a.get("material")) && kind.equals(a.get("kind"))
                        && box.equals(a.get("box")) && lot.equals(a.get("lot")) && Objects.equals(slot,a.get("slot"))
                        && Objects.equals(qty,a.get("qty")) && Objects.equals(dest,a.get("dest")) && Objects.equals(destSlot,a.get("dest_slot")));
                    return a;
                }
                fresh(s.total==located(t,w,m));
                var from=position(t,w,m,lot,box,slot);
                if(move) position(t,w,m,lot,dest,destSlot);
                int next=after(kind,from.qty,qty,available);
                check((long)s.total+next-from.qty<=Integer.MAX_VALUE);
                db.update("""
                    INSERT INTO wms_job(tenant,warehouse,id,material,kind,box,slot,lot,qty,dest,dest_slot,creator,before_qty,version)
                    VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """,t,w,key,m,kind,box,slot,lot,qty,dest,destSlot,u,from.qty,s.version);
                return Map.of("id",key,"state","PENDING");
            }
            case "compare" -> {
                fresh(s.total==located(t,w,m));
                DecisionService.Result result;
                try { result=decisions.analyze(w); }
                catch(IllegalArgumentException | java.io.IOException ex){
                    throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY);
                }
                var plan=result.rows().stream().filter(v->v.code().equals(m)).findFirst()
                    .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
                return compare(plan,fee(n,"expedite"),fee(n,"transfer"),fee(n,"penalty"),number(n,"days",1),result.unavailable());
            }
            case "track" -> {
                LocalDate due;
                try{due=LocalDate.parse(text(n,"due",10));}catch(java.time.DateTimeException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}
                check(!due.isBefore(LocalDate.now()));
                fresh(db.update("""
                    INSERT INTO wms_followup(tenant,warehouse,id,material,owner_id,decision,due,baseline)
                    VALUES(?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING
                    """,t,w,id(n),m,u,text(n,"decision",500),due,available)==1);
            }
            case "close" -> fresh(db.update("""
                UPDATE wms_followup SET outcome=?,actual=?,closed=now()
                WHERE tenant=? AND warehouse=? AND owner_id=? AND material=? AND id=? AND closed IS NULL
                """,text(n,"outcome",500),available,t,w,u,m,id(n))==1);
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return Map.of("ok",true);
    }
    private record Position(String cell,int qty){}
    private Position position(String t,String w,String m,String lot,String box,int slot){
        var cells=db.queryForList("SELECT cell FROM wms_box WHERE tenant=? AND warehouse=? AND box=?",String.class,t,w,box);
        check(cells.size()==1);
        var rows=db.queryForList("SELECT material,lot,qty FROM wms_box_slot WHERE tenant=? AND warehouse=? AND box=? AND slot=?",t,w,box,slot);
        if(rows.isEmpty()) return new Position(cells.get(0),0);
        var row=rows.get(0);
        fresh(m.equals(row.get("material")) && lot.equals(row.get("lot")));
        return new Position(cells.get(0),(int)row.get("qty"));
    }
    public static int after(String kind,int before,int qty,int available){
        long next=switch(kind){
            case "IN" -> (long)before+qty;
            case "COUNT" -> qty;
            case "MOVE","OUT" -> (long)before-qty;
            default -> -1;
        };
        check(next>=0 && next<=Integer.MAX_VALUE && before-next<=available && (before>0 || next>0));
        return (int)next;
    }
    private void put(String t,String w,String m,String lot,String box,int slot,int qty){
        if(qty==0) {
            fresh(db.update("DELETE FROM wms_box_slot WHERE tenant=? AND warehouse=? AND box=? AND slot=? AND material=? AND lot=?",t,w,box,slot,m,lot)==1);
        } else fresh(db.update("""
            INSERT INTO wms_box_slot(tenant,warehouse,box,slot,material,lot,qty) VALUES(?,?,?,?,?,?,?)
            ON CONFLICT(tenant,warehouse,box,slot) DO UPDATE SET qty=excluded.qty
            WHERE wms_box_slot.material=excluded.material AND wms_box_slot.lot=excluded.lot
            """,t,w,box,slot,m,lot,qty)==1);
    }
    private Object decide(String t,String w,String u,UUID key,boolean approve){
        var jobs=db.queryForList("SELECT *,created>now()-interval '24 hours' AS valid FROM wms_job WHERE tenant=? AND warehouse=? AND id=? FOR UPDATE",t,w,key);
        check(jobs.size()==1);
        var job=jobs.get(0);
        if(u.equals(job.get("creator"))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        String state=approve?"DONE":"REJECTED";
        if(!"PENDING".equals(job.get("state"))){
            fresh(state.equals(job.get("state")) && u.equals(job.get("reviewer")));
            return Map.of("state",state);
        }
        if(approve){
            String kind=(String)job.get("kind"),m=(String)job.get("material"),lot=(String)job.get("lot"),box=(String)job.get("box");
            int slot=(int)job.get("slot"),qty=(int)job.get("qty");
            Stock s=stock(t,w,m,true);
            fresh(Boolean.TRUE.equals(job.get("valid")) && s.version==(int)job.get("version") && s.total==located(t,w,m));
            Position from=position(t,w,m,lot,box,slot);
            fresh(from.qty==(int)job.get("before_qty"));
            int next=after(kind,from.qty,qty,s.total-s.reserved-s.frozen);
            String target=null;
            int total=s.total;
            if(kind.equals("MOVE")){
                String dest=(String)job.get("dest");
                int ds=(int)job.get("dest_slot");
                var to=position(t,w,m,lot,dest,ds);
                target=to.cell;
                put(t,w,m,lot,dest,ds,Math.addExact(to.qty,qty));
            }else total=Math.addExact(s.total,next-from.qty);
            put(t,w,m,lot,box,slot,next);
            fresh(total==located(t,w,m));
            db.update("UPDATE wms_inventory SET total_qty=?,version=version+1,update_time=now() WHERE tenant=? AND warehouse=? AND material_code=?",total,t,w,m);
            db.update("DELETE FROM wms_inventory_location WHERE tenant=? AND warehouse=? AND material_code=?",t,w,m);
            db.update("""
                INSERT INTO wms_inventory_location(tenant,warehouse,material_code,location_code,quantity)
                SELECT s.tenant,s.warehouse,s.material,b.cell,sum(s.qty)
                FROM wms_box_slot s JOIN wms_box b USING(tenant,warehouse,box)
                WHERE s.tenant=? AND s.warehouse=? AND s.material=? GROUP BY s.tenant,s.warehouse,s.material,b.cell
                """,t,w,m);
            db.update("""
                INSERT INTO wms_movement(tenant,warehouse,job,material,before_total,after_total,before_slot,after_slot,source_cell,target_cell)
                VALUES(?,?,?,?,?,?,?,?,?,?)
                """,t,w,key,m,s.total,total,from.qty,next,from.cell,target);
        }
        db.update("UPDATE wms_job SET state=?,reviewer=?,decided=now() WHERE tenant=? AND warehouse=? AND id=?",state,u,t,w,key);
        return Map.of("state",state);
    }
    private static BigDecimal fee(JsonNode n,String key){
        var value=n.path(key);
        check(value.isNumber() && value.decimalValue().signum()>=0 && value.decimalValue().scale()<=2
            && value.decimalValue().compareTo(new BigDecimal("999999999"))<=0);
        return value.decimalValue();
    }
    public record Option(String name,long gap,BigDecimal cost){}
    public static Map<String,Object> compare(DecisionService.Plan p,BigDecimal rush,BigDecimal freight,BigDecimal penalty,int days,List<String> missing){
        check(days>=1 && days<=7);
        var delay=p.delayCurve().get(days-1);
        var options=new ArrayList<Option>();
        options.add(new Option("等待到货",delay.gap(),penalty.multiply(BigDecimal.valueOf(delay.gap()))));
        if(p.scenarios().expeditedGap()<delay.gap()){
            long gap=p.scenarios().expeditedGap();
            options.add(new Option("全部加急",gap,rush.add(penalty.multiply(BigDecimal.valueOf(gap)))));
        }
        if(!p.offers().isEmpty()) options.add(new Option("按候选调拨",delay.transferGap(),
            freight.add(penalty.multiply(BigDecimal.valueOf(delay.transferGap())))));
        options.sort(Comparator.comparing(Option::cost).thenComparingLong(Option::gap));
        return Map.of("options",options,"unavailable",missing,"material",p.code(),"days",days);
    }
}
