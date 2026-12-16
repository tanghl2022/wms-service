package org.example;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.example.service.WorkbenchService.*;
import org.springframework.web.server.ResponseStatusException;
class WorkbenchTest {
    @Test void posting(){
        assertEquals(7,after("IN",4,3,2));
        assertEquals(2,after("OUT",4,2,2));
        assertEquals(2,after("MOVE",4,2,2));
        assertEquals(0,after("COUNT",4,0,4));
    }
    @Test void protectsHoldsAndOverflow(){
        assertThrows(ResponseStatusException.class,()->after("OUT",5,4,3));
        assertThrows(ResponseStatusException.class,()->after("COUNT",5,0,3));
        assertThrows(ResponseStatusException.class,()->after("IN",1,Integer.MAX_VALUE,1));
    }
}
