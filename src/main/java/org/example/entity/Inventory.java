package org.example.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * WMS库存实体。
 *
 * 对应表：
 * wms_inventory
 */
@Data
@TableName("wms_inventory")
public class Inventory {
    private String tenant;
    private String warehouse;

    /**
     * 主键。
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 物料编码。
     */
    private String materialCode;

    /**
     * 总库存。
     */
    private Integer totalQty;

    /**
     * 已预占库存。
     */
    private Integer reservedQty;

    /**
     * 已冻结库存。
     */
    private Integer frozenQty;

    /**
     * 乐观锁版本号。
     */
    private Integer version;

    /**
     * 创建时间。
     */
    private LocalDateTime createTime;

    /**
     * 更新时间。
     */
    private LocalDateTime updateTime;

    /**
     * 计算当前可用库存。
     *
     * available =
     * total - reserved - frozen
     */
    public int calculateAvailableQty() {

        return totalQty
                - reservedQty
                - frozenQty;
    }
}