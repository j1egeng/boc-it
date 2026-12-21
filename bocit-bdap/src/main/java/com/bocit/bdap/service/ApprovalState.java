package com.bocit.bdap.service;

import com.bocit.bdap.Enums.AppActionType;
import com.bocit.bdap.Enums.AppStatus;
import com.bocit.bdap.domain.BdapApp;
import com.bocit.common.exception.BusinessException;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

import static com.bocit.bdap.Enums.AppActionType.*;
import static com.bocit.bdap.Enums.AppStatus.*;

/** Local admissibility only. This table does not choose the next BPMN node. */
public enum ApprovalState {
    NEW(SUBMIT_INDEX),
    REVIEW(REJECT_INDEX, APPROVE_INDEX, REASSIGN_INDEX),
    EXECUTION(FINISH_INDEX, AppActionType.RETURN_INDEX, REASSIGN_INDEX),
    REJECTED(RESUBMIT_INDEX),
    RETURNED(RESUBMIT_INDEX),
    COMPLETE, CLOSED, INVALID;

    private final Set<AppActionType> allowed;

    ApprovalState(AppActionType... actions) {
        allowed = EnumSet.noneOf(AppActionType.class);
        Collections.addAll(allowed, actions);
    }

    public static ApprovalState of(BdapApp app) {
        String status = app.getStatus();
        String task = app.getTask();
        if (task == null) {
            if (COMPLETE_INDEX.getCode().equals(status)) return COMPLETE;
            if (CLOSE_INDEX.getCode().equals(status)) return CLOSED;
        }
        if ("usertask1".equals(task)) {
            if (RESET_INDEX.getCode().equals(status)) return REJECTED;
            if (AppStatus.RETURN_INDEX.getCode().equals(status)) return RETURNED;
        }
        if (PROCESSING_INDEX.getCode().equals(status)) {
            if ("usertask2".equals(task) || "usertask3".equals(task)) return REVIEW;
            if ("opwttask".equals(task)) return EXECUTION;
        }
        return INVALID;
    }

    public boolean allows(AppActionType action) {
        return allowed.contains(action);
    }

    public boolean isWork() {
        return this == REVIEW || this == EXECUTION;
    }

    void check(AppActionType action) {
        if (!allows(action)) throw new BusinessException("当前任务不允许该动作");
    }

    // The review endpoint may not be used to transfer or resubmit.
    AppActionType reviewAction(Integer code) {
        for (AppActionType action : allowed) {
            if (isWork() && action != REASSIGN_INDEX && action.getCode().equals(String.valueOf(code)))
                return action;
        }
        throw new BusinessException("当前任务不允许该动作");
    }

    public int resubmitCode() {
        check(RESUBMIT_INDEX);
        return this == RETURNED ? 3 : 2;
    }

    public AppActionType reasonAction() {
        check(RESUBMIT_INDEX);
        return this == RETURNED ? AppActionType.RETURN_INDEX : REJECT_INDEX;
    }
}
