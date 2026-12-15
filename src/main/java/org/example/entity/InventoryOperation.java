package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 库存业务操作记录。
 *
 * 当前主要用于：
 * 库存冻结业务幂等控制。
 */
@Data
@TableName("wms_inventory_operation")
public class InventoryOperation {
    private String tenant;
    private String warehouse;

    /**
     * 主键。
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 业务幂等键。
     *
     * 示例：
     * FREEZE_INVENTORY:freeze-v53-001
     */
    private String idempotencyKey;

    /**
     * 操作类型。
     *
     * 当前：
     * FREEZE_INVENTORY
     */
    private String operationType;

    /**
     * 物料编码。
     */
    private String materialCode;

    /**
     * 操作数量。
     */
    private Integer quantity;

    /**
     * 操作状态。
     */
    private String status;

    /**
     * 执行结果说明。
     */
    private String resultMessage;

    /**
     * 创建时间。
     */
    private LocalDateTime createTime;

    /**
     * 更新时间。
     */
    private LocalDateTime updateTime;
}