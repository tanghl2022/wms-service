package org.example.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 库存冻结请求。
 *
 * 注意：
 * Agent 只能调用此受控业务接口，
 * 不能直接修改库存数据库。
 */
@Data
public class FreezeInventoryRequest {

    /**
     * 业务幂等键。
     *
     * 示例：
     * FREEZE_INVENTORY:freeze-v53-001
     */
    @NotBlank(message = "idempotencyKey不能为空")
    @Size(max = 200, message = "idempotencyKey长度不能超过200")
    private String idempotencyKey;

    /**
     * 物料编码。
     */
    @NotBlank(message = "materialCode不能为空")
    @Size(max = 64, message = "materialCode长度不能超过64")
    private String materialCode;

    /**
     * 申请冻结数量。
     */
    @NotNull(message = "quantity不能为空")
    @Min(value = 1, message = "quantity必须大于0")
    private Integer quantity;
}