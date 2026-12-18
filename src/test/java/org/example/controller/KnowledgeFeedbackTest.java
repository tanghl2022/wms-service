package org.example.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class KnowledgeFeedbackTest {
    @Test void scopeAndClose() {
        var db = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:feedback;DB_CLOSE_DELAY=-1"));
        db.execute("CREATE TABLE kb_feedback(id varchar,tenant varchar,warehouse varchar,author varchar,question varchar,vote varchar,created timestamp,resolved_by varchar,resolved_at timestamp)");
        var service = new KnowledgeFeedback(db);
        var data = new ObjectMapper().createObjectNode().put("question","流程").put("vote","missing");
        service.handle("feedback",data,"a","w","u");
        data.put("id",db.queryForObject("select id from kb_feedback",String.class));
        assertThrows(ResponseStatusException.class,()->service.handle("resolve",data,"a","other","admin"));
        assertEquals("[]",service.handle("issues",data,"b","w","admin").toString());
        service.handle("resolve",data,"a","w","admin");
        assertEquals("[]",service.handle("issues",data,"a","w","admin").toString());
    }
}
