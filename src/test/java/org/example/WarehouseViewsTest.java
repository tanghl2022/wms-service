package org.example;

import org.example.controller.WarehouseViewsController;
import org.example.service.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WarehouseViewsTest {
    @Test void rejectsUnauthenticated(){
        assertEquals(401,assertThrows(ResponseStatusException.class,()->new WarehouseViewsController(null,null)
            .list("","stocks","",1)).getStatusCode().value());
    }
    @Test @EnabledIfEnvironmentVariable(named="WMS_TEST_PG",matches="true")
    void scopedQueries(){
        var db=new JdbcTemplate(new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:5432/std_wms_ai","postgres",System.getenv("WMS_TEST_PASSWORD")));
        var accounts=mock(AccountService.class);
        var views=new WarehouseViewsController(accounts,new NamedParameterJdbcTemplate(db));
        try{
            var p=new AccessService(db).enter("sim37","WH001","admin","platform");
            when(accounts.resolve("test")).thenReturn(p);
            for(String code:"areas shelves cells boxes materials stocks cellstock lotstock boxstock movements receiptlines shipmentlines putaway picking countplan countorders".split(" ")){
                assertTrue(views.list("Bearer test",code,"MAT",1).toString().contains("WH001"),code);
            }
            assertThrows(ResponseStatusException.class,()->views.list("Bearer test","freezes","",1));
            var reviewer=new AccessService(db).enter("sztrial","WH001","reviewer","reviewer");
            if(reviewer.permissions().contains("freeze:approve")){
                when(accounts.resolve("review")).thenReturn(reviewer);
                assertNotNull(views.list("Bearer review","freezes","",1));
            }
            assertThrows(ResponseStatusException.class,()->views.list("Bearer test","not-a-menu","",1));
            assertThrows(ResponseStatusException.class,()->views.list("Bearer test","stocks","",0));
        }finally{AccessService.clear();}
    }
}
