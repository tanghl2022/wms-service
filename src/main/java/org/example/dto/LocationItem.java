package org.example.dto;

import lombok.Data;

@Data
public class LocationItem {

    /**
     * 库位编码s
     */
    private String locationCode;

    /**
     * 当前库位上的物料数量
     */
    private Integer quantity;
}