package org.example.dto;

/**
 * 库存查询返回结果
 */
public class StockQueryResponse {

    /**
     * 物料编码
     */
    private String materialCode;

    /**
     * 可用库存
     */
    private Integer availableQty;

    public StockQueryResponse() {
    }

    public StockQueryResponse(
            String materialCode,
            Integer availableQty) {

        this.materialCode = materialCode;
        this.availableQty = availableQty;
    }

    public String getMaterialCode() {
        return materialCode;
    }

    public void setMaterialCode(String materialCode) {
        this.materialCode = materialCode;
    }

    public Integer getAvailableQty() {
        return availableQty;
    }

    public void setAvailableQty(Integer availableQty) {
        this.availableQty = availableQty;
    }
}
