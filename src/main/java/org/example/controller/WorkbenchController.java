package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import org.example.service.WorkbenchService;
import org.example.service.AccountService;
import org.springframework.web.bind.annotation.*;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController

public class WorkbenchController {
    private final WorkbenchService service;

    private final AccountService accounts;
    public WorkbenchController(WorkbenchService service,AccountService accounts) {
        this.accounts=accounts;
        this.service = service;
    }

    @PostMapping("/api/system/workbench/{action}")
    public Object run(@PathVariable String action,@RequestBody JsonNode data,
                      @RequestHeader(value="Authorization",defaultValue="") String auth) throws Exception {
        if(!auth.startsWith("Bearer ")) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        accounts.resolve(auth.substring(7));
        return service.run(action,data);
    }

    @PostMapping("/api/wms/workbench/ledger")
    public Object ledger(@RequestBody JsonNode data,@RequestHeader("X-Wms-Session") String session) throws Exception {
        if(!session.matches("ws_[a-f0-9]{64}")) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return service.run("ledger",data);
    }

    @ExceptionHandler({ConcurrencyFailureException.class,DataIntegrityViolationException.class})
    @ResponseStatus(HttpStatus.CONFLICT)
    public void conflict() {}
}
