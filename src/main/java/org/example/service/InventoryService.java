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

        System.out.println(
                "[queryStock START] thread="
                        + Thread.currentThread().getName()
                        + " materialCode="
                        + materialCode
        );

        try {
            // 模拟数据库/API查询耗时
            Thread.sleep(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        System.out.println(
                "[queryStock END] thread="
                        + Thread.currentThread().getName()
        );

        return new StockQueryResponse(
                materialCode,
                100
        );
    }


    /**
     * 查询库位
     */
    public LocationQueryResponse queryLocation(String materialCode) {

        System.out.println(
                "[queryLocation START] thread="
                        + Thread.currentThread().getName()
                        + " materialCode="
                        + materialCode
        );

        try {
            // 模拟数据库/API查询耗时
            Thread.sleep(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        System.out.println(
                "[queryLocation END] thread="
                        + Thread.currentThread().getName()
        );
        List<LocationItem> list = new ArrayList();

        LocationItem locationItem = new LocationItem();
        locationItem.setLocationCode("A01-02-03");
        locationItem.setQuantity(20);
        list.add(locationItem);

        return new LocationQueryResponse(materialCode,list);
    }

    public InventoryDetailResponse queryInventoryDetail(
            String materialCode) {

        return new InventoryDetailResponse(
                materialCode,
                100,
                0,
                0,
                100
        );
    }

    public InventoryDetailResponse queryInventory(
            String materialCode) {

        Inventory inventory =
                inventoryMapper.selectOne(
                        Wrappers.<Inventory>lambdaQuery()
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