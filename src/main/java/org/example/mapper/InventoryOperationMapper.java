package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.example.entity.InventoryOperation;

/**
 * 库存操作记录 Mapper。
 */
@Mapper
public interface InventoryOperationMapper
        extends BaseMapper<InventoryOperation> {
    /**
     * 根据业务幂等键查询操作记录。
     */
    @Select("""
            SELECT
                id,
                idempotency_key,
                operation_type,
                material_code,
                quantity,
                status,
                result_message,
                create_time,
                update_time
            FROM wms_inventory_operation
            WHERE tenant=#{tenant} AND warehouse=#{warehouse} AND idempotency_key = #{idempotencyKey}
            LIMIT 1
            """)
    InventoryOperation selectByIdempotencyKey(
            @Param("tenant") String tenant, @Param("warehouse") String warehouse, @Param("idempotencyKey") String idempotencyKey
    );
}