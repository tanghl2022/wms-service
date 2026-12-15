package org.example.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import org.example.dto.*;
import org.example.entity.Inventory;
import org.example.exception.WmsBusinessException;
import org.example.mapper.InventoryMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class InventoryService {

    @Resource
    private InventoryMapper inventoryMapper;
    /**
     * 查询库存
     */
    public StockQueryResponse queryStock(String materialCode) {

        return new StockQueryResponse(materialCode, queryInventory(materialCode).getAvailableQty());
    }

    public LocationQueryResponse queryLocation(String materialCode) {
        queryInventory(materialCode);
        return new LocationQueryResponse(materialCode, inventoryMapper.locations(AccessService.current().tenant(), AccessService.current().warehouse(), materialCode));
    }

    public InventoryDetailResponse queryInventoryDetail(String materialCode) {
        return queryInventory(materialCode);
    }
    public InventoryDetailResponse queryInventory(
            String materialCode) {

        Inventory inventory =
                inventoryMapper.selectOne(
                        Wrappers.<Inventory>lambdaQuery()
                                .eq(Inventory::getTenant, AccessService.current().tenant())
                                .eq(Inventory::getWarehouse, AccessService.current().warehouse())
                                .eq(
                                        Inventory::getMaterialCode,
                                        materialCode
                                )
                );

        if (inventory == null) {
            throw new WmsBusinessException(
                    "物料库存不存在，materialCode="
                            + materialCode
            );
        }

        if (inventory.getTotalQty() < 0 || inventory.getFrozenQty() < 0 || inventory.getReservedQty() < 0
                || (long) inventory.getFrozenQty() + inventory.getReservedQty() > inventory.getTotalQty()) {
            throw new WmsBusinessException("库存数量异常，请核查");
        }
        return InventoryDetailResponse.builder()
                .materialCode(
                        inventory.getMaterialCode()
                )
                .totalQty(
                        inventory.getTotalQty()
                )
                .reservedQty(
                        inventory.getReservedQty()
                )
                .frozenQty(
                        inventory.getFrozenQty()
                )
                .availableQty(
                        inventory.calculateAvailableQty()
                )
                .build();
    }

    public OutboundOrderResponse queryOutboundOrder(
            String materialCode) {

        return new OutboundOrderResponse(
                "OUT001",
                materialCode,
                "READY"
        );
    }

    public PickTaskResponse queryPickTask(
            String orderCode) {

        return new PickTaskResponse(
                "TASK001",
                orderCode,
                "DEVICE_ERROR",
                "STACKER-01"
        );
    }

    public DeviceStatusResponse queryDeviceStatus(
            String deviceCode) {

        return new DeviceStatusResponse(
                deviceCode,
                "ERROR",
                "E03",
                "PLC communication timeout"
        );
    }
}
