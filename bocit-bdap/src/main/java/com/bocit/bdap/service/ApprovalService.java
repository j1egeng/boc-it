package com.bocit.bdap.service;

import com.bocit.bdap.constants.AppConstants;
import com.bocit.bdap.domain.*;
import com.bocit.bdap.Enums.AppActionType;
import com.bocit.bdap.mapper.BdapAppMapper;
import com.bocit.common.exception.BusinessException;
import com.bocit.system.domain.SysUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;

import static com.bocit.bdap.Enums.AppActionType.*;
import static com.bocit.bdap.service.ApprovalAccess.require;
import static com.bocit.bdap.service.ApprovalCommand.Type.*;

@Service
@RequiredArgsConstructor
public class ApprovalService {
    private static final String STALE = "任务已变更，请刷新后重试";
    private final BdapAppMapper apps;
    private final IBdapAppService references;
    private final IBdapCommentService comments;
    private final ApprovalWorkflow workflow;
    private final IBdapBusinessService businesses;
    private final ApprovalAccess access;
    private final ApprovalForms forms;

    /** One transaction per application, including when called from a batch. */
    @Transactional(rollbackFor = Exception.class)
    public Integer execute(ApprovalCommand cmd) throws Exception {
        ApprovalCommand.Snapshot s = cmd.snapshot;
        require(s != null && s.requestId != null &&
                s.requestId.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"), "缺少有效操作号");
        SysUser user = access.actor();
        String digest = cmd.fingerprint(user.getUserId());
        apps.beginOperation(s.requestId, user.getUserId(), digest, cmd.type.name(), s.taskId, s.version);
        require(digest.equals(apps.operationFingerprint(s.requestId)), "操作号已用于其他请求");
        Integer previous = apps.operationResult(s.requestId);
        if (previous != null) return previous;

        BdapApp app = cmd.type == CREATE ? create(cmd, user) : change(cmd, user);
        require(apps.finishOperation(s.requestId, app.getId()) == 1, "操作结果保存失败");
        return app.getId();
    }

    private BdapApp create(ApprovalCommand cmd, SysUser user) throws Exception {
        BdapBusiness biz = businesses.selectBdapBusinessById(cmd.bizId);
        require(biz != null && "ITD".equals(user.getDept().getDeptName()), "业务或申请部门不匹配");
        BdapApp app = new BdapApp();
        require(cmd.snapshot.appId == null && cmd.snapshot.version == null && cmd.snapshot.taskId == null,
                "新申请不能绑定已有任务");
        ApprovalState.NEW.check(SUBMIT_INDEX);
        forms.validate(cmd, app, biz.getFormId(), SUBMIT_INDEX);
        app.setBizId(biz.getId());
        app.setWorkflowId(biz.getWfModelId());
        app.setRefNo(references.getRefNo());
        app.setAssigneeId(user.getUserId());
        app.setSubmittedTime(new Date());
        app.setSubmittedDep(user.getDeptId());
        app.setAppCreatedTime(new Date());
        app.setAppCreatedBy(user.getUserId());
        app.setVersion(1);

        workflow.start(app, user.getUserName());
        require(apps.insertBdapApp(app) == 1, "申请保存失败");
        forms.save(cmd, app.getId(), user.getUserId());
        comment(app, user, AppConstants.MAKE, SUBMIT_INDEX, null);
        return app;
    }

    private BdapApp change(ApprovalCommand cmd, SysUser user) throws Exception {
        ApprovalCommand.Snapshot s = cmd.snapshot;
        require(s.appId != null && s.version != null && s.taskId != null && !s.taskId.isEmpty(), STALE);
        BdapApp app = apps.selectBdapAppById(s.appId);
        require(app != null && s.version.equals(app.getVersion()) && s.taskId.equals(app.getTaskId()), STALE);
        ApprovalState state = ApprovalState.of(app);
        if (cmd.type == RESUBMIT || cmd.type == CLOSE) {
            access.requireApplicantTask(app, user);
        } else if (cmd.type == CLAIM) {
            require(access.candidate(app, user) && app.getOwner() == null && app.getOwnerId() == null,
                    "无权领取或任务已被领取");
        } else {
            require(access.owns(app, user), "仅当前领取人可办理");
        }

        // The winning UPDATE holds this row until commit. No engine call for a losing writer.
        require(apps.reserveTask(app) == 1, STALE);
        app.setVersion(s.version + 1);
        app.setAppUpdatedBy(user.getUserId());
        app.setAppUpdatedTime(new Date());
        workflow.verify(app);

        switch (cmd.type) {
            case CLAIM:
                owner(app, user);
                break;
            case RELEASE:
                owner(app, null);
                break;
            case REASSIGN:
                transfer(cmd, app, user);
                break;
            case CLOSE:
                workflow.close(app);
                break;
            case RESUBMIT:
                require(Integer.valueOf(state.resubmitCode()).equals(cmd.action), "重新提交动作不匹配");
                recordAndAdvance(cmd, app, user, RESUBMIT_INDEX);
                break;
            case REVIEW:
            case BATCH_APPROVE:
                AppActionType action = state.reviewAction(cmd.action);
                require(cmd.type != BATCH_APPROVE || action == APPROVE_INDEX, "批量操作只支持通过");
                recordAndAdvance(cmd, app, user, action);
                break;
            default:
                throw new BusinessException("未知操作");
        }
        require(apps.saveTask(app) == 1, STALE);
        return app;
    }

    private void owner(BdapApp app, SysUser user) {
        app.setOwnerId(user == null ? null : user.getUserId());
        app.setOwner(user == null ? null : user.getUserName());
        app.setContactedWith(null);
    }

    private void transfer(ApprovalCommand cmd, BdapApp app, SysUser user) {
        require(access.canTransfer(app, user), "无权重新分配");
        SysUser target = access.activeUser(cmd.targetId);
        require(!user.getUserId().equals(target.getUserId()) && access.candidate(app, target)
                && user.getDeptId().equals(target.getDeptId()), "接收人不符合任务要求");
        owner(app, target);
        app.setContactedWith(target.getUserName());
        comment(app, user, AppConstants.REASSIGN, REASSIGN_INDEX, target.getUserName());
    }

    private void recordAndAdvance(ApprovalCommand cmd, BdapApp app, SysUser user, AppActionType action)
            throws Exception {
        Long formId = businesses.selectBdapBusinessById(app.getBizId()).getFormId();
        forms.validate(cmd, app, formId, action);
        forms.save(cmd, app.getId(), user.getUserId());
        String event = action == RESUBMIT_INDEX ? AppConstants.RESUBMIT
                : action == RETURN_INDEX ? AppConstants.OPERATE : AppConstants.CHECK;
        String remarks = action == RESUBMIT_INDEX ? null : String.join("\n", cmd.answers.values());
        comment(app, user, event, action, remarks);
        workflow.advance(app, action);
    }

    private void comment(BdapApp app, SysUser user, String event, AppActionType action, String remarks) {
        BdapComment row = new BdapComment();
        row.setAppId(app.getId());
        row.setVersion(1);
        row.setCreatedTime(new Date());
        row.setCreatedBy(user.getUserId());
        row.setActionEvent(event);
        row.setActionType(action.getCode());
        row.setRemarks(remarks);
        boolean applicant = user.getUserId().equals(app.getAppCreatedBy());
        row.setAssignee(applicant ? user.getUserName() : app.getAssignee());
        row.setAssignGroup(user.getDept().getDeptName());
        require(comments.insertBdapComment(row) == 1, "保存意见失败");
    }
}
