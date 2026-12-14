package org.example.controller;

import jakarta.validation.constraints.PositiveOrZero;
import org.example.service.InventoryAnalysisService;
import org.example.service.InventoryService;
import org.springframework.web.bind.annotation.*;

@RestController
public class InventoryAnalysisController {
    private final InventoryService inventory;
    private final InventoryAnalysisService analysis;

    public InventoryAnalysisController(InventoryService inventory, InventoryAnalysisService analysis) {
        this.inventory = inventory;
        this.analysis = analysis;
    }

    @GetMapping("/api/inventory/{materialCode}/analysis")
    public InventoryAnalysisService.Assessment assess(
            @PathVariable("materialCode") String materialCode,
            @RequestParam(value = "demand", required = false) @PositiveOrZero Integer demand,
            @RequestParam(value = "timelyArrival", required = false) @PositiveOrZero Integer timelyArrival) {
        return analysis.assess(inventory.queryInventory(materialCode), demand, timelyArrival);
    }
}
