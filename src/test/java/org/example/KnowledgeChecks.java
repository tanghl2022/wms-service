package org.example;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.controller.KnowledgeController;
import org.example.service.AccessService;
import org.springframework.context.ApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

final class KnowledgeChecks {
    static void run(ApplicationContext ctx) {
        var access=ctx.getBean(AccessService.class);
        var kb=ctx.getBean(KnowledgeController.class);
        var json=new ObjectMapper();
        var req=json.createObjectNode().put("base","制度").put("title","复核").put("rev",1);
        req.putArray("chunks").addObject().put("text","复核").put("enabled",true).put("page",1);
        access.enter("demo7","A","root","platform");
        var sql=ctx.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
        sql.execute("CREATE TABLE IF NOT EXISTS kb_strategy(tenant varchar,warehouse varchar,base_id varchar,name varchar,config text)");
        sql.execute("CREATE TABLE IF NOT EXISTS kb_source(tenant varchar,warehouse varchar,base_id varchar,title varchar,rev int,config text,pages text,original_name varchar,original_base64 text)");
        kb.run("create",req);
        req.put("name","默认").putObject("config").put("mode","heading");
        kb.run("save-strategy",req);
        assertTrue(kb.run("strategies",req).toString().contains("heading"));
        req.put("filename","复核.md").put("original","dGVzdA==").put("seq",1).put("mode","preview");
        req.putArray("pages").add("原始内容");
        req.withArray("chunks").addObject().put("page",2).put("enabled",true).put("text","保留");
        kb.run("upload",req);
        var rows=json.valueToTree(kb.run("chunks",req));
        assertEquals(2,rows.size());
        req.put("index",0).put("text","修正").put("enabled",false).put("chunkId",rows.get(1).get("chunkId").asText());
        assertThrows(ResponseStatusException.class,()->kb.run("edit",req));
        req.put("chunkId",rows.get(0).get("chunkId").asText());
        kb.run("edit",req);
        var after=json.valueToTree(kb.run("chunks",req));
        assertEquals(rows.get(1),after.get(1));
        assertEquals("修正",after.get(0).get("text").asText());
        assertFalse(after.get(0).get("enabled").asBoolean());
        assertTrue(kb.run("source",req).toString().contains("原始内容"));
        assertEquals("[]",kb.run("corpus",req).toString());
        kb.run("publish",req);
        req.put("index",0).put("text","修改").put("enabled",true);
        assertThrows(ResponseStatusException.class,()->kb.run("edit",req));
        kb.run("upload",req);
        kb.run("publish",req.put("rev",2));
        assertTrue(kb.run("reference",req).toString().contains("原始内容"));
        assertTrue(kb.run("reference",req.put("mode","download")).toString().contains("dGVzdA=="));
        org.example.controller.ReferenceChecks.verify(sql,json,req);
        kb.run("toggle",req.put("enabled",false));
        assertThrows(ResponseStatusException.class,()->kb.run("reference",req));
        kb.run("toggle",req.put("enabled",true));
        assertThrows(ResponseStatusException.class,()->kb.run("reference",req.put("seq",99)));
        req.put("seq",2);
        kb.run("publish",req.put("rev",1));
        assertThrows(ResponseStatusException.class,()->kb.run("reference",req));
        assertThrows(ResponseStatusException.class,()->kb.run("reference",req.put("rev",2)));
        req.put("rev",1);
        var live=json.valueToTree(kb.run("corpus",req)).get(0);
        assertEquals(1,live.get("rev").asInt());
        assertEquals(1,live.get("chunks").size());
        assertEquals(2,live.get("chunks").get(0).get("seq").asInt());
        kb.run("toggle",req.put("enabled",false));
        assertEquals("[]",kb.run("corpus",req).toString());
        kb.run("toggle",req.put("enabled",true));
        access.enter("demo7","B","root","platform");
        assertEquals("[]",kb.run("corpus",req).toString());
        AccessService.clear();
    }
}
