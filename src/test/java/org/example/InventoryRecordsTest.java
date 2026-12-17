package org.example;

import org.example.controller.WarehouseViewsController;
import org.example.service.AccessService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InventoryRecordsTest {
    @Test void exactMaterialAndPermissions() {
        var db=new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:records;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"));
        db.execute("CREATE TABLE wms_box_slot(tenant varchar,warehouse varchar,material varchar,lot varchar,box varchar,qty int)");
        db.update("INSERT INTO wms_box_slot VALUES ('T','W','MAT1','L','B',3),('T','W','MAT10','L','C',6),('T','X','MAT1','L','D',9)");
        var views=new WarehouseViewsController(null,new NamedParameterJdbcTemplate(db));
        var session="ws_"+"a".repeat(64);
        var profile=new AccessService.Profile("T","W","u","r","","","","",
            List.of(new AccessService.Menu("lotstock","","",""),new AccessService.Menu("freezes","","","")),Set.of("inventory:read"));
        try(var auth=mockStatic(AccessService.class)){
            auth.when(AccessService::current).thenReturn(profile);
            var result=(Map<?,?>)views.records(session,"lotstock","MAT1",1);
            var rows=(List<?>)result.get("rows");
            assertEquals(1,rows.size());
            assertEquals(3,((Number)((Map<?,?>)rows.get(0)).get("数量")).intValue());
            assertEquals(false,result.get("more"));
            for(String kind:List.of("boxstock","freezes","stocks"))
                assertThrows(ResponseStatusException.class,()->views.records(session,kind,"MAT1",1));
            assertThrows(ResponseStatusException.class,()->views.records("", "lotstock","MAT1",1));
            assertThrows(ResponseStatusException.class,()->views.records(session,"lotstock","%",1));
            assertThrows(ResponseStatusException.class,()->views.records(session,"lotstock","MAT1",0));
        }
    }
}
