package org.example.service;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.time.LocalDate;

@Service
public class DocumentService {
    private final NamedParameterJdbcTemplate db;

    public DocumentService(NamedParameterJdbcTemplate db) { this.db=db; }

    // 作业与过账流水分别取证，目标箱格不代表实物已移动。
    private static final String JOBS = """
        SELECT j.id::text doc,j.material,j.created::date AS day,j.qty planned,
               CASE WHEN m.job IS NOT NULL THEN j.qty END actual,j.state,j.lot,
               concat_ws(' · ',coalesce(j.order_no,'TR-'||j.transfer_id,'未关联单号'),
                   CASE j.kind WHEN 'IN' THEN '入库' WHEN 'OUT' THEN '出库' WHEN 'MOVE' THEN '移库' ELSE '盘点' END,
                   '创建 '||j.created,'箱格 '||j.box||'/'||j.slot,'目标 '||j.dest||'/'||j.dest_slot,
                   '处理 '||j.decided,coalesce('过账 '||m.posted,'未查到过账流水'),
                   '库位 '||m.source_cell||coalesce(' → '||m.target_cell,''),
                   '箱格数量 '||m.before_slot||' → '||m.after_slot) evidence,
               j.created stamp,j.order_no,j.box,j.dest
        FROM wms_job j LEFT JOIN wms_movement m ON m.tenant=j.tenant AND m.warehouse=j.warehouse
            AND m.job=j.id AND m.material=j.material
        WHERE j.tenant=:t AND j.warehouse=:w AND (:reviewJobs OR j.creator=:actor)
        """;

    // 仅返回双方和凭证的登记情况，原始索引不离开业务库。
    private static final String HANDOVERS = """
        SELECT order_no doc,material,transferred_at::date AS day,NULL::int planned,NULL::int actual,
               kind state,'' lot,transferred_at stamp,
               concat_ws(' · ','交接记录 '||record_no,'交接时间 '||transferred_at,
                   CASE WHEN deliverer_ref IS NULL THEN '交出方未登记' ELSE '交出方已登记' END,
                   CASE WHEN receiver_ref IS NULL THEN '接收方未登记' ELSE '接收方已登记' END,
                   CASE WHEN proof_ref IS NULL THEN '缺少凭证索引' ELSE '已登记凭证索引' END) evidence
        FROM public.wms_handover WHERE tenant=:t AND warehouse=:w
        """;

    private static final String ORDERS = """
        SELECT a.order_no doc,a.material,a.business_day AS day,a.expected planned,a.actual actual,
               CASE WHEN d.cancelled_at IS NOT NULL THEN 'CANCELLED' WHEN a.completed_day IS NOT NULL THEN 'DONE'
                    WHEN a.kind='outbound' AND i.material_code IS NULL THEN 'UNKNOWN'
                    WHEN a.kind='outbound' AND a.expected-a.actual>i.total_qty-i.reserved_qty-i.frozen_qty+coalesce(h.qty,0) THEN 'SHORT'
                    ELSE 'OPEN' END state,
               coalesce(d.lot,'') lot,
               concat_ws(' · ',d.step,'应完成 '||a.due_day,
                   CASE WHEN d.cancelled_at IS NOT NULL THEN '撤销于 '||d.cancelled_at WHEN a.completed_day IS NOT NULL THEN '完成于 '||a.completed_day
                        WHEN a.kind='inbound' THEN '待收 '||greatest(a.expected-a.actual,0)||' 件'
                        WHEN i.material_code IS NULL THEN '无总账，不能判断缺货'
                        ELSE '待发 '||greatest(a.expected-a.actual,0)||' 件，可用 '||(i.total_qty-i.reserved_qty-i.frozen_qty)
                          ||' 件，本单预占 '||coalesce(h.qty,0)||' 件，缺口 '
                          ||greatest(0::bigint,a.expected::bigint-a.actual-(i.total_qty-i.reserved_qty-i.frozen_qty)-coalesce(h.qty,0))||' 件' END,
                   CASE WHEN d.cancelled_at IS NULL AND a.completed_day IS NULL AND a.due_day<current_date THEN '已超期' END,
                   CASE WHEN d.cancelled_at IS NULL AND a.completed_day IS NULL THEN coalesce(nullif(d.blocker,''),'未登记其他阻塞原因') END,
                   coalesce(link.info,'未查到关联仓内作业')) evidence,
               a.business_day::timestamptz stamp
        FROM wms_activity a
        LEFT JOIN wms_order_detail d USING(tenant,warehouse,kind,order_no,material)
        LEFT JOIN wms_inventory i ON i.tenant=a.tenant AND i.warehouse=a.warehouse AND i.material_code=a.material
        LEFT JOIN wms_reservation h ON h.tenant=a.tenant AND h.warehouse=a.warehouse AND h.kind=a.kind
             AND h.order_no=a.order_no AND h.material=a.material AND h.released IS NULL
        -- 同一单行可分批作业。仅展示最近创建的一笔，避免重复计入单据总数。
        LEFT JOIN LATERAL (
            SELECT concat('关联仓内作业 ',count(*) OVER(),' 笔，最近创建 ',j.id,' ',
                          CASE j.state WHEN 'DONE' THEN '已过账' WHEN 'PENDING' THEN '待处理'
                               WHEN 'REJECTED' THEN '已驳回或撤回' ELSE j.state END) info
            FROM wms_job j
            WHERE j.tenant=a.tenant AND j.warehouse=a.warehouse AND j.kind=:job
              AND j.order_no=a.order_no AND j.material=a.material
            ORDER BY j.created DESC,j.id DESC LIMIT 1
        ) link ON true
        WHERE a.tenant=:t AND a.warehouse=:w AND a.kind=:type
        UNION ALL
        SELECT coalesce('TR-'||transfer_id,id::text),material,created::date,qty,CASE WHEN state='DONE' THEN qty ELSE 0 END,
            CASE WHEN state='PENDING' THEN 'OPEN' ELSE state END,lot,
            concat('仓内作业 · ',box,' / ',slot,' · ',CASE WHEN state='PENDING' AND created<=now()-interval '24 hours'
                THEN '旧申请已过期，请撤回重提' WHEN state='PENDING' THEN '旧申请待撤回' WHEN state='DONE' THEN '已过账' ELSE '已撤回或驳回' END), created
        FROM wms_job WHERE tenant=:t AND warehouse=:w AND kind=:job AND order_no IS NULL
        """;

