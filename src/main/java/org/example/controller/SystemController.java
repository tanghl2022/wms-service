package org.example.controller;

import org.example.service.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/system")
public class SystemController {
    private final AdminService admin;
    private final AccountService accounts;
    public SystemController(AdminService admin,AccountService accounts) {
        this.admin=admin;
        this.accounts=accounts;
    }
    public record Login(String tenant,String user,String password) {}
    public record Scope(String warehouse,String role) {}
    private String token(String authorization) {
        if (!authorization.startsWith("Bearer ")) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return authorization.substring(7);
    }
    @PostMapping("/login")
    public AccountService.Login login(@RequestBody Login body) {
        return accounts.login(body.tenant(),body.user(),body.password());
    }
    @PostMapping("/switch")
    public AccountService.Login change(@RequestHeader("Authorization") String authorization,@RequestBody Scope scope) {
        return accounts.change(token(authorization),scope.warehouse(),scope.role());
    }
    @PostMapping("/logout")
    public void logout(@RequestHeader("Authorization") String authorization) {
        accounts.logout(token(authorization));
    }
    @GetMapping("/manage/{page}")
    public Object load(@RequestHeader("Authorization") String authorization,@PathVariable String page) {
        return admin.load(token(authorization),page);
    }
    @PostMapping("/manage/{page}")
    public void save(@RequestHeader("Authorization") String authorization,@PathVariable String page,
                     @RequestBody AdminService.Edit body) {
        admin.save(token(authorization),page,body);
    }
    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public void conflict() {}
}
