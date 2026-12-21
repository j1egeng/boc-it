package com.bocit.bdap.service;

import com.bocit.bdap.Enums.AppActionType;
import com.bocit.bdap.Enums.AppStatus;
import com.bocit.bdap.domain.BdapApp;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.net.URISyntaxException;
import java.util.Date;

import static com.bocit.bdap.service.ApprovalAccess.require;

/** Translate business actions to engine inputs and project the actual engine reply. */
@Service
@RequiredArgsConstructor
class ApprovalWorkflow {
    private final IBdapWorkflowService engine;
    private static final String STALE = "任务已变更，请刷新后重试";

    void start(BdapApp app, String applicant) throws URISyntaxException {
        WorkflowInfoDto request = new WorkflowInfoDto();
        request.setAssignee(applicant);
        request.setDeploymentId(app.getWorkflowId());
        WorkflowInfoDto first = engine.startWorkflow(request);
        require(first.getProcessInstanceId() != null && first.getTaskId() != null
                && "usertask1".equals(first.getTask()), STALE);
        app.setExecutionId(first.getProcessInstanceId());
        app.setTaskId(first.getTaskId());
        complete(app, AppActionType.SUBMIT_INDEX, "2");
    }

    void verify(BdapApp app) throws URISyntaxException {
        WorkflowInfoDto query = new WorkflowInfoDto();
        query.setExecutionId(app.getExecutionId());
        WorkflowInfoDto live = engine.searchInstanceStatus(query);
        require(!live.isCompleted() && app.getTaskId().equals(live.getTaskId())
                && app.getTask().equals(live.getTask()) && app.getAssignee().equals(live.getAssignee())
                && app.getAssignGroup().equals(live.getAssignGroup()), STALE);
    }

    void advance(BdapApp app, AppActionType action) throws URISyntaxException {
        switch (action) {
            case RESUBMIT_INDEX:
                complete(app, action, String.valueOf(ApprovalState.of(app).resubmitCode()));
                break;
            case FINISH_INDEX:
                complete(app, action, "2");
                break;
            case APPROVE_INDEX:
            case REJECT_INDEX:
            case RETURN_INDEX:
                complete(app, action, action.getCode());
                break;
            default:
                throw new IllegalArgumentException("该动作不能推进当前任务");
        }
    }

    private void complete(BdapApp app, AppActionType action, String check) throws URISyntaxException {
        WorkflowInfoDto next = send(app, check);
        apply(app, next, displayStatus(action, next));
    }

    void close(BdapApp app) throws URISyntaxException {
        WorkflowInfoDto next = send(app, "1");
        require(next.isCompleted(), "流程未关闭");
        apply(app, next, AppStatus.CLOSE_INDEX);
    }

    private WorkflowInfoDto send(BdapApp app, String check) throws URISyntaxException {
        WorkflowInfoDto request = new WorkflowInfoDto();
        request.setExecutionId(app.getExecutionId());
        request.setTaskId(app.getTaskId());
        request.setCheck(check);
        return engine.completeTask(request);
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
