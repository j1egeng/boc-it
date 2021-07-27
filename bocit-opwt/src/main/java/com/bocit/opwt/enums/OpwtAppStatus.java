package com.bocit.opwt.enums;

public enum  OpwtAppStatus {
    ACTIVE("A", "Active"),

    NON_ACTIVE("N", "Non_Active");

    private final String code;

    private final String detail;


    OpwtAppStatus(String code, String detail) {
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
