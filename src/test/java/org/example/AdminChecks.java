package org.example;

import org.example.service.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.ApplicationContext;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

final class AdminChecks {
    static void run(ApplicationContext ctx) {
        var admin=ctx.getBean(AdminService.class);
        var account=ctx.getBean(AccountService.class);
        var db=ctx.getBean(JdbcTemplate.class);
        String password="fixture-only-strong";
        admin.provision("demo7","临时租户","A","root",password,true);
        assertThrows(ResponseStatusException.class,()->account.login("demo7","root","bad"));
        var token=account.login("demo7","root",password).token();
        admin.save(token,"warehouses",new AdminService.Edit("B","二号仓",true,null,null,null,null,null,null,true));
        assertThrows(ResponseStatusException.class,()->account.change(token,"C","platform"));
        String next=account.change(token,"B","platform").token();
        assertThrows(ResponseStatusException.class,()->account.resolve(token));
        assertEquals("B",account.resolve(next).warehouse());
        admin.save(next,"dictionary",new AdminService.Edit("A","正常",true,"status",null,null,null,null,null,true));
        assertEquals(1,((List<?>)admin.load(next,"dictionary").get("rows")).size());
        assertThrows(ResponseStatusException.class,()->admin.save(next,"roles",new AdminService.Edit(
            "forged","越权",true,null,null,null,null,List.of("users"),null,true)));
        assertEquals(0,db.queryForObject("SELECT count(*) FROM sys_role WHERE id='forged'",Integer.class));
        admin.save(next,"roles",new AdminService.Edit("staff","员工",true,null,null,null,null,List.of("home","report"),null,true));
        admin.save(next,"users",new AdminService.Edit("test","测试",true,null,password,"A","staff",null,null,true));
        String staff=account.login("demo7","test",password).token();
        assertThrows(ResponseStatusException.class,()->admin.load(staff,"users"));
        assertThrows(ResponseStatusException.class,()->account.change(staff,"B","staff"));
        admin.save(next,"roles",new AdminService.Edit("staff","员工",false,null,null,null,null,List.of(),null,false));
        assertThrows(ResponseStatusException.class,()->account.resolve(staff));
        admin.save(next,"tenants",new AdminService.Edit("second","第二租户",true,null,password,"main",null,null,null,true));
        String other=account.login("second","admin",password).token();
        assertThrows(ResponseStatusException.class,()->admin.load(other,"tenants"));
        assertEquals(0,((List<?>)admin.load(other,"dictionary").get("rows")).size());
        assertTrue(((List<?>)admin.load(next,"logins").get("rows")).size()>=3);
        assertTrue(((List<?>)admin.load(next,"operations").get("rows")).size()>=5);
        account.logout(next);
        assertThrows(ResponseStatusException.class,()->account.resolve(next));
        AccessService.clear();
    }
}
