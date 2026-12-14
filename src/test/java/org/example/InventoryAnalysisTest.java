package org.example;

import org.example.dto.InventoryDetailResponse;
import org.example.service.InventoryAnalysisService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.*;

class InventoryAnalysisTest {
    private final InventoryAnalysisService service = new InventoryAnalysisService();

    @ParameterizedTest
    @CsvSource({"5,HIGH", "10,MEDIUM", "20,MEDIUM", "30,LOW", "50,LOW"})
    void risk(int available, String expected) {
        var stock = new InventoryDetailResponse("M001", 100, 100 - available, 0, available);
        var result = service.assess(stock, 120, 0);
        assertEquals(expected, result.riskLevel().name());
        assertEquals(120L - available, result.shortageQty());
        assertNull(service.assess(stock, 120, null).shortageQty());
        assertEquals(0L, service.assess(stock, 120, 120).shortageQty());
    }

    @Test
    void emptyStock() {
        var stock = new InventoryDetailResponse("M001", 0, 0, 0, 0);
        var result = service.assess(stock, 40, 0);
        assertNull(result.availableRate());
        assertNull(result.riskLevel());
        assertEquals(40L, result.shortageQty());
    }
}
