package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

/** 验证原件授权不沿用先前检索时的身份。 */
public final class ReferenceChecks {
    public static void verify(JdbcTemplate sql,ObjectMapper json,JsonNode req) {
        var reader = new org.example.controller.KnowledgeReference(sql,json);
        assertThrows(ResponseStatusException.class,()->reader.read(req,"demo7","B","reader",false));
        assertThrows(ResponseStatusException.class,()->reader.read(req,"other","A","reader",false));
        sql.update("INSERT INTO kb_reader(tenant,warehouse,base_id,role_id) VALUES(?,?,?,?)","demo7","A","制度","platform");
        assertThrows(ResponseStatusException.class,()->reader.read(req,"demo7","A","reader",false));
        assertTrue(reader.read(req,"demo7","A","platform",false).toString().contains("dGVzdA=="));
    }
}
