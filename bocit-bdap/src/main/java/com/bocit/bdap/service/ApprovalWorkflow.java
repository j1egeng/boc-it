package com.bocit.bdap.service;

import com.bocit.bdap.Enums.AppActionType;
import com.bocit.bdap.Enums.AppStatus;
import com.bocit.bdap.domain.BdapApp;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import lombok.RequiredArgsConstructor;
import org.mybatis.spring.SqlSessionHolder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.URISyntaxException;
import java.util.Date;

import static com.bocit.bdap.service.ApprovalAccess.require;

/** Translate business actions to engine inputs and project the actual engine reply. */
@Service
@RequiredArgsConstructor
class ApprovalWorkflow {
    private static final Logger LOG = LoggerFactory.getLogger(ApprovalWorkflow.class);
    private final IBdapWorkflowService engine;
    private static final String STALE = "任务已变更，请刷新后重试";

    private final RecoveryStore recovery;

    static String decision(BdapApp app, AppActionType action) {
        if (action == null) return "1"; // Applicant close
        switch (action) {
            case SUBMIT_INDEX:
            case FINISH_INDEX:
                return "2";
            case RESUBMIT_INDEX:
                return String.valueOf(ApprovalState.of(app).resubmitCode());
            case APPROVE_INDEX:
            case REJECT_INDEX:
            case RETURN_INDEX:
                return action.getCode();
            default:
                throw new IllegalArgumentException("该动作不能推进当前任务");
        }
    }

    /** Always reconcile first, including after a crash between START and COMPLETE. */
    WorkflowInfoDto deliver(ApprovalIntent intent, int attempt) throws URISyntaxException {
        WorkflowInfoDto request = intent.request;
        WorkflowInfoDto prior = engine.operationHistory(request);
        String state = prior.getOperationState();
        String id = request.getRequestId();
        if ("APPLIED".equals(state)) {
            recovery.event(id, attempt, "HISTORY_APPLIED");
            return verifyReceipt(request, prior);
        }
        if (intent.action == AppActionType.SUBMIT_INDEX) {
            require("STARTED".equals(state) || "NOT_STARTED".equals(state), STALE);
            recovery.event(id, attempt, "HISTORY_" + state);
            WorkflowInfoDto first = "STARTED".equals(state) ? prior : engine.startWorkflow(request);
            if (first.getProcessInstanceId() == null || first.getTaskId() == null || !"usertask1".equals(first.getTask())) {
                // Another concurrent attempt may have completed usertask1 between operationHistory and startWorkflow.
                WorkflowInfoDto recheck = engine.operationHistory(request);
                if ("APPLIED".equals(recheck.getOperationState())) {
                    recovery.event(id, attempt, "HISTORY_APPLIED");
                    return verifyReceipt(request, recheck);
                }
                require(false, STALE);
            }
            request.setExecutionId(first.getProcessInstanceId());
            request.setTaskId(first.getTaskId());
        } else {
            require("NOT_APPLIED".equals(state) && request.getExecutionId().equals(prior.getExecutionId())
                    && request.getTaskId().equals(prior.getTaskId()) && intent.sourceNode.equals(prior.getTask())
                    && intent.sourceRole.equals(prior.getAssignee())
                    && request.getDepartment().equals(prior.getAssignGroup()), STALE);
            recovery.event(id, attempt, "HISTORY_NOT_APPLIED");
        }
        WorkflowInfoDto receipt = verifyReceipt(request, engine.completeTask(request));
        receipt.setOperationState("SENT");
        return receipt;
    }

    private WorkflowInfoDto verifyReceipt(WorkflowInfoDto request, WorkflowInfoDto receipt) {
        require("APPLIED".equals(receipt.getOperationState()) && receipt.getSourceTaskId() != null
                && receipt.getExecutionId() != null
                && (request.getExecutionId() == null || request.getExecutionId().equals(receipt.getExecutionId()))
                && (request.getTaskId() == null || request.getTaskId().equals(receipt.getSourceTaskId())), STALE);
        return receipt;
    }

    void verify(OwnershipSnapshot expected) throws URISyntaxException {
        boolean txActive = TransactionSynchronizationManager.isActualTransactionActive();
        long boundConnections = TransactionSynchronizationManager.getResourceMap().values().stream()
                .filter(v -> v instanceof ConnectionHolder).count();
        long boundSqlSessions = TransactionSynchronizationManager.getResourceMap().values().stream()
                .filter(v -> v instanceof SqlSessionHolder).count();
        if (txActive || boundConnections > 0 || boundSqlSessions > 0) {
            throw new IllegalStateException("Remote workflow verification must not hold an active DB transaction or connection");
        }
        LOG.info("Ownership verify app={} action={} executionId={} taskId={} txActive={} boundConnections={} boundSqlSessions={}",
                expected.appId, expected.type, expected.executionId, expected.taskId,
                txActive, boundConnections, boundSqlSessions);
        WorkflowInfoDto query = new WorkflowInfoDto();
        query.setExecutionId(expected.executionId);
        WorkflowInfoDto live = engine.searchInstanceStatus(query);
        // Fail closed unless both local contract instance identifiers and live task metadata match the precheck snapshot.
        require(live != null && !live.isCompleted()
                && expected.executionId.equals(live.getExecutionId())
                && expected.executionId.equals(live.getProcessInstanceId())
                && expected.taskId.equals(live.getTaskId())
                && expected.task.equals(live.getTask())
                && expected.assignee.equals(live.getAssignee())
                && expected.assignGroup.equals(live.getAssignGroup()), STALE);
    }

    void project(BdapApp app, AppActionType action, WorkflowInfoDto next) {
        if (action == null) {
            require(next.isCompleted(), "流程未关闭");
            apply(app, next, AppStatus.CLOSE_INDEX);
        } else {
            apply(app, next, displayStatus(action, next));
        }
    }

    static AppStatus displayStatus(AppActionType action, WorkflowInfoDto next) {
        if (next.isCompleted()) return AppStatus.COMPLETE_INDEX;
        require(next.getTaskId() != null && next.getTask() != null && next.getAssignee() != null
                && next.getAssignGroup() != null, STALE);
        if (!"usertask1".equals(next.getTask())) return AppStatus.PROCESSING_INDEX;
        return action == AppActionType.RETURN_INDEX ? AppStatus.RETURN_INDEX : AppStatus.RESET_INDEX;
    }

    private void apply(BdapApp app, WorkflowInfoDto next, AppStatus status) {
        if (next.isCompleted()) {
            app.setFinishedDep(app.getAssignGroup());
            app.setFinishedTime(new Date());
        }
        app.setStatus(status.getCode());
        app.setTaskId(next.isCompleted() ? null : next.getTaskId());
        app.setTask(next.isCompleted() ? null : next.getTask());
        app.setAssignee(next.isCompleted() ? null : next.getAssignee());
        app.setAssignGroup(next.isCompleted() ? null : next.getAssignGroup());
        app.setOwnerId(null);
        app.setOwner(null);
        app.setContactedWith(null);
    }
}
