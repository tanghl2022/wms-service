package org.example.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.service.AccessService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class KnowledgeVectorsTest {
    private AccessService.Profile user(String tenant,boolean admin){
        return new AccessService.Profile(tenant,"WH001","test","test","","","","",List.of(),
            admin?Set.of("inventory:read","admin:knowledge"):Set.of("inventory:read"));
    }
    @Test void denyAccess(){
        var q=new ObjectMapper().createObjectNode().put("base","A");
        var service=new KnowledgeVectors(new JdbcTemplate(new DriverManagerDataSource()));
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.handle("vector-pending",q,user("A",false))).getStatusCode().value());
    }
    @Test @EnabledIfEnvironmentVariable(named="WMS_TEST_PG",matches="true")
    void hybridRollback(){
        var ds=new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:5432/wms_knowledge","postgres",System.getenv("WMS_TEST_PASSWORD"));
        var db=new JdbcTemplate(ds);
        new TransactionTemplate(new JdbcTransactionManager(ds)).executeWithoutResult(tx->{
            tx.setRollbackOnly();
            db.execute("SET LOCAL ROLE wms_kb_app");
            var service=new KnowledgeVectors(db);
            var json=new ObjectMapper();
            var p=user("sim37",true);
            String base=db.queryForObject("SELECT base_id FROM kb_version WHERE tenant='sim37' AND warehouse='WH001' AND state='live' ORDER BY rev DESC LIMIT 1",String.class);
            var q=json.createObjectNode().put("base",base).put("query","入库").put("encoder","a".repeat(64)).put("model","test");
            assertTrue(service.handle("vector-status",q,p).toString().contains("extension"));
            q.put("publishedOnly",true);
            json.valueToTree(service.handle("vector-pending",q,p)).forEach(r->assertTrue(r.path("published").asBoolean()));
            var row=json.valueToTree(service.handle("vector-pending",q,p)).get(0);
            assertNotNull(row);
            var item=q.putArray("items").addObject().put("id",row.get("id").asLong()).put("digest","stale");
            var vector=item.putArray("vector").add(1);
            assertThrows(ResponseStatusException.class,()->service.handle("vector-write",q,p));
            for(int i=1;i<1024;i++)vector.add(0);
            assertEquals(Map.of("indexed",0),service.handle("vector-write",q,p));
            item.put("digest",row.get("digest").asText());
            assertEquals(Map.of("indexed",1),service.handle("vector-write",q,p));
            assertEquals(Map.of("indexed",0),service.handle("vector-write",q,p));
            q.set("vector",vector);
            assertFalse(json.valueToTree(service.handle("hybrid",q,p)).isEmpty());
            assertTrue(json.valueToTree(service.handle("hybrid",q,user("other",true))).isEmpty());
            q.remove("vector");
            q.put("query",row.get("text").asText().substring(0,Math.min(50,row.get("text").asText().length())));
            assertFalse(json.valueToTree(service.handle("hybrid",q,p)).isEmpty());
        });
    }
}
