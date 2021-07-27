package com.bocit.bdap.Enums;

public enum WorkflowStatus {
    VALID_INDEX("valid", "valid"),

    INVALID_INDEX("invalid", "invalid");

    private final String code;

    private final String detail;


    WorkflowStatus(String code, String detail) {
        this.code = code;
        this.detail = detail;
    }

    public String getCode() {
        return code;
    }

    public String getDetail() {
        return detail;
    }
}
