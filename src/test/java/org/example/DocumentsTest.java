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
