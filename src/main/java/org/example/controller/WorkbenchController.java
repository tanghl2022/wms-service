package org.example.controller;

import com.fasterxml.jackson.databind.JsonNode;
import org.example.service.WorkbenchService;
import org.springframework.web.bind.annotation.*;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/wms/workbench")
public class WorkbenchController {
    private final WorkbenchService service;

    public WorkbenchController(WorkbenchService service) {
        this.service = service;
    }

    @PostMapping("/{action}")
    public Object run(@PathVariable String action,@RequestBody JsonNode data,
                      @RequestHeader("X-Wms-Session") String session) throws Exception {
        if(!session.matches("ws_[a-f0-9]{64}")) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return service.run(action,data);
    }

    @ExceptionHandler({ConcurrencyFailureException.class,DataIntegrityViolationException.class})
    @ResponseStatus(HttpStatus.CONFLICT)
    public void conflict() {}
}
