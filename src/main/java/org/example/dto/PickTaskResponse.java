package org.example.dto;

public class PickTaskResponse {

    private String taskCode;

    private String orderCode;

    private String status;

    private String deviceCode;

    public PickTaskResponse() {
    }

    public PickTaskResponse(
            String taskCode,
            String orderCode,
            String status,
            String deviceCode) {

        this.taskCode = taskCode;
        this.orderCode = orderCode;
        this.status = status;
        this.deviceCode = deviceCode;
    }

    public String getTaskCode() {
        return taskCode;
    }

    public void setTaskCode(String taskCode) {
        this.taskCode = taskCode;
    }

    public String getOrderCode() {
        return orderCode;
    }

    public void setOrderCode(String orderCode) {
        this.orderCode = orderCode;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getDeviceCode() {
        return deviceCode;
    }

    public void setDeviceCode(String deviceCode) {
        this.deviceCode = deviceCode;
    }
}
