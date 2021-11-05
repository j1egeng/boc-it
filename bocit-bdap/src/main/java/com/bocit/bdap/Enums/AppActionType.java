package com.bocit.bdap.Enums;

public enum AppActionType {
    /**
     * submit
     */
    SUBMIT_INDEX("0", "submit"),
    /**
     * reject
     */
    REJECT_INDEX("1", "reject"),
    /**
     * approve
     */
    APPROVE_INDEX("2", "approve"),
    /**
     * resubmit
     */
    RESUBMIT_INDEX("3", "resubmit"),
    /**
     * reassign
     */
    REASSIGN_INDEX("4", "reassign"),
    /**
     * finish
     */
    FINISH_INDEX("5", "finish"),
    /**
     * return: non-checker can return application for add comment
     */
    RETURN_INDEX("6", "return");



    private final String code;

    private final String detail;


    AppActionType(String code, String detail) {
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