    private static final String HOLDS = """
        SELECT h.order_no doc,h.material,h.created::date AS day,a.expected planned,h.qty actual,
               CASE WHEN h.released IS NULL THEN 'HELD' ELSE 'RELEASED' END state,'' lot,
               (h.released IS NULL AND a.completed_day IS NULL AND a.due_day<current_date) AS overdue,a.business_day AS order_day,
               concat('应完成 ',a.due_day,CASE WHEN h.released IS NULL AND a.completed_day IS NULL AND a.due_day<current_date THEN '，订单超期' END,'，订单计划 ',a.expected,' 件，已发 ',a.actual,' 件',
               CASE WHEN h.released IS NOT NULL THEN '，释放于 '||h.released::text
                    WHEN a.completed_day IS NOT NULL THEN '，已完成仍有预占，请核实' ELSE '，有效预占' END) evidence,h.created stamp
        FROM wms_reservation h JOIN wms_activity a USING(tenant,warehouse,kind,order_no,material)
        WHERE h.tenant=:t AND h.warehouse=:w
        """;

    private static final String EVENTS = """
        SELECT event_id,material,lot,occurred,kind,order_no,source_cell,target_cell,qty
        FROM wms_lot_event WHERE tenant=:t AND warehouse=:w
        UNION ALL
        SELECT x.job::text,x.material,j.lot,x.posted,j.kind,coalesce(j.order_no,'TR-'||j.transfer_id,x.job::text),
            CASE WHEN j.kind<>'IN' THEN x.source_cell END,
            CASE WHEN j.kind='IN' THEN x.source_cell ELSE x.target_cell END,j.qty
        FROM wms_movement x JOIN wms_job j ON x.tenant=j.tenant AND x.warehouse=j.warehouse AND x.job=j.id
        WHERE x.tenant=:t AND x.warehouse=:w AND j.kind IN ('IN','OUT','MOVE')
        """;

    private static final String BATCHES = """
        SELECT order_no doc,material,occurred::date AS day,NULL::int planned,qty actual,kind state,lot,
               concat_ws(' ',to_char(occurred,'YYYY-MM-DD HH24:MI:SS'),
                   CASE kind WHEN 'IN' THEN '入库' WHEN 'MOVE' THEN '移库' ELSE '出库' END,
                   coalesce(source_cell,'仓外'),'→',coalesce(target_cell,'仓外')) evidence,occurred stamp
        FROM events
        UNION ALL
        SELECT '快照',l.material_code,l.received_on,NULL,l.qty,'SNAPSHOT',l.lot_no,
               '批次快照登记收货日期，缺少对应入库流水，不能还原完整路径',l.received_on::timestamptz
        FROM wms_health_lot l WHERE l.tenant=:t AND l.warehouse=:w AND l.business_day=current_date
          AND NOT EXISTS(SELECT FROM events e WHERE e.material=l.material_code AND e.lot=l.lot_no AND e.kind='IN')
        UNION ALL
        SELECT '现存',s.material,NULL,NULL,s.qty,'CURRENT',s.lot,
               concat('当前记录 ',b.cell,' · ',s.box,' / ',s.slot,'，不能据此推断入库时间'),NULL
        FROM wms_box_slot s JOIN wms_box b USING(tenant,warehouse,box)
        WHERE s.tenant=:t AND s.warehouse=:w
        """;

