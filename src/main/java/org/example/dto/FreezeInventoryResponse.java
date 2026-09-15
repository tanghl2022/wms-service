package org.example.dto;

import lombok.Builder;
import lombok.Data;

/**
 * 库存冻结响应。
 */
@Data
@Builder
public class FreezeInventoryResponse {

    /**
     * 业务是否成功。
     */
    private boolean success;

    /**
     * 本次请求是否真正执行了库存冻结。
     *
     * true：
     * 本次真正更新了库存。
     *
     * false：
     * 相同幂等键之前已经成功，
     * 本次只是返回历史成功结果。
     */
    private boolean executed;

    /**
     * 幂等键。
     */
    private String idempotencyKey;

    /**
     * 物料编码。
     */
    private String materialCode;

    /**
     * 本次申请冻结数量。
     */
    private Integer freezeQuantity;

    /**
     * 当前总库存。
     */
    private Integer totalQty;

    /**
     * 当前预占库存。
     */
    private Integer reservedQty;

    /**
     * 当前冻结库存。
     */
    private Integer frozenQty;

    /**
     * 当前可用库存。
     */
    private Integer availableQty;

    /**
     * 结果信息。
     */
    private String message;
}