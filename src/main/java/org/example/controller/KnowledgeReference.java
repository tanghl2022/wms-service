package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.Map;
import java.util.Set;

/** 原件随知识版本保存。引用标识仅作定位，每一次读取均重新校验权限。 */
record KnowledgeReference(JdbcTemplate db, ObjectMapper json) {
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final String KEY = " WHERE tenant=? AND warehouse=? AND base_id=? AND title=? AND rev=?";

    void attach(JsonNode data,String t,String w,String base,String title,int rev) {
        int previous = data.path("sourceRev").asInt();
        if (previous > 0 && previous < rev) {
            db.update("UPDATE kb_source SET (original_name,original_base64)=(SELECT original_name,original_base64 FROM kb_source"
                + KEY + " AND pages=?)" + KEY, t,w,base,title,previous,data.path("pages").toString(),t,w,base,title,rev);
            return;
        }
        if (!data.has("original")) return;
        String name=data.path("filename").asText("");
        String bytes=data.path("original").asText("");
        if (name.length()>255 || name.contains("/") || name.contains("\\") || name.chars().anyMatch(Character::isISOControl)
            || !name.matches("(?i).+[.](pdf|docx|txt|md)") || bytes.isEmpty() || bytes.length()>((MAX_BYTES+2)/3)*4)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        try {
            if (java.util.Base64.getDecoder().decode(bytes).length>MAX_BYTES)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        } catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
        db.update("UPDATE kb_source SET original_name=?,original_base64=?"+KEY,name,bytes,t,w,base,title,rev);
    }

    Object read(JsonNode request,String tenant,String warehouse,String role,boolean admin) {
        String mode=request.path("mode").asText("");
        if (!Set.of("preview","download").contains(mode)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        boolean file=mode.equals("download");
        String sql="SELECT s.original_name,"+(file?"s.original_base64":"s.pages")+"""
             FROM kb_source s JOIN kb_version v USING(tenant,warehouse,base_id,title,rev)
             JOIN kb_base b ON b.tenant=s.tenant AND b.warehouse=s.warehouse AND b.base_id=s.base_id
             JOIN kb_chunk c ON c.tenant=s.tenant AND c.warehouse=s.warehouse AND c.base_id=s.base_id
               AND c.title=s.title AND c.rev=s.rev
             WHERE s.tenant=? AND s.warehouse=? AND s.base_id=? AND s.title=? AND s.rev=? AND c.seq=?
               AND b.enabled AND v.state='live' AND c.enabled AND s.original_name IS NOT NULL
               AND s.original_base64 IS NOT NULL
               AND NOT EXISTS(SELECT 1 FROM kb_chunk x WHERE x.tenant=s.tenant AND x.warehouse=s.warehouse
                 AND x.base_id=s.base_id AND x.title=s.title AND x.rev=s.rev AND NOT x.enabled)
               AND (? OR NOT EXISTS(SELECT 1 FROM kb_reader r WHERE r.tenant=s.tenant AND r.warehouse=s.warehouse AND r.base_id=s.base_id)
                 OR EXISTS(SELECT 1 FROM kb_reader r WHERE r.tenant=s.tenant AND r.warehouse=s.warehouse AND r.base_id=s.base_id AND r.role_id=?))
            """;
        var rows=db.query(sql,(r,i)->{
            if (file) return Map.of("filename",r.getString(1),"content",r.getString(2));
            try { return Map.of("filename",r.getString(1),"pages",json.readTree(r.getString(2))); }
            catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
        },tenant,warehouse,request.path("base").asText(""),request.path("title").asText(""),
          request.path("rev").asInt(),request.path("seq").asInt(),admin,role);
        if (rows.size()!=1) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return rows.get(0);
    }
}
