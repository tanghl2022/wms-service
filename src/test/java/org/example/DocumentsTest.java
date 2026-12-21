package org.example;

import org.example.service.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class DocumentsTest {
    /** 使用只读 CTE 样本验证单行关联，不改动业务表。 */
    @Test @EnabledIfEnvironmentVariable(named="WMS_TEST_JAVA_PASSWORD",matches=".+")
    void linkedJobs() {
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:5432/std_wms_ai",
                "wms_java_login",System.getenv("WMS_TEST_JAVA_PASSWORD"));
        var db=new JdbcTemplate(ds);
        try {
            new AccessService(db).enter("sim37","WH001","admin","platform");
            // 以只读 CTE 检验租户、仓库、单号和敏感索引投影。
            var handovers=new DocumentService(new NamedParameterJdbcTemplate(db) {
                @Override public <T> T queryForObject(String sql,java.util.Map<String,?> args,Class<T> type) {
                    return type.cast(Boolean.TRUE);
                }
                @Override public java.util.List<java.util.Map<String,Object>> queryForList(
                        String sql, java.util.Map<String,?> args) {
                    String fixture="""
                        WITH sample AS (
                            SELECT t tenant,w warehouse,o order_no,'M' material,'inbound' kind,'H1' record_no,
                                now() transferred_at,'private' deliverer_ref,NULL::text receiver_ref,'secret' proof_ref
                            FROM (VALUES ('sim37','WH001','A'),('other','WH001','A'),
                                ('sim37','WH002','A'),('sim37','WH001','AA')) v(t,w,o))
                        """;
                    return super.queryForList(fixture+sql.replace("public.wms_handover","sample"),args);
                }
            });
            var records=handovers.search("handovers",new DocumentService.Query(null,"A",null,null,null,null,null,1,null));
            assertEquals(1,records.total());
            String projection=records.rows().toString();
            assertTrue(projection.contains("接收方未登记") && projection.contains("已登记凭证索引"));
            assertFalse(projection.contains("private") || projection.contains("secret"));
            assertThrows(ResponseStatusException.class,()->handovers.search("handovers",
                new DocumentService.Query(null,null,null,null,null,null,null,1,null)));
            var jobs=new DocumentService(new NamedParameterJdbcTemplate(db) {
                @Override public java.util.List<java.util.Map<String,Object>> queryForList(
                        String sql, java.util.Map<String,?> args) {
                    String fixture="""
                        WITH wms_job AS (
                            SELECT t tenant,w warehouse,gen_random_uuid() id,'M' material,now() created,1 qty,
                                'PENDING' state,'L' lot,'A' order_no,NULL::bigint transfer_id,'IN' kind,
                                'BX' box,1 slot,NULL::text dest,NULL::int dest_slot,NULL::timestamp decided,'admin' creator
                            FROM (VALUES ('sim37','WH001'),('other','WH001'),('sim37','WH002')) v(t,w))
                        """;
                    return super.queryForList(fixture+sql,args);
                }
            });
            var first=jobs.search("jobs",new DocumentService.Query(null,"A",null,null,null,null,null,1,null));
            assertEquals(1,first.total());
            assertTrue(first.rows().get(0).get("evidence").toString().contains("未查到过账流水"));
            assertEquals(1,jobs.search("jobs",new DocumentService.Query("BX",null,null,null,null,null,null,1,null)).total());
            assertEquals(0,jobs.search("jobs",new DocumentService.Query("B",null,null,null,null,null,null,1,null)).total());
            assertThrows(ResponseStatusException.class,()->jobs.search("jobs",
                new DocumentService.Query(null,null,null,null,null,null,null,1,null)));
            var docs=new DocumentService(new NamedParameterJdbcTemplate(db) {
                @Override public java.util.List<java.util.Map<String,Object>> queryForList(
                        String sql, java.util.Map<String,?> args) {
                    String fixture="""
                        WITH wms_activity(tenant,warehouse,kind,order_no,material,business_day,expected,actual,due_day,completed_day) AS (
                            VALUES ('sim37','WH001','inbound','A','M',current_date,4,2,current_date,NULL::date),
                                           ('sim37','WH001','inbound','C','M',current_date,4,2,current_date,NULL::date)),
                        wms_inventory AS (SELECT * FROM public.wms_inventory WHERE false),
                        wms_order_detail AS (SELECT * FROM public.wms_order_detail WHERE false),
                        wms_reservation AS (SELECT * FROM public.wms_reservation WHERE false),
                        wms_job(tenant,warehouse,kind,order_no,material,id,created,state,transfer_id,qty,lot,box,slot) AS (
                            SELECT t,w,k,o,m,gen_random_uuid(),now()+n*interval '1 second',s,NULL::bigint,1,'L','B',1 FROM (VALUES
                            ('sim37','WH001','IN','A','M',1,'DONE'),('sim37','WH001','IN','A','M',2,'PENDING'),
                            ('sim37','WH002','IN','A','M',3,'DONE'),('other','WH001','IN','A','M',4,'DONE'),
                            ('sim37','WH001','OUT','A','M',5,'DONE'),('sim37','WH001','IN','A','X',6,'DONE'),
                            ('sim37','WH001','IN','B','M',7,'DONE')) v(t,w,k,o,m,n,s)
                        )
                        """;
                    return super.queryForList(fixture+sql,args);
                }
            });
            var empty=new DocumentService.Query(null,"C",null,null,null,null,null,1,null);
            assertTrue(docs.search("receipts",empty).rows().toString().contains("未查到关联仓内作业"));
            var q=new DocumentService.Query(null,"A",null,null,null,null,null,1,null);
            var page=docs.search("receipts",q);
            assertEquals(1,page.total());
            String evidence=page.rows().get(0).get("evidence").toString();
            assertTrue(evidence.contains("关联仓内作业 2 笔") && evidence.endsWith("待处理"),evidence);
        } finally { AccessService.clear(); }
    }

    @Test void jobScope() {
        var profile=new AccessService.Profile("T","W","U","R","","","","",java.util.List.of(),java.util.Set.of("posting:request"));
        assertFalse(profile.reviewJobs());
        var denied=new AccessService.Profile("T","W","U","R","","","","",java.util.List.of(),java.util.Set.of("inventory:read"));
        assertEquals(403,assertThrows(ResponseStatusException.class,denied::reviewJobs).getStatusCode().value());
    }

    @Test void anonymousDenied(){
        AccessService.clear();
        assertEquals(403,assertThrows(ResponseStatusException.class,
            ()->new DocumentService(null).search("holds",null)).getStatusCode().value());
    }
    @Test @EnabledIfEnvironmentVariable(named="WMS_TEST_PG",matches="true")
    void sixQuestions(){
        var db=new JdbcTemplate(new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:5432/std_wms_ai","postgres",System.getenv("WMS_TEST_PASSWORD")));
        var docs=new DocumentService(new NamedParameterJdbcTemplate(db));
        var auth=new AccessService(db);
        try {
            auth.enter("sim37","WH001","admin","platform");
            var q=new DocumentService.Query(null,null,null,null,null,null,null,1,true);
            var holds=new DocumentService.Query(null,null,"MAT002",null,"HELD",null,null,1,null);
            assertTrue(docs.search("receipts",q).rows().toString().contains("质检"));
            assertTrue(docs.search("shipments",q).rows().toString().contains("缺口 13 件"));
            assertEquals(2,docs.search("holds",holds).total());
            var simulation=docs.search("holds",new DocumentService.Query(null,null,"MAT002",null,"SIMULATE",null,null,1,null));
            assertTrue(simulation.summary().contains("未执行释放"));
            assertTrue(simulation.rows().stream().allMatch(r->"HELD".equals(r.get("state"))));
            var overdue=docs.search("holds",new DocumentService.Query(null,null,"MAT002",null,"OVERDUE",null,null,1,null));
            assertEquals(docs.search("holds",holds).rows().stream().filter(r->Boolean.TRUE.equals(r.get("overdue"))).count(),overdue.total());
            assertTrue(overdue.rows().stream().allMatch(r->"HELD".equals(r.get("state")) && r.get("evidence").toString().contains("订单超期")));
            assertTrue(docs.search("holds",holds).summary().contains("差额 0 件"));
            assertTrue(docs.search("batches",q).rows().toString().contains("STAGE-01"));
            assertTrue(docs.search("transferlog",q).total()>0);
            assertTrue(docs.search("counts",q).rows().toString().contains("OUT-4901"));
            auth.enter("sztrial","WH001","operator","requester");
            assertEquals(0,docs.search("holds",holds).total());
            assertEquals(403,assertThrows(ResponseStatusException.class,()->docs.search("transferlog",q)).getStatusCode().value());
        } finally { AccessService.clear(); }
    }
}
