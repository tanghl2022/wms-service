package org.example.controller;


import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.example.dto.*;
import org.example.service.InventoryFreezeService;
import org.example.service.InventoryService;
import org.springframework.web.bind.annotation.*;

/**
 * WMS Agent 对外查询接口。
 *
 * 当前全部为只读接口。
 */
@RestController
@RequestMapping("/api/wms/inventory")
public class InventoryController {

    private final InventoryService inventoryService;

    @Resource
    private InventoryFreezeService inventoryFreezeService;

    public InventoryController(
            InventoryService inventoryService) {

        this.inventoryService = inventoryService;
    }


    /**
     * 查询物料库存。
     *
     * 示例：
     *
     * GET /api/wms/inventory/stock/MAT001
     */
    @GetMapping("/stock/{materialCode}")
    public StockQueryResponse queryStock(
            @PathVariable String materialCode) {

        return inventoryService.queryStock(materialCode);
    }


    /**
     * 查询物料库位。
     *
     * 示例：
     *
     * GET /api/wms/inventory/location/MAT001
     */
    @GetMapping("/location/{materialCode}")
    public LocationQueryResponse queryLocation(
            @PathVariable String materialCode) {

        return inventoryService.queryLocation(materialCode);
    }

    @GetMapping("/detail/{materialCode}")
    public InventoryDetailResponse queryInventoryDetail(
            @PathVariable String materialCode) {

        return inventoryService.queryInventoryDetail(
                materialCode
        );
    }

    @GetMapping("/outbound/{materialCode}")
    public OutboundOrderResponse queryOutboundOrder(
            @PathVariable String materialCode) {

        return inventoryService.queryOutboundOrder(
                materialCode
        );
    }

    @GetMapping("/pick-task/{orderCode}")
    public PickTaskResponse queryPickTask(
            @PathVariable String orderCode) {

        return inventoryService.queryPickTask(
                orderCode
        );
    }

    @GetMapping("/device/{deviceCode}")
    public DeviceStatusResponse queryDeviceStatus(
            @PathVariable String deviceCode) {

        return inventoryService.queryDeviceStatus(
                deviceCode
        );
    }

    @PostMapping("/freeze")
    public FreezeInventoryResponse freezeInventory(
            @Valid
            @RequestBody FreezeInventoryRequest request
    ) {

        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN, "Proposal required");
    }

    @GetMapping("/{materialCode}")
    public InventoryDetailResponse queryInventory(
            @PathVariable String materialCode) {

        return inventoryService.queryInventory(
                materialCode
        );
    }
}
