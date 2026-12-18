package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import org.example.service.AccessService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

final class KnowledgeVectors {
    private final NamedParameterJdbcTemplate db;
    KnowledgeVectors(JdbcTemplate jdbc){db=new NamedParameterJdbcTemplate(jdbc);}
    private static void check(boolean ok){
        if(!ok)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
    private static String vector(JsonNode node){
        check(node.isArray() && node.size()==1024);
        double norm=0;
        for(var n:node){
            check(n.isNumber() && Float.isFinite(n.floatValue()));
            norm+=n.doubleValue()*n.doubleValue();
        }
        check(norm>0 && Double.isFinite(norm));
        return node.toString();
    }
    Object handle(String action,JsonNode data,AccessService.Profile p){
        Map<String,Object> a=new HashMap<>();
        String encoder=data.path("encoder").asText("");
        String base=data.path("base").asText("");
        check(base.length()<=64 && (encoder.isEmpty()||encoder.matches("[a-f0-9]{64}")));
        a.put("t",p.tenant());a.put("w",p.warehouse());a.put("base",base);a.put("encoder",encoder);
        if(action.equals("hybrid")){
            String query=data.path("query").asText("").strip();
            check(!query.isEmpty() && query.length()<=600);
            a.put("query",query);a.put("admin",p.permissions().contains("admin:knowledge"));a.put("role",p.role());
            boolean dense=data.hasNonNull("vector");
            if(dense){
                check(!encoder.isEmpty());
                a.put("vec",vector(data.get("vector")));
                db.getJdbcTemplate().execute("SET LOCAL hnsw.iterative_scan = 'strict_order'");
                db.getJdbcTemplate().execute("SET LOCAL hnsw.ef_search = 100");
            }
            return db.queryForList(PREFIX+(dense?DENSE:EMPTY)+FUSION,a);
        }
        p.require("admin:knowledge");
        check(!base.isBlank());
        if(action.equals("vector-status")){
            return db.queryForMap("""
                SELECT count(*) total,count(e.chunk_id) indexed,
                 count(*) FILTER(WHERE v.state='live' AND c.enabled) live,
                 count(e.chunk_id) FILTER(WHERE v.state='live' AND c.enabled) ready,
                 (SELECT extversion FROM pg_extension WHERE extname='vector') extension
                FROM kb_chunk c JOIN kb_version v USING(tenant,warehouse,base_id,title,rev)
                LEFT JOIN kb_embedding e ON e.chunk_id=c.chunk_id AND e.encoder_id=:encoder
                WHERE c.tenant=:t AND c.warehouse=:w AND c.base_id=:base
                """,a);
        }
        check(!encoder.isEmpty());
        a.put("publishedOnly",data.path("publishedOnly").asBoolean(false));
        if(action.equals("vector-pending")){
            boolean single=data.has("rev");
            if(single){a.put("title",data.path("title").asText());a.put("rev",data.path("rev").asInt());}
            return db.queryForList("""
                SELECT c.chunk_id AS id,c.content AS text,md5(c.content) AS digest,(v.state='live' AND c.enabled) AS published
                FROM kb_chunk c JOIN kb_version v USING(tenant,warehouse,base_id,title,rev)
                WHERE c.tenant=:t AND c.warehouse=:w AND c.base_id=:base
                  AND (NOT :publishedOnly OR (v.state='live' AND c.enabled))
                  AND NOT EXISTS(SELECT FROM kb_embedding e WHERE e.chunk_id=c.chunk_id AND e.encoder_id=:encoder)
                """+(single?" AND c.title=:title AND c.rev=:rev ":" ")+
                "ORDER BY (v.state='live' AND c.enabled) DESC,c.chunk_id LIMIT 8",a);
        }
        check(action.equals("vector-write"));
        var items=data.path("items");
        String model=data.path("model").asText("");
        check(items.isArray() && items.size()>0 && items.size()<=8 && !model.isBlank() && model.length()<=128);
        a.put("model",model);
        int inserted=0;
        for(var item:items){
            a.put("id",item.path("id").asLong());a.put("digest",item.path("digest").asText());
            a.put("vec",vector(item.path("vector")));
            inserted+=db.update("""
                WITH locked AS (
                 SELECT c.chunk_id FROM kb_chunk c JOIN kb_version v USING(tenant,warehouse,base_id,title,rev)
                 WHERE c.tenant=:t AND c.warehouse=:w AND c.base_id=:base
                 AND c.chunk_id=:id AND md5(c.content)=:digest
                 AND (NOT :publishedOnly OR (v.state='live' AND c.enabled)) FOR UPDATE OF c,v
                )
                INSERT INTO kb_embedding(chunk_id,encoder_id,model_name,embedding)
                SELECT chunk_id,:encoder,:model,CAST(:vec AS vector) FROM locked ON CONFLICT DO NOTHING
                """,a);
        }
        return Map.of("indexed",inserted);
    }
    private static final String PREFIX="""
        WITH authorized AS MATERIALIZED (
            SELECT v.tenant,v.warehouse,v.base_id,v.title,v.rev FROM kb_version v
            JOIN kb_base b USING(tenant,warehouse,base_id)
            WHERE v.tenant=:t AND v.warehouse=:w AND b.enabled AND v.state='live'
            AND (:base='' OR v.base_id=:base)
            AND (:admin OR NOT EXISTS(SELECT FROM kb_reader r WHERE r.tenant=v.tenant AND r.warehouse=v.warehouse AND r.base_id=v.base_id)
                OR EXISTS(SELECT FROM kb_reader r WHERE r.tenant=v.tenant AND r.warehouse=v.warehouse AND r.base_id=v.base_id AND r.role_id=:role))
        ), eligible AS MATERIALIZED (
            SELECT c.chunk_id,l.dl FROM authorized a JOIN kb_chunk c USING(tenant,warehouse,base_id,title,rev)
            JOIN kb_lengths l USING(chunk_id) WHERE c.enabled
        ), stats AS (SELECT count(*) AS n,avg(dl) AS avgdl FROM eligible),
        matched AS (
            SELECT t.chunk_id,t.tf,f.dl,count(*) OVER(PARTITION BY t.term) df
            FROM kb_terms t JOIN eligible f USING(chunk_id)
            WHERE t.term IN (SELECT kb_words(:query))
        ), lexical AS (
            SELECT chunk_id,sum(ln(1+(n-df+0.5)/(df+0.5))*tf*2.2/(tf+1.2*(0.25+0.75*dl/greatest(avgdl,1)))) AS score
            FROM matched CROSS JOIN stats GROUP BY chunk_id ORDER BY score DESC,chunk_id LIMIT 40
        ), dense AS (
        """;
    private static final String DENSE="""
        SELECT e.chunk_id,e.embedding <=> CAST(:vec AS vector) AS distance
        FROM kb_embedding e WHERE e.encoder_id=:encoder AND e.chunk_id IN (SELECT chunk_id FROM eligible)
        ORDER BY e.embedding <=> CAST(:vec AS vector) LIMIT 40
        """;
    private static final String EMPTY="SELECT NULL::bigint AS chunk_id, NULL::float8 AS distance WHERE false";
    private static final String FUSION="""
        ), votes AS (
            SELECT chunk_id,1.0/(60+row_number() OVER(ORDER BY score DESC,chunk_id)) vote FROM lexical
            UNION ALL
            SELECT chunk_id,1.0/(60+row_number() OVER(ORDER BY distance,chunk_id)) FROM dense WHERE distance<=0.55
        ), top_hits AS (
            SELECT chunk_id,sum(vote) AS rrf FROM votes GROUP BY chunk_id ORDER BY rrf DESC,chunk_id LIMIT 12
        )
        SELECT c.base_id AS base,c.title,c.rev,c.page_no AS page,c.seq,c.content AS text,h.rrf,
            c.section_path AS section,c.chunk_id::text AS "chunkId",src.original_name AS filename,
            d.distance, l.score AS bm25,
            CASE WHEN c.parent_no>0 THEN (
                SELECT string_agg(s.content,chr(10) ORDER BY s.seq)
                FROM kb_chunk s WHERE s.tenant=c.tenant AND s.warehouse=c.warehouse AND s.base_id=c.base_id
                AND s.title=c.title AND s.rev=c.rev AND s.parent_no=c.parent_no AND s.enabled
            ) END AS context
        FROM top_hits h JOIN kb_chunk c USING(chunk_id) LEFT JOIN dense d USING(chunk_id) LEFT JOIN lexical l USING(chunk_id)
        LEFT JOIN kb_source src ON src.tenant=c.tenant AND src.warehouse=c.warehouse AND src.base_id=c.base_id
            AND src.title=c.title AND src.rev=c.rev
        ORDER BY h.rrf DESC,c.chunk_id
        """;
}
