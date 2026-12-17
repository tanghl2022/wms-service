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
        sql.execute("CREATE TABLE IF NOT EXISTS kb_source(tenant varchar,warehouse varchar,base_id varchar,title varchar,rev int,config text,pages text)");
        kb.run("create",req);
        req.put("name","默认").putObject("config").put("mode","heading");
        kb.run("save-strategy",req);
        assertTrue(kb.run("strategies",req).toString().contains("heading"));
        req.putArray("pages").add("原始内容");
        kb.run("upload",req);
        assertTrue(kb.run("source",req).toString().contains("原始内容"));
        assertEquals("[]",kb.run("corpus",req).toString());
        kb.run("publish",req);
        req.put("index",0).put("text","修改").put("enabled",true);
        assertThrows(ResponseStatusException.class,()->kb.run("edit",req));
        kb.run("upload",req);
        kb.run("publish",req.put("rev",2));
        kb.run("publish",req.put("rev",1));
        assertTrue(kb.run("corpus",req).toString().contains("rev=1"));
        kb.run("toggle",req.put("enabled",false));
        assertEquals("[]",kb.run("corpus",req).toString());
        kb.run("toggle",req.put("enabled",true));
        access.enter("demo7","B","root","platform");
        assertEquals("[]",kb.run("corpus",req).toString());
        AccessService.clear();
    }
}
