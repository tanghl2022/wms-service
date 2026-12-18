package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/** 只保存用户主动提交的问题，范围与身份由鉴权入口提供。 */
record KnowledgeFeedback(JdbcTemplate db) {
    Object handle(String action, JsonNode data, String tenant, String warehouse, String user) {
        return switch (action) {
            case "feedback" -> {
                String question = data.path("question").asText("").strip();
                String vote = data.path("vote").asText("");
                if (question.isBlank() || question.length() > 300 || !Set.of("helpful","missing").contains(vote))
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                db.update("INSERT INTO kb_feedback(id,tenant,warehouse,author,question,vote) VALUES(?,?,?,?,?,?)",
                    UUID.randomUUID().toString(),tenant,warehouse,user,question,vote);
                yield Map.of("ok",true);
            }
            case "issues" -> db.queryForList("""
                SELECT id,question,created FROM kb_feedback WHERE tenant=? AND warehouse=?
                AND vote='missing' AND resolved_by IS NULL ORDER BY created,id LIMIT 50
                """,tenant,warehouse);
            case "resolve" -> {
                int changed = db.update("""
                    UPDATE kb_feedback SET resolved_by=?,resolved_at=CURRENT_TIMESTAMP
                    WHERE tenant=? AND warehouse=? AND id=? AND resolved_by IS NULL AND vote='missing'
                    """,user,tenant,warehouse,data.path("id").asText(""));
                if (changed != 1) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                yield Map.of("ok",true);
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        };
    }
}
