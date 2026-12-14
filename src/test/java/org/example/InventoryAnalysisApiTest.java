package org.example;

import org.example.controller.InventoryAnalysisController;
import org.example.dto.InventoryDetailResponse;
import org.example.service.InventoryAnalysisService;
import org.example.service.InventoryService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class InventoryAnalysisApiTest {
    @Test
    void assessmentContract() throws Exception {
        var inventory = mock(InventoryService.class);
        when(inventory.queryInventory("M001")).thenReturn(
                new InventoryDetailResponse("M001", 100, 80, 0, 20));
        var mvc = MockMvcBuilders.standaloneSetup(
                new InventoryAnalysisController(inventory, new InventoryAnalysisService())).build();
        String url = "/api/inventory/M001/analysis";
        mvc.perform(get(url).param("demand", "60").param("timelyArrival", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableRate").value(0.2))
                .andExpect(jsonPath("$.riskLevel").value("MEDIUM"))
                .andExpect(jsonPath("$.shortageQty").value(40));
        mvc.perform(get(url).param("demand", "60"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.shortageQty").doesNotExist());
        mvc.perform(get(url).param("demand", "-1")).andExpect(status().isBadRequest());
    }
}