    private static final String TRANSFERS = """
        SELECT r.id::text doc,r.material,r.business_day AS day,r.qty planned,
               CASE WHEN o.status='DONE' THEN r.qty END actual,coalesce(o.status,r.status) state,'' lot,
               concat_ws(' · ',r.source_id||' → '||r.warehouse,
                 CASE WHEN r.status='PENDING' THEN '历史申请尚未生成执行单，请由申请人重新校验或撤销'
                      WHEN r.status='CANCELLED' THEN '调拨已撤销'
                      WHEN r.status='REJECTED' THEN '申请已驳回'
                      WHEN o.status='READY' THEN '待执行，请选择来源和目标箱格'
                      WHEN o.status='DONE' THEN concat('已完成 ',o.executed_by,' ',o.executed_at)
                      WHEN o.request_id IS NULL THEN '缺少执行单，请核查'
                      ELSE '执行状态 '||o.status END,
                   nullif(r.remark,'')) evidence,r.created stamp
        FROM wms_transfer_request r LEFT JOIN wms_transfer_order o ON o.request_id=r.id
        WHERE r.tenant=:t AND r.warehouse=:w AND (:review OR r.requester=:actor)
          AND EXISTS(SELECT FROM sys_user_role a JOIN sys_warehouse b ON b.tenant=a.tenant AND b.id=a.warehouse
             WHERE a.tenant=r.tenant AND a.warehouse=r.source_id AND a.user_id=:actor AND a.role_id=:role AND b.enabled)
        """;

    private static final String COUNTS = """
        SELECT c.doc,c.material,c.day,c.planned,c.actual,
            CASE WHEN e.refs IS NULL THEN 'UNKNOWN' ELSE 'CLUE' END state,coalesce(c.lot,'') lot,
            concat_ws(' · ','实盘减账面 '||(c.actual-c.planned)||' 件',c.cell,
                CASE WHEN c.started IS NULL OR c.finished IS NULL OR c.cell IS NULL THEN '缺少盘点起止或库位，无法关联'
                     WHEN e.refs IS NULL THEN '时段内没有匹配的入出库记录'
                     ELSE '同期流水 '||e.refs||'，净变动 '||e.net||' 件，'
                          ||CASE WHEN e.net=c.actual-c.planned THEN '与差异同量，仅为线索，需核对截账时间'
                          ELSE '无法单独解释差异，需复核' END END) evidence,c.stamp
        FROM (
            SELECT a.order_no doc,a.material,a.business_day AS day,a.expected planned,a.actual,d.lot,d.cell,
                   d.count_started started,d.count_finished finished,a.business_day::timestamptz stamp
            FROM wms_activity a LEFT JOIN wms_order_detail d USING(tenant,warehouse,kind,order_no,material)
            WHERE a.tenant=:t AND a.warehouse=:w AND a.kind='counting' AND a.completed_day IS NOT NULL AND a.expected<>a.actual
            UNION ALL
            SELECT j.id::text,j.material,j.decided::date,j.before_qty,j.qty,j.lot,concat_ws(' · ',x.source_cell,j.posting_note),
                   NULL,NULL,j.decided::timestamptz FROM wms_job j JOIN wms_movement x
                   ON x.tenant=j.tenant AND x.warehouse=j.warehouse AND x.job=j.id
            WHERE j.tenant=:t AND j.warehouse=:w AND j.kind='COUNT' AND j.before_qty<>j.qty
        ) c LEFT JOIN LATERAL (
            SELECT string_agg(order_no||CASE WHEN kind='IN' THEN ' 入' ELSE ' 出' END||qty,'、' ORDER BY occurred) refs,
                   sum(CASE WHEN kind='IN' THEN qty ELSE -qty END) net
            FROM events WHERE material=c.material AND (c.lot IS NULL OR lot=c.lot)
            AND occurred BETWEEN c.started AND c.finished
            AND ((kind='IN' AND target_cell=c.cell) OR (kind='OUT' AND source_cell=c.cell))
        ) e ON true
        """;

