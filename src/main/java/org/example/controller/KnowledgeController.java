package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.example.service.AccessService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import jakarta.annotation.PreDestroy;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class KnowledgeController {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final JdbcTemplate business;
    private final HikariDataSource pool;
    private final TransactionTemplate transaction;

    @PreDestroy
    void close() {
        if (pool != null) pool.close();
    }

    public KnowledgeController(JdbcTemplate business, ObjectMapper json,
            @Value("${wms.kb.url:}") String url, @Value("${wms.kb.user:}") String user,
            @Value("${wms.kb.password:}") String password) {
        this.business = business;
        if (url.isBlank()) {
            pool = null;
            db = business;
        } else {
            pool = new HikariDataSource();
            pool.setJdbcUrl(url);
            pool.setUsername(user);
            pool.setPassword(password);
            pool.setMaximumPoolSize(6);
            pool.setConnectionTimeout(4000);
            pool.setPoolName("knowledge");
            db = new JdbcTemplate(pool);
            db.queryForList("SELECT base_id FROM kb_base WHERE false");
        }
        transaction = new TransactionTemplate(new JdbcTransactionManager(Objects.requireNonNull(db.getDataSource())));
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

    public Object run(@PathVariable String action, @RequestBody JsonNode data) {
        return transaction.execute(status -> handle(action, data));
    }

    private Object handle(String action, JsonNode data) {
        var p=AccessService.current();
        p.require("inventory:read");
        var t=p.tenant();
        var w=p.warehouse();
        if (action.equals("reference"))
            return new KnowledgeReference(db,json).read(data,t,w,p.role(),p.permissions().contains("admin:knowledge"));
        if(Set.of("vector-status","vector-pending","vector-write","hybrid").contains(action))
            return new KnowledgeVectors(db).handle(action,data,p);
        if (Set.of("policies","configure","scores","evaluate").contains(action)) p.require("admin:ai");
        else if (!Set.of("corpus","record","policy","feedback").contains(action)) p.require("admin:knowledge");
        if (Set.of("feedback","issues","resolve").contains(action))
            return new KnowledgeFeedback(db).handle(action,data,t,w,p.user());
        switch (action) {
            case "configure" -> {
                String model=data.path("model").asText(""), guidance=data.path("guidance").asText("").strip();
                check(model.matches("[A-Za-z0-9_./:-]{1,128}") && guidance.length()<=800);
                db.update("INSERT INTO kb_assistant_policy(tenant,warehouse,model_id,guidance,author) VALUES(?,?,?,?,?)",
                    t,w,model,guidance,p.user());
                return Map.of("ok",true);
            }
            case "policies","policy" -> {
                return db.query("""
                    SELECT id,model_id,guidance,author,created FROM kb_assistant_policy
                    WHERE tenant=? AND warehouse=? ORDER BY id DESC LIMIT ?
                    """,(r,i)->Map.of("id",r.getLong(1),"model",r.getString(2),"guidance",r.getString(3),
                    "author",r.getString(4),"created",r.getString(5)),t,w,action.equals("policy")?1:15);
            }
            case "evaluate" -> {
                int count=data.path("count").asInt(), hits=data.path("hits").asInt(-1);
                check(count>0 && count<=30 && hits>=0 && hits<=count);
                db.update("INSERT INTO kb_evaluation(tenant,warehouse,author,case_count,matched) VALUES(?,?,?,?,?)",t,w,p.user(),count,hits);
                return Map.of("ok",true);
            }
            case "scores" -> {
                return db.query("""
                    SELECT created,author,case_count,matched FROM kb_evaluation
                    WHERE tenant=? AND warehouse=? ORDER BY id DESC LIMIT 15
                    """,(r,i)->Map.of("time",r.getString(1),"author",r.getString(2),"count",r.getInt(3),"hits",r.getInt(4)),t,w);
            }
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
                return business.queryForList("SELECT id FROM sys_role WHERE tenant=? ORDER BY id",String.class,t);
            }
            case "bases" -> {
                var grants = new HashMap<String,List<String>>();
                db.query("SELECT base_id,role_id FROM kb_reader WHERE tenant=? AND warehouse=? ORDER BY role_id",
                    r -> { grants.computeIfAbsent(r.getString(1), k -> new ArrayList<>()).add(r.getString(2)); },t,w);
                return db.query("SELECT base_id,enabled FROM kb_base WHERE tenant=? AND warehouse=? ORDER BY base_id",
                    (r,i)->Map.of("base",r.getString(1),"enabled",r.getBoolean(2),"roles",
                        grants.getOrDefault(r.getString(1),List.of())),t,w);
            }
            case "corpus" -> {
                return db.query("""
                    SELECT v.base_id,v.title,v.rev,c.chunk_id,c.seq,c.page_no,c.content,c.enabled,c.section_path,c.chunk_kind,c.parent_no,s.original_name,
                        CASE WHEN row_number() OVER(PARTITION BY v.base_id,v.title,v.rev ORDER BY c.seq)=1 THEN e.vectors END AS vectors
                    FROM kb_version v JOIN kb_base b
                    ON b.tenant=v.tenant AND b.warehouse=v.warehouse AND b.base_id=v.base_id
                    JOIN kb_chunk c ON c.tenant=v.tenant AND c.warehouse=v.warehouse AND c.base_id=v.base_id
                      AND c.title=v.title AND c.rev=v.rev AND c.enabled
                    LEFT JOIN kb_source s ON s.tenant=v.tenant AND s.warehouse=v.warehouse AND s.base_id=v.base_id
                        AND s.title=v.title AND s.rev=v.rev
                    LEFT JOIN kb_vector_index e ON e.tenant=v.tenant AND e.warehouse=v.warehouse AND e.base_id=v.base_id
                    AND e.title=v.title AND e.rev=v.rev AND e.encoder_id=?
                    WHERE v.tenant=? AND v.warehouse=? AND b.enabled AND state='live'
                    AND (?='' OR v.base_id=?)
                    AND ( ? OR NOT EXISTS(SELECT 1 FROM kb_reader k WHERE k.tenant=v.tenant AND k.warehouse=v.warehouse AND k.base_id=v.base_id)
                    OR EXISTS(SELECT 1 FROM kb_reader k WHERE k.tenant=v.tenant AND k.warehouse=v.warehouse AND k.base_id=v.base_id AND k.role_id=?))
                    ORDER BY v.base_id,v.title,v.rev,c.seq
                    """,r->{
                        var docs=json.createArrayNode();
                        com.fasterxml.jackson.databind.node.ObjectNode doc=null;
                        while(r.next()){
                            if(doc==null || !doc.path("base").asText().equals(r.getString(1))
                                || !doc.path("title").asText().equals(r.getString(2)) || doc.path("rev").asInt()!=r.getInt(3)){
                                doc=docs.addObject().put("base",r.getString(1)).put("title",r.getString(2)).put("rev",r.getInt(3));
                                doc.put("filename",r.getString("original_name"));
                                doc.putArray("chunks");
                                String vectors=r.getString("vectors");
                                doc.set("vectors",vectors==null?json.createArrayNode():parse(vectors));
                            }
                            ((com.fasterxml.jackson.databind.node.ArrayNode)doc.get("chunks")).add(chunk(r));
                        }
                        return docs;
                    },data.path("encoder").asText(""),t,w,data.path("base").asText(""),data.path("base").asText(""),p.permissions().contains("admin:knowledge"),p.role());
            }
        }
        String base=data.path("base").asText("").strip();
        check(!base.isBlank() && base.length()<=64);
        if (action.equals("create")) {
            db.update("INSERT INTO kb_base VALUES(?,?,?,true)",t,w,base);
            return Map.of("ok",true);
        }
        check(!db.queryForList("SELECT base_id FROM kb_base WHERE tenant=? AND warehouse=? AND base_id=? FOR UPDATE",t,w,base).isEmpty());
        if(action.equals("strategies")){
            return db.query("SELECT name,config FROM kb_strategy WHERE tenant=? AND warehouse=? AND base_id=? ORDER BY name",
                (r,i)->Map.of("name",r.getString(1),"config",parse(r.getString(2))),t,w,base);
        }
        if(action.equals("save-strategy")){
            String name=data.path("name").asText("").strip();
            var config=data.path("config");
            check(!name.isBlank() && name.length()<=64 && config.isObject() && config.toString().length()<4096);
            db.update("DELETE FROM kb_strategy WHERE tenant=? AND warehouse=? AND base_id=? AND name=?",t,w,base,name);
            db.update("INSERT INTO kb_strategy(tenant,warehouse,base_id,name,config) VALUES(?,?,?,?,?)",t,w,base,name,config.toString());
            return Map.of("ok",true);
        }
        if(action.equals("acl")) {
            var roles=data.path("roles");
            check(roles.isArray() && roles.size()<=200);
            db.update("DELETE FROM kb_reader WHERE tenant=? AND warehouse=? AND base_id=?",t,w,base);
            for(var role:roles) {
                check(role.isTextual() && Boolean.TRUE.equals(business.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM sys_role WHERE tenant=? AND id=?)", Boolean.class,t,role.asText())));
                db.update("INSERT INTO kb_reader(tenant,warehouse,base_id,role_id) VALUES(?,?,?,?)",t,w,base,role.asText());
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
                SELECT v.title,v.rev,v.state,v.author,v.created,
                    (SELECT count(*) FROM kb_chunk c WHERE c.tenant=v.tenant AND c.warehouse=v.warehouse
                      AND c.base_id=v.base_id AND c.title=v.title AND c.rev=v.rev)
                FROM kb_version v WHERE tenant=? AND warehouse=? AND base_id=? ORDER BY title,rev DESC
                """,(r,i)->Map.of("title",r.getString(1),"rev",r.getInt(2),"state",r.getString(3),
                "author",r.getString(4),"created",r.getString(5),"count",r.getInt(6)),t,w,base);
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
            db.update("INSERT INTO kb_version(tenant,warehouse,base_id,title,rev,state,author) VALUES(?,?,?,?,?,'draft',?)",
                t,w,base,title,rev,p.user());
            List<Object[]> batch=new ArrayList<>();
            for(var c:chunks){
                batch.add(new Object[]{t,w,base,title,rev,batch.size()+1,c.get("page").asInt(),c.get("text").asText(),
                    c.get("enabled").asBoolean(),c.path("section").asText(null),c.path("kind").asText(null),
                    c.hasNonNull("parent")?c.get("parent").asInt():null});
            }
            db.batchUpdate("""
                INSERT INTO kb_chunk(tenant,warehouse,base_id,title,rev,seq,page_no,content,enabled,section_path,chunk_kind,parent_no)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
                """,batch);
            if(data.has("pages")){
                var pages=data.path("pages");
                var config=data.path("config");
                check(pages.isArray() && !pages.isEmpty() && pages.size()<=5000 && pages.toString().length()<=6000000
                    && config.isObject() && config.toString().length()<4096);
                for(var page:pages)check(page.isTextual());
                db.update("INSERT INTO kb_source(tenant,warehouse,base_id,title,rev,config,pages) VALUES(?,?,?,?,?,?,?)",
                    t,w,base,title,rev,config.toString(),pages.toString());
                new KnowledgeReference(db,json).attach(data,t,w,base,title,rev);
            }
            return Map.of("rev",rev);
        }
        int rev=data.path("rev").asInt();
        if(action.equals("source")){
            return db.query("SELECT config,pages FROM kb_source"+target,
                (r,i)->Map.of("config",parse(r.getString(1)),"pages",parse(r.getString(2))),t,w,base,title,rev);
        }
        var states=db.queryForList("SELECT state FROM kb_version"+target,String.class,t,w,base,title,rev);
        check(states.size()==1);
        String enabledCount="SELECT COUNT(*) FROM kb_chunk"+target+" AND enabled";
        switch(action) {
            case "index" -> {
                String encoder=data.path("encoder").asText("");
                JsonNode vectors=data.path("vectors");
                check(encoder.matches("[0-9a-f]{64}") && vectors.isArray() &&
                    vectors.size()==db.queryForObject(enabledCount,Integer.class,t,w,base,title,rev));
                for(var vector:vectors) check(vector.isTextual() && vector.asText().length()<=24000);
                check(db.queryForObject("SELECT count(*) FROM kb_version"+target+" AND state='live'",Integer.class,t,w,base,title,rev)==1);
                db.update("DELETE FROM kb_vector_index"+target+" AND encoder_id=?",t,w,base,title,rev,encoder);
                db.update("INSERT INTO kb_vector_index VALUES(?,?,?,?,?,?,?)",t,w,base,title,rev,encoder,vectors.toString());
                return Map.of("ok",true);
            }
            case "chunks" -> {
                return db.query("SELECT * FROM kb_chunk"+target+" ORDER BY seq",(r,i)->chunk(r),t,w,base,title,rev);
            }
            case "edit" -> {
                int index=data.path("index").asInt(-1);
                String text=data.path("text").asText("").strip();
                check("draft".equals(states.get(0)) && index>=0 && index<500 && !text.isBlank() && text.length()<=1000 && data.path("enabled").isBoolean());
                long id=data.path("chunkId").asLong(-1);
                check(!data.has("chunkId") || id>0);
                check(db.update("UPDATE kb_chunk SET content=?,enabled=?"+target+" AND seq=? AND (?=-1 OR chunk_id=?)",
                    text,data.get("enabled").asBoolean(),t,w,base,title,rev,index+1,id,id)==1);
                // 编辑后的发布内容可能与原件不同，禁止通过原件绕过删改。
                db.update("UPDATE kb_source SET original_name=NULL,original_base64=NULL"+target,t,w,base,title,rev);
            }
            case "publish" -> {
                check(db.queryForObject(enabledCount,Integer.class,t,w,base,title,rev)>0);
                db.update("UPDATE kb_version SET state='archived'"+scope+" AND state='live'",t,w,base,title);
                check(db.update("UPDATE kb_version SET state='live'"+target,t,w,base,title,rev)==1);
            }
            case "withdraw" -> check(db.update("UPDATE kb_version SET state='archived'"+target+" AND state='live'",t,w,base,title,rev)==1);
            default -> check(false);
        }
        return Map.of("ok",true);
    }

    private JsonNode chunk(java.sql.ResultSet r) throws java.sql.SQLException {
        var c=json.createObjectNode().put("chunkId",r.getString("chunk_id")).put("seq",r.getInt("seq"))
            .put("page",r.getInt("page_no")).put("text",r.getString("content")).put("enabled",r.getBoolean("enabled"));
        if(r.getString("section_path")!=null)c.put("section",r.getString("section_path"));
        if(r.getString("chunk_kind")!=null)c.put("kind",r.getString("chunk_kind"));
        if(r.getObject("parent_no")!=null)c.put("parent",r.getInt("parent_no"));
        return c;
    }
}
