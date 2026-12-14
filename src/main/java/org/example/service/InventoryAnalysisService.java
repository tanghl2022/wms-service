package org.example.service;

import org.example.dto.InventoryDetailResponse;
import org.springframework.stereotype.Service;

@Service
public class InventoryAnalysisService {
    public enum InventoryRiskLevel { HIGH, MEDIUM, LOW }

    public record Assessment(String materialCode, int totalQty, int availableQty,
                             Double availableRate, InventoryRiskLevel riskLevel,
                             Integer demand, Integer timelyArrival, Long shortageQty) {}

    public Assessment assess(InventoryDetailResponse stock, Integer demand, Integer timelyArrival) {
        int total = stock.getTotalQty();
        int available = stock.getAvailableQty();
        if (total < 0 || available < 0 || available > total) {
            throw new IllegalStateException("Invalid inventory snapshot");
        }
        Double rate = total == 0 ? null : (double) available / total;
        // Unknown arrivals cannot support a definitive shortage calculation.
        Long shortage = demand == null || timelyArrival == null ? null
                : Math.max(0L, (long) demand - available - timelyArrival);
        return new Assessment(stock.getMaterialCode(), total, available, rate,
                calculateRiskLevel(rate), demand, timelyArrival, shortage);
    }

    private InventoryRiskLevel calculateRiskLevel(Double rate) {
        if (rate == null) return null;
        if (rate < 0.10) return InventoryRiskLevel.HIGH;
        if (rate < 0.30) return InventoryRiskLevel.MEDIUM;
        return InventoryRiskLevel.LOW;
    }
}
