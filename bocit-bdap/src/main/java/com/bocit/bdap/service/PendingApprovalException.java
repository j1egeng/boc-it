package com.bocit.bdap.service;

import com.bocit.common.exception.BusinessException;

/** The durable command is accepted. It must not be resubmitted under a fresh ID. */
public class PendingApprovalException extends BusinessException {
    public final String state;
    public final String requestId;

    PendingApprovalException(String state, String id, String message) {
        super(message + id);
        this.state = state;
        this.requestId = id;
    }
}
