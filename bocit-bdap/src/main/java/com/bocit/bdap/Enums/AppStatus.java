package com.bocit.bdap.Enums;

public enum AppStatus {
    PROCESSING_INDEX("p", "processing"),

    COMPLETE_INDEX("c", "complete"),

    RESET_INDEX("r", "reset"),

    CLOSE_INDEX("x", "close"),

    RESUBMIT_INDEX("rs", "resubmit");

    private final String code;

    private final String detail;


    AppStatus(String code, String detail) {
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
