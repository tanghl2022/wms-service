package org.example.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.example.entity.Inventory;

/**
 * 库存 Mapper。
 */
@Mapper
public interface InventoryMapper
        extends BaseMapper<Inventory> {
    /**
     * 根据物料编码查询库存，并对当前库存行加排他锁。
     *
     * SELECT ... FOR UPDATE 必须在事务中使用。
     *
     * 作用：
     * 防止两个冻结请求同时读取到相同的可用库存，
     * 然后同时进行库存冻结。
     */
    @Select("""
            SELECT
                id,
                material_code,
                total_qty,
                reserved_qty,
                frozen_qty,
                version,
                create_time,
                update_time
            FROM wms_inventory
            WHERE tenant=#{tenant} AND warehouse=#{warehouse} AND material_code = #{materialCode}
            FOR UPDATE
            """)
    Inventory selectByMaterialCodeForUpdate(
            @Param("tenant") String tenant, @Param("warehouse") String warehouse, @Param("materialCode") String materialCode
    );

    @Select("SELECT location_code AS locationCode, quantity FROM wms_inventory_location WHERE tenant=#{tenant} AND warehouse=#{warehouse} AND material_code=#{code} ORDER BY location_code")
    java.util.List<org.example.dto.LocationItem> locations(@Param("tenant") String tenant, @Param("warehouse") String warehouse, @Param("code") String code);
}
