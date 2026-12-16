package org.example.controller;

import org.example.service.AccountService;
import org.example.service.DocumentService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class DocumentController {
    private final AccountService accounts;
    private final DocumentService docs;
    public DocumentController(AccountService accounts,DocumentService docs){
        this.accounts=accounts;
        this.docs=docs;
    }

    @GetMapping("/api/system/documents/{kind}")
    public DocumentService.Page page(@PathVariable String kind,@ModelAttribute DocumentService.Query query,
                                     @RequestHeader(value="Authorization",defaultValue="") String auth){
        if(!auth.startsWith("Bearer ")) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        accounts.resolve(auth.substring(7));
        return docs.search(kind,query);
    }

    @GetMapping("/api/wms/documents/{kind}")
    public DocumentService.Page analysis(@PathVariable String kind,@ModelAttribute DocumentService.Query query){
        return docs.search(kind,query);
    }
}
