package org.example.controller;

import org.example.service.AccountService;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class HumanFreezeController {
    private final AccountService accounts;
    private final ProposalController proposals;
    public HumanFreezeController(AccountService accounts,ProposalController proposals){
        this.accounts=accounts;
        this.proposals=proposals;
    }

    public record Input(String id,String material,int quantity,Boolean approved,String remark){}
    @PostMapping("/api/system/freeze/{action:create|inspect|decide}")
    public Object run(@PathVariable String action,@RequestBody Input input,
                      @RequestHeader(value="Authorization",defaultValue="") String auth){
        if(!auth.startsWith("Bearer ")) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var p=accounts.resolve(auth.substring(7));
        boolean review=action.equals("decide") || action.equals("inspect") && p.permissions().contains("freeze:approve");
        p.require(review?"freeze:approve":"freeze:request");
        if(input.id()==null || !input.id().matches("[a-zA-Z0-9_-]{1,96}") ||
            (input.remark()!=null && input.remark().length()>1000)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var c=new ProposalController.Command(action,input.id(),p.tenant(),p.warehouse(),p.user(),
            review?"approver":"operator",0,input.material(),input.quantity(),input.approved(),input.remark());
        return action.equals("inspect")?proposals.inspectCommand(c):proposals.executeCommand(action,c);
    }
}
