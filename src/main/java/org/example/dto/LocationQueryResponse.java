package org.example.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

/**
 * 物料库位查询返回结果
 */
@Data
@AllArgsConstructor
public class LocationQueryResponse {

    /**
     * 物料编码
     */
    private String materialCode;

    /**
     * 该物料所在的库位列表
     */
    private List<LocationItem> locations;

  }
