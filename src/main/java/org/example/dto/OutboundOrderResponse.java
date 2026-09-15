package org.example.dto;

public class OutboundOrderResponse {

    private String orderCode;

    private String materialCode;

    private String status;

    public OutboundOrderResponse() {
    }

    public OutboundOrderResponse(
            String orderCode,
            String materialCode,
            String status) {

        this.orderCode = orderCode;
        this.materialCode = materialCode;
        this.status = status;
    }

    public String getOrderCode() {
        return orderCode;
    }

    public void setOrderCode(String orderCode) {
        this.orderCode = orderCode;
    }

    public String getMaterialCode() {
        return materialCode;
    }

    public void setMaterialCode(String materialCode) {
        this.materialCode = materialCode;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }
}