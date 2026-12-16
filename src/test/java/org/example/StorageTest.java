package org.example;

import org.example.controller.StorageController;
import org.example.service.AccountService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StorageTest {
    @Test void missingSessionNeverQueriesInventory() {
        var db=mock(JdbcTemplate.class);
        var accounts=mock(AccountService.class);
        var controller=new StorageController(db,accounts);
        assertEquals(401,assertThrows(ResponseStatusException.class,
            () -> controller.layout("", "MAT002")).getStatusCode().value());
        verifyNoInteractions(db,accounts);
    }
}
