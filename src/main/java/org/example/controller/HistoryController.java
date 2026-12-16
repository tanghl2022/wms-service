package org.example.controller;

import java.util.List;
import org.example.service.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class HistoryController {
    private final AccountService accounts;
    private final JdbcTemplate db;
    public HistoryController(AccountService accounts,JdbcTemplate db) {
        this.accounts=accounts;
        this.db=db;
    }
    public record Turn(String thread,String id,String question,String answer,String time) {}
    private AccessService.Profile owner(String auth) {
        if(!auth.startsWith("Bearer ")) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var p=accounts.resolve(auth.substring(7));
        p.require("inventory:read");
        return p;
    }
    @GetMapping("/api/system/manage/history")
    public List<Turn> recent(@RequestHeader("Authorization") String auth) {
        var p=owner(auth);
        return db.query("""
            SELECT thread_id,turn_id,question,answer,created FROM sys_chat_turn
            WHERE tenant=? AND warehouse=? AND user_id=? AND role_id=? ORDER BY id DESC LIMIT 100
            """,(r,n)->new Turn(r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5)),
            p.tenant(),p.warehouse(),p.user(),p.role());
    }
    @PostMapping("/api/system/manage/history")
    public void append(@RequestHeader("Authorization") String auth,@RequestBody Turn turn) {
        var p=owner(auth);
        if(turn.thread()==null || !turn.thread().matches("[A-Za-z0-9_-]{1,96}") ||
            turn.id()==null || !turn.id().matches("[A-Za-z0-9_-]{1,64}") || turn.question()==null ||
            turn.question().isBlank() || turn.question().length()>10000 || turn.answer()==null ||
            turn.answer().length()>100000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        db.update("""
            INSERT INTO sys_chat_turn(tenant,warehouse,user_id,role_id,thread_id,turn_id,question,answer)
            VALUES(?,?,?,?,?,?,?,?)
            """,p.tenant(),p.warehouse(),p.user(),p.role(),turn.thread(),turn.id(),turn.question(),turn.answer());
    }
}
