package org.example.dto;

public class DeviceStatusResponse {

    private String deviceCode;

    private String status;

    private String errorCode;

    private String errorMessage;

    public DeviceStatusResponse() {
    }

    public DeviceStatusResponse(
            String deviceCode,
            String status,
            String errorCode,
            String errorMessage) {

        this.deviceCode = deviceCode;
        this.status = status;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
    }

    public String getDeviceCode() {
        return deviceCode;
    }

    public void setDeviceCode(String deviceCode) {
        this.deviceCode = deviceCode;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public void setErrorCode(String errorCode) {
        this.errorCode = errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }
}