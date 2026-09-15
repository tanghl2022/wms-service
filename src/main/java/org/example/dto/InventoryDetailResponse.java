package org.example.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 库存查询响应。
 *
 * 该DTO返回WMS确定性的库存业务数据，
 * Agent只能读取这些数据，不能自己计算或修改库存。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InventoryDetailResponse {

    /**
     * 物料编码
     */
    private String materialCode;

    /**
     * 总库存
     */
    private Integer totalQty;

    /**
     * 已预占数量
     */
    private Integer reservedQty;

    /**
     * 冻结数量
     */
    private Integer frozenQty;

    /**
     * 可用数量
     */
    private Integer availableQty;

}