    public record Query(String q,String doc,String material,String lot,String state,LocalDate from,LocalDate to,Integer page,Boolean asc,UUID jobId) {
        public Query(String q,String doc,String material,String lot,String state,LocalDate from,LocalDate to,Integer page,Boolean asc) {
            this(q,doc,material,lot,state,from,to,page,asc,null);
        }
    }
    public record Page(String warehouse,LocalDate day,String summary,long total,List<Map<String,Object>> rows) {}

    // What-if only. Today's own allocations cover that order before shared stock.
    static String compare(long available,long overdue,long uncovered) {
        if(available<0 || overdue<0 || uncovered<0) return "数据异常，暂停测算。";
        long after=Math.addExact(available,overdue);
        return "当前可用 "+available+" 件，今日业务日出库未被本单预占覆盖的需求 "+uncovered+" 件，当前缺口 "
            +Math.max(0L,uncovered-available)+" 件。假设释放其他业务日超期订单预占 "+overdue+
            " 件，可用变为 "+after+" 件，剩余缺口 "+Math.max(0L,uncovered-after)+
            " 件。仅按数量模拟，未核对批次与拣货条件，原订单可能缺货，未执行释放。";
    }

    private String simulate(Map<String,Object> args) {
        var rows=db.queryForList("""
            WITH pending AS (
              SELECT a.business_day,a.due_day,a.expected-a.actual AS demand,coalesce(h.qty,0) AS held
              FROM wms_activity a
              LEFT JOIN wms_order_detail d USING(tenant,warehouse,kind,order_no,material)
              LEFT JOIN wms_reservation h ON h.tenant=a.tenant AND h.warehouse=a.warehouse AND h.kind=a.kind
                AND h.order_no=a.order_no AND h.material=a.material AND h.released IS NULL
              WHERE a.tenant=:t AND a.warehouse=:w AND a.material=:material AND a.kind='outbound'
                AND a.completed_day IS NULL AND d.cancelled_at IS NULL
                AND (a.business_day=current_date OR a.due_day<current_date)
            )
            SELECT coalesce(sum(held) FILTER(WHERE due_day<current_date AND business_day<>current_date),0) overdue,
                   coalesce(sum(greatest(0,demand-held)) FILTER(WHERE business_day=current_date),0) uncovered
            FROM pending
            """,args);
        var row=rows.get(0);
        return compare(((Number)args.get("available")).longValue(),((Number)row.get("overdue")).longValue(),
                       ((Number)row.get("uncovered")).longValue());
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page search(String kind,Query query){
        var p=AccessService.current();
        p.require("inventory:read");
        var args=new HashMap<String,Object>();
        args.put("t",p.tenant());
        args.put("w",p.warehouse());
        args.put("actor",p.user());
        args.put("role",p.role());
        boolean review=p.permissions().contains("transfer:approve");
        args.put("review",review);
        boolean jobs="jobs".equals(kind);
        if(!jobs && query.jobId!=null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String sql=switch(kind){
            case "handovers" -> {
                if(query.doc==null || query.doc.isBlank() || query.doc.length()>64
                    || query.q!=null || query.material!=null || query.lot!=null || query.state!=null
                    || query.from!=null || query.to!=null)
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                if(!Boolean.TRUE.equals(db.queryForObject("SELECT to_regclass('public.wms_handover') IS NOT NULL",
                        args,Boolean.class))) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
                yield HANDOVERS;
            }
            case "jobs" -> {
                args.put("reviewJobs",p.reviewJobs());
                if(java.util.stream.Stream.of(query.q,query.doc,query.jobId).filter(Objects::nonNull).count()!=1
                    || (query.q!=null && query.q.isBlank()) || (query.doc!=null && query.doc.isBlank()))
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                yield JOBS;
            }
            case "receipts","shipments" -> {
                args.put("type",kind.equals("receipts")?"inbound":"outbound");
                args.put("job",kind.equals("receipts")?"IN":"OUT");
                yield ORDERS;
            }
            case "holds" -> HOLDS;
            case "batches" -> BATCHES;
            case "transferlog" -> {
                if(!review) p.require("transfer:request");
                yield TRANSFERS;
            }
            case "counts" -> COUNTS;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        };
        int page=query.page==null?1:query.page;
        if(page<1 || page>100000 || (query.from!=null && query.to!=null && query.from.isAfter(query.to)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        boolean simulation=kind.equals("holds") && "SIMULATE".equals(query.state);
        if(simulation && (query.material==null || query.material.isBlank() || query.from!=null || query.to!=null
                || query.doc!=null || query.q!=null || query.lot!=null)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        StringBuilder where=new StringBuilder(" WHERE true");
        if(query.jobId!=null) {
            args.put("jobId",query.jobId.toString());
            where.append(" AND doc=:jobId");
        }
        for(String key:List.of("q","doc","material","lot","state")){
            String v=switch(key){case "q"->query.q;case "doc"->query.doc;case "material"->query.material;case "lot"->query.lot;default->query.state;};
            if(v==null || v.isBlank()) continue;
            if(v.length()>128) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            args.put(key,v.strip());
            if(jobs && key.equals("q")) where.append(" AND (box=:q OR dest=:q)");
            else if(jobs && key.equals("doc")) where.append(" AND order_no=:doc");
            else if(key.equals("q")) where.append(" AND strpos(lower(concat_ws(' ',doc,material,lot)),lower(:q))>0");
            else if(key.equals("state") && v.equals("OUTSTANDING")) where.append(" AND state IN ('PENDING','APPROVED','READY')");
            else if(simulation && key.equals("state")) where.append(" AND overdue IS TRUE AND order_day<>current_date");
            else if(kind.equals("holds") && key.equals("state") && v.equals("OVERDUE")) where.append(" AND overdue IS TRUE");
            else if(key.equals("state") && v.equals("UNFINISHED")) where.append(" AND state IN ('OPEN','SHORT','UNKNOWN')");
            else where.append(" AND ").append(key).append("=:").append(key);
        }
        if(query.from!=null){where.append(" AND day>=:start");args.put("start",query.from);}
        if(query.to!=null){where.append(" AND day<=:stop");args.put("stop",query.to);}
        args.put("offset",20*(page-1));
        String cte=Set.of("counts","batches").contains(kind)?"WITH events AS NOT MATERIALIZED ("+EVENTS+") ":"";
        String base=cte+"SELECT *,count(*) OVER() AS matches FROM ("+sql+") records"+where;
        boolean asc=Boolean.TRUE.equals(query.asc);
        var rows=db.queryForList(base+" ORDER BY stamp "+(asc?"ASC":"DESC")+" NULLS LAST,doc,material,lot,evidence LIMIT 20 OFFSET :offset",args);
        long total=rows.isEmpty()?0:((Number)rows.get(0).get("matches")).longValue();
        String summary=switch(kind){
            case "handovers" -> "按订单物料行核对。登记情况不证明凭证有效或实物已签收。";
            case "jobs" -> "按作业创建日期查询授权记录。过账流水不证明实物签收，未接入独立子任务。交接记录请按单号另查。";
            case "receipts" -> "按业务日和订单物料行统计；超期不等于已查明原因。";
            case "shipments" -> "按单行独立测算，待发量对比当前可用量加本单有效预占，不承诺多单同时满足。";
            case "counts" -> "仅比对已完成盘点及同物料、同库位盘点时段内的出入流水，不能认定因果。";
            case "batches" -> "按已登记的事件和现存记录展示。快照不证明中间流转，缺失节点不推断。";
            case "transferlog" -> "仅当前接收仓及有权查看的来源仓。以两仓过账记录为准。";
            default -> "按有效预占明细核对，已释放数量不计入占用。";
        };
        if(kind.equals("holds") && args.containsKey("material")){
            var inventory=db.queryForList("""
                SELECT i.reserved_qty,i.total_qty-i.reserved_qty-i.frozen_qty AS available,coalesce(sum(h.qty),0) linked
                FROM wms_inventory i LEFT JOIN wms_reservation h
                  ON i.tenant=h.tenant AND i.warehouse=h.warehouse AND i.material_code=h.material AND h.released IS NULL
                WHERE i.tenant=:t AND i.warehouse=:w AND i.material_code=:material GROUP BY i.reserved_qty,i.total_qty,i.frozen_qty
                """,args);
            if(inventory.isEmpty()) summary="物料未建账，无法核对。";
            else {
                long held=((Number)inventory.get(0).get("reserved_qty")).longValue();
                long linked=((Number)inventory.get(0).get("linked")).longValue();
                args.put("available",inventory.get(0).get("available"));
                summary=args.get("material")+" 总账预占 "+held+" 件，全部有效订单明细 "+linked+" 件，差额 "+(held-linked)+" 件。"
                        +(held==linked?"":"明细与总账未对齐，不能推断缺失订单。");
                if(simulation) summary+=held==linked?simulate(args):"暂停模拟。";
            }
        }
        if(kind.equals("holds") && "OVERDUE".equals(args.get("state")))
            summary+=" 筛选应完成日早于今天且未完成的有效预占，超期不代表允许释放。";
        return new Page(p.warehouse(),LocalDate.now(),summary,total,rows);
    }
}
