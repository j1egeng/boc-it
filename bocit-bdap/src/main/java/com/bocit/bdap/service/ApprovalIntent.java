package com.bocit.bdap.service;

import com.bocit.bdap.Enums.AppActionType;
import com.bocit.bdap.domain.BdapApp;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.bocit.system.domain.SysUser;

import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

/** Serializable, validated input. Never persist the Shiro session or the full user record. */
public class ApprovalIntent {
    public ApprovalCommand command;
    public AppActionType action;
    public Long actorId, deptId;
    public String actorName, refNo, sourceNode, sourceRole;
    public Date acceptedAt;
    public WorkflowInfoDto request;
    public String resubmitRoute;
    public Integer baselineSnapshotNo;
    public List<String> resubmitReasons;

    static ApprovalIntent capture(ApprovalCommand cmd, AppActionType action, BdapApp app,
                                  SysUser user, String fingerprint, String check) {
        ApprovalIntent intent = new ApprovalIntent();
        intent.command = cmd;
        intent.action = action;
        intent.actorId = user.getUserId();
        intent.deptId = user.getDeptId();
        intent.actorName = user.getUserName();
        intent.refNo = app.getRefNo();
        intent.acceptedAt = new Date();
        intent.sourceNode = app.getTask();
        intent.sourceRole = app.getAssignee();
        WorkflowInfoDto req = new WorkflowInfoDto();
        req.setRequestId(cmd.snapshot.requestId);
        req.setFingerprint(fingerprint);
        req.setDeploymentId(app.getWorkflowId());
        req.setExecutionId(app.getExecutionId());
        req.setTaskId(app.getTaskId());
        req.setCheck(check);
        req.setActor(user.getLoginName());
        req.setDepartment(user.getDept().getDeptName());
        req.setRoles(user.getRoles().stream().filter(r -> "0".equals(r.getStatus()))
                .map(r -> r.getRoleKey()).collect(Collectors.toList()));
        intent.request = req;
        return intent;
    }
}
