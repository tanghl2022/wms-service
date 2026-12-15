package org.example.service;

import lombok.RequiredArgsConstructor;
import org.example.dto.FreezeInventoryRequest;
import org.example.dto.FreezeInventoryResponse;
import org.example.entity.Inventory;
import org.example.entity.InventoryOperation;
import org.example.exception.WmsBusinessException;
import org.example.mapper.InventoryMapper;
import org.example.mapper.InventoryOperationMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 库存冻结业务服务。
 *
 * 这里才是库存冻结真正的业务边界。
 *
 * LangGraph只负责：
 * 1. 理解用户意图
 * 2. 发起审批
 * 3. 人工确认
 * 4. 调用本服务
 *
 * 本服务负责：
 * 1. 幂等
 * 2. 最新库存校验
 * 3. 并发控制
 * 4. 事务
 * 5. 真正修改库存
 */
@Service
@RequiredArgsConstructor
public class InventoryFreezeService {

    /**
     * 库存冻结业务类型。
     */
    private static final String OPERATION_TYPE =
            "FREEZE_INVENTORY";

    /**
     * 成功状态。
     */
    private static final String STATUS_SUCCESS =
            "SUCCESS";

    private final InventoryMapper inventoryMapper;

    private final InventoryOperationMapper operationMapper;

    /**
     * 执行库存冻结。
     *
     * 整个操作在一个数据库事务中完成。
     */
    @Transactional(rollbackFor = Exception.class)
    public FreezeInventoryResponse freeze(
            FreezeInventoryRequest request
    ) {

        /*
         * ========================================
         * 1. 首先查询幂等记录
         * ========================================
         */

        InventoryOperation existingOperation =
                operationMapper.selectByIdempotencyKey(AccessService.current().tenant(), AccessService.current().warehouse(),
                        request.getIdempotencyKey()
                );

        if (existingOperation != null) {

            /*
             * 已经成功执行过。
             *
             * 这里绝不能再次修改库存。
             */
            if (STATUS_SUCCESS.equals(
                    existingOperation.getStatus()
            )) {

                Inventory inventory =
                        findInventory(
                                request.getMaterialCode()
                        );

                return buildIdempotentResponse(
                        request,
                        inventory
                );
            }

            throw new WmsBusinessException(
                    "该幂等键已存在，但业务状态不是SUCCESS：" +
                            existingOperation.getStatus()
            );
        }

        /*
         * ========================================
         * 2. 查询最新库存，并加数据库行锁
         * ========================================
         */

        Inventory inventory =
                inventoryMapper
                        .selectByMaterialCodeForUpdate(AccessService.current().tenant(), AccessService.current().warehouse(),
                                request.getMaterialCode()
                        );

        if (inventory == null) {
            throw new WmsBusinessException(
                    "物料库存不存在：" +
                            request.getMaterialCode()
            );
        }

        /*
         * ========================================
         * 3. 重新计算实时可用库存
         * ========================================
         */

        int availableQty =
                inventory.calculateAvailableQty();

        if (availableQty < request.getQuantity()) {

            throw new WmsBusinessException(
                    "可用库存不足，materialCode="
                            + request.getMaterialCode()
                            + "，availableQty="
                            + availableQty
                            + "，freezeQuantity="
                            + request.getQuantity()
            );
        }

        /*
         * ========================================
         * 4. 真正冻结库存
         *
         * frozenQty = frozenQty + quantity
         * ========================================
         */

        int newFrozenQty =
                inventory.getFrozenQty()
                        + request.getQuantity();

        inventory.setFrozenQty(
                newFrozenQty
        );
        // 事务的重点一
        int updateCount =
                inventoryMapper.update(inventory, new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Inventory>()
                        .eq(Inventory::getTenant, AccessService.current().tenant())
                        .eq(Inventory::getWarehouse, AccessService.current().warehouse())
                        .eq(Inventory::getId, inventory.getId())
                );

        if (updateCount != 1) {
            throw new WmsBusinessException(
                    "库存冻结更新失败"
            );
        }

        /*
         * ========================================
         * 5. 保存业务幂等记录
         *
         * 注意：
         * idempotency_key 在MySQL中有唯一索引。
         * ========================================
         */

        InventoryOperation operation =
                new InventoryOperation();

        operation.setTenant(AccessService.current().tenant());
        operation.setWarehouse(AccessService.current().warehouse());
        operation.setIdempotencyKey(
                request.getIdempotencyKey()
        );

        operation.setOperationType(
                OPERATION_TYPE
        );

        operation.setMaterialCode(
                request.getMaterialCode()
        );

        operation.setQuantity(
                request.getQuantity()
        );

        operation.setStatus(
                STATUS_SUCCESS
        );

        operation.setResultMessage(
                "库存冻结成功"
        );

        try {

            // 事务的重点二
            operationMapper.insert(
                    operation
            );

        } catch (DuplicateKeyException exception) {

            /*
             * 理论上并发情况下唯一索引仍可能发现重复Key。
             *
             * 当前事务直接回滚，
             * 不能继续把本次库存修改提交。
             */
            throw new WmsBusinessException(
                    "检测到重复的库存冻结业务请求，idempotencyKey="
                            + request.getIdempotencyKey()
            );
        }

        /*
         * ========================================
         * 6. 计算冻结后的可用库存
         * ========================================
         */

        int newAvailableQty =
                inventory.calculateAvailableQty();

        /*
         * ========================================
         * 7. 返回真正执行成功结果
         * ========================================
         */

        return FreezeInventoryResponse
                .builder()
                .success(true)
                .executed(true)
                .idempotencyKey(
                        request.getIdempotencyKey()
                )
                .materialCode(
                        inventory.getMaterialCode()
                )
                .freezeQuantity(
                        request.getQuantity()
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
                        newAvailableQty
                )
                .message(
                        "库存冻结成功"
                )
                .build();
    }

    /**
     * 普通查询库存。
     *
     * 幂等命中时只需要读取最终库存结果，
     * 不需要再次加写锁。
     */
    private Inventory findInventory(
            String materialCode
    ) {

        return inventoryMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Inventory>()
                        .eq(Inventory::getTenant, AccessService.current().tenant())
                        .eq(Inventory::getWarehouse, AccessService.current().warehouse())
                        .eq(
                                Inventory::getMaterialCode,
                                materialCode
                        )
        );
    }

    /**
     * 构建幂等命中响应。
     */
    private FreezeInventoryResponse buildIdempotentResponse(
            FreezeInventoryRequest request,
            Inventory inventory
    ) {

        if (inventory == null) {
            throw new WmsBusinessException(
                    "幂等记录存在，但库存数据不存在"
            );
        }

        return FreezeInventoryResponse
                .builder()
                .success(true)

                /*
                 * 非常关键：
                 * 本次没有真正执行。
                 */
                .executed(false)

                .idempotencyKey(
                        request.getIdempotencyKey()
                )
                .materialCode(
                        inventory.getMaterialCode()
                )
                .freezeQuantity(
                        request.getQuantity()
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
                .message(
                        "该库存冻结操作已经执行成功，"
                                + "本次为重复请求，未再次冻结"
                )
                .build();
    }
}