package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.example.service.AccessService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class KnowledgeController {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    public KnowledgeController(JdbcTemplate db, ObjectMapper json) {
        this.db=db;
        this.json=json;
    }

    private static void check(boolean ok) {
        if (!ok) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    private JsonNode parse(String body) {
        try { return json.readTree(body); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    @PostMapping("/api/wms/knowledge/{action}")
    @Transactional
    public Object run(@PathVariable String action, @RequestBody JsonNode data) {
        var p=AccessService.current();
        p.require("inventory:read");
        var t=p.tenant();
        var w=p.warehouse();
        if (!Set.of("corpus","record").contains(action)) p.require("admin:knowledge");
        switch (action) {
            case "record" -> {
                var kind=data.path("kind").asText();
                int hits=data.path("hits").asInt(-1);
                check(Set.of("test","answer").contains(kind) && hits>=0 && hits<=10);
                db.update("INSERT INTO kb_usage(tenant,warehouse,kind,hits) VALUES(?,?,?,?)",t,w,kind,hits);
                return Map.of("ok",true);
            }
            case "usage" -> {
                return db.query("""
                    SELECT kind,count(*),sum(CASE WHEN hits>0 THEN 1 ELSE 0 END),sum(hits)
                    FROM kb_usage WHERE tenant=? AND warehouse=? GROUP BY kind
                    """,(r,i)->Map.of("kind",r.getString(1),"total",r.getLong(2),
                        "matched",r.getLong(3),"hits",r.getLong(4)),t,w);
            }
            case "roles" -> {
                return db.queryForList("SELECT id FROM sys_role WHERE tenant=? ORDER BY id",String.class,t);
            }
            case "bases" -> {
                return db.query("SELECT base_id,enabled FROM kb_base WHERE tenant=? AND warehouse=? ORDER BY base_id",
                    (r,i)->Map.of("base",r.getString(1),"enabled",r.getBoolean(2),"roles",
                        db.queryForList("SELECT role_id FROM kb_reader WHERE tenant=? AND warehouse=? AND base_id=?",String.class,t,w,r.getString(1))),t,w);
            }
            case "corpus" -> {
                return db.query("""
                    SELECT v.base_id,title,rev,body FROM kb_version v JOIN kb_base b
                    ON b.tenant=v.tenant AND b.warehouse=v.warehouse AND b.base_id=v.base_id
                    WHERE v.tenant=? AND v.warehouse=? AND b.enabled AND state='live'
                    AND (?='' OR v.base_id=?)
                    AND ( ? OR NOT EXISTS(SELECT 1 FROM kb_reader k WHERE k.tenant=v.tenant AND k.warehouse=v.warehouse AND k.base_id=v.base_id)
                    OR EXISTS(SELECT 1 FROM kb_reader k WHERE k.tenant=v.tenant AND k.warehouse=v.warehouse AND k.base_id=v.base_id AND k.role_id=?))
                    ORDER BY v.base_id,title
                    """,(r,i)->{
                        var chunks=json.createArrayNode();
                        int n=0;
                        for(var c:parse(r.getString(4))) {
                            n++;
                            if(c.path("enabled").asBoolean()) chunks.add(mapChunk(c,n));
                        }
                        return Map.of("base",r.getString(1),"title",r.getString(2),"rev",r.getInt(3),"chunks",chunks);
                    },t,w,data.path("base").asText(""),data.path("base").asText(""),p.permissions().contains("admin:knowledge"),p.role());
            }
        }
        String base=data.path("base").asText("").strip();
        check(!base.isBlank() && base.length()<=64);
        if (action.equals("create")) {
            db.update("INSERT INTO kb_base VALUES(?,?,?,true)",t,w,base);
            return Map.of("ok",true);
        }
        check(!db.queryForList("SELECT base_id FROM kb_base WHERE tenant=? AND warehouse=? AND base_id=? FOR UPDATE",t,w,base).isEmpty());
        if(action.equals("acl")) {
            var roles=data.path("roles");
            check(roles.isArray() && roles.size()<=200);
            db.update("DELETE FROM kb_reader WHERE tenant=? AND warehouse=? AND base_id=?",t,w,base);
            for(var role:roles) {
                check(role.isTextual() && db.update("""
                    INSERT INTO kb_reader SELECT tenant,?,?,id FROM sys_role WHERE tenant=? AND id=?
                    """,w,base,t,role.asText())==1);
            }
            return Map.of("ok",true);
        }
        if(action.equals("toggle")) {
            check(data.path("enabled").isBoolean());
            db.update("UPDATE kb_base SET enabled=? WHERE tenant=? AND warehouse=? AND base_id=?",data.get("enabled").asBoolean(),t,w,base);
            return Map.of("ok",true);
        }
        if(action.equals("versions")) {
            return db.query("""
                SELECT title,rev,state,author,created,body FROM kb_version
                WHERE tenant=? AND warehouse=? AND base_id=? ORDER BY title,rev DESC
                """,(r,i)->Map.of("title",r.getString(1),"rev",r.getInt(2),"state",r.getString(3),
                "author",r.getString(4),"created",r.getString(5),"count",parse(r.getString(6)).size()),t,w,base);
        }
        String title=data.path("title").asText("").strip();
        check(!title.isBlank() && title.length()<=100);
        String scope=" WHERE tenant=? AND warehouse=? AND base_id=? AND title=?";
        String target=scope+" AND rev=?";
        if(action.equals("upload")) {
            var chunks=data.path("chunks");
            check(chunks.isArray() && chunks.size()>0 && chunks.size()<=500);
            for(var c:chunks) check(c.path("page").asInt()>0 && c.path("enabled").isBoolean()
                && !c.path("text").asText("").isBlank() && c.path("text").asText().length()<=1000);
            int rev=db.queryForObject("SELECT COALESCE(MAX(rev),0)+1 FROM kb_version"+scope,Integer.class,t,w,base,title);
            db.update("INSERT INTO kb_version(tenant,warehouse,base_id,title,rev,state,author,body) VALUES(?,?,?,?,?,'draft',?,?)",
                t,w,base,title,rev,p.user(),chunks.toString());
            return Map.of("rev",rev);
        }
        int rev=data.path("rev").asInt();
        var rows=db.queryForList("SELECT body FROM kb_version"+target,String.class,t,w,base,title,rev);
        check(rows.size()==1);
        var chunks=parse(rows.get(0));
        switch(action) {
            case "chunks" -> { return chunks; }
            case "edit" -> {
                int index=data.path("index").asInt(-1);
                String text=data.path("text").asText("").strip();
                check(chunks.has(index) && !text.isBlank() && text.length()<=1000 && data.path("enabled").isBoolean());
                ((com.fasterxml.jackson.databind.node.ObjectNode)chunks.get(index)).put("text",text).put("enabled",data.get("enabled").asBoolean());
                check(db.update("UPDATE kb_version SET body=?"+target+" AND state='draft'",chunks.toString(),t,w,base,title,rev)==1);
            }
            case "publish" -> {
                check(chunks.findValues("enabled").stream().anyMatch(x->x.asBoolean()));
                db.update("UPDATE kb_version SET state='archived'"+scope+" AND state='live'",t,w,base,title);
                check(db.update("UPDATE kb_version SET state='live'"+target,t,w,base,title,rev)==1);
            }
            case "withdraw" -> check(db.update("UPDATE kb_version SET state='archived'"+target+" AND state='live'",t,w,base,title,rev)==1);
            default -> check(false);
        }
        return Map.of("ok",true);
    }

    private JsonNode mapChunk(JsonNode c,int n) {
        return json.createObjectNode().put("seq",n).put("page",c.get("page").asInt()).put("text",c.get("text").asText());
    }
}
