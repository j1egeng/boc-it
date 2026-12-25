package com.bocit.bdap.service;

import com.bocit.bdap.constants.AppConstants;
import com.bocit.bdap.domain.*;
import com.bocit.bdap.Enums.AppActionType;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.bocit.bdap.mapper.BdapAppMapper;
import com.bocit.common.exception.BusinessException;
import com.bocit.system.domain.SysUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.util.Date;

import static com.bocit.bdap.Enums.AppActionType.*;
import static com.bocit.bdap.service.ApprovalAccess.require;
import static com.bocit.bdap.service.ApprovalCommand.Type.*;

@Service
@RequiredArgsConstructor
public class ApprovalTransactions {
    private static final String STALE = "任务已变更，请刷新后重试";
    private final BdapAppMapper apps;
    private final IBdapAppService references;
    private final IBdapCommentService comments;
    private final ApprovalWorkflow workflow;
    private final IBdapBusinessService businesses;
    private final ApprovalAccess access;
    private final ApprovalForms forms;

    private final RecoveryStore recovery;
    private final ApprovalInbox inbox;
    private final ApprovalSnapshotService snapshots;

    /** Non-locking lookup of a committed operation result, used outside write transactions. */
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Integer findCommittedOperation(String requestId, Long actorId, String digest) {
        OperationRecord op = apps.findOperation(requestId);
        if (op == null) return null;
        require(actorId.equals(op.getActorId()) && digest.equals(op.getFingerprint()), "操作号已用于其他请求");
        return op.getAppId();
    }

    /**
     * Read-only precheck for CLAIM / RELEASE / REASSIGN.
     * Exits and releases its DB connection before remote workflow verification runs.
     */
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public OwnershipSnapshot.Precheck precheckOwnership(ApprovalCommand cmd, SysUser user, String digest) {
        ApprovalCommand.Snapshot s = cmd.snapshot;
        OperationRecord op = apps.findOperation(s.requestId);
        if (op != null) {
            require(user.getUserId().equals(op.getActorId()) && digest.equals(op.getFingerprint()),
                    "操作号已用于其他请求");
            if (op.getAppId() != null) return OwnershipSnapshot.Precheck.done(op.getAppId());
        }
        require(s.appId != null && s.version != null && s.taskId != null && !s.taskId.isEmpty(), STALE);
        recovery.checkAvailableReadOnly(s.appId);
        BdapApp app = current(s);
        require(app.getExecutionId() != null && !app.getExecutionId().isEmpty(), STALE);
        validateOwnershipAccess(cmd, app, user);
        return OwnershipSnapshot.Precheck.proceed(OwnershipSnapshot.of(cmd, app, user));
    }

    /**
     * Short write transaction for CLAIM / RELEASE / REASSIGN.
     * Preserves lock order (operation key -> application row -> blocked_app) and re-checks live state.
     */
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public Integer commitOwnership(ApprovalCommand cmd, String digest, OwnershipSnapshot expected) {
        ApprovalCommand.Snapshot s = cmd.snapshot;
        apps.beginOperation(s.requestId, expected.actorId, digest, cmd.type.name(), s.taskId, s.version);
        require(digest.equals(apps.operationFingerprint(s.requestId)), "操作号已用于其他请求");
        Integer previous = apps.operationResult(s.requestId);
        if (previous != null) return previous;

        recovery.lockAvailable(s.appId);
        SysUser user = access.actor();
        require(user.getUserId().equals(expected.actorId), "操作人已变更");
        BdapApp app = current(s);
        require(expected.matches(app), STALE);
        SysUser target = validateOwnershipAccess(cmd, app, user);

        reserve(app, user.getUserId());
        if (cmd.type == REASSIGN) applyTransfer(app, user, target);
        else owner(app, cmd.type == CLAIM ? user : null);
        require(apps.saveTask(app) == 1 && apps.finishOperation(s.requestId, app.getId()) == 1, STALE);
        inbox.refresh(app);
        return app.getId();
    }

    private SysUser validateOwnershipAccess(ApprovalCommand cmd, BdapApp app, SysUser user) {
        if (cmd.type == CLAIM) {
            require(access.candidate(app, user) && app.getOwner() == null && app.getOwnerId() == null,
                    "无权领取或任务已被领取");
            return null;
        }
        require(access.owns(app, user), "仅当前领取人可办理");
        if (cmd.type == REASSIGN) {
            require(access.canTransfer(app, user), "无权重新分配");
            SysUser target = access.activeUser(cmd.targetId);
            require(!user.getUserId().equals(target.getUserId()) && access.candidate(app, target)
                    && user.getDeptId().equals(target.getDeptId()), "接收人不符合任务要求");
            return target;
        }
        return null;
    }

    /** Non-locking fast lookup for duplicate durable operations before opening any write transaction. */
    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public PreparedOperation lookupExistingOperation(String requestId, Long actorId, String digest) {
        OperationRecord op = apps.findOperation(requestId);
        if (op == null) return null;
        require(actorId.equals(op.getActorId()) && digest.equals(op.getFingerprint()), "操作号已用于其他请求");
        if (op.getAppId() != null) return PreparedOperation.done(op.getAppId());
        RecoveryStore.StateView view = recovery.stateOf(requestId);
        if (view == null) return null;
        if ("DONE".equals(view.state) && view.appId != null) return PreparedOperation.done(view.appId);
        return PreparedOperation.existing(view.state);
    }

    // Commit the intent before the first engine mutation. Ownership actions use precheckOwnership/commitOwnership.
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public PreparedOperation prepare(ApprovalCommand cmd) throws Exception {
        ApprovalCommand.Snapshot s = cmd.snapshot;
        require(s != null && s.requestId != null &&
                s.requestId.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"), "缺少有效操作号");
        SysUser user = access.actor();
        String digest = cmd.fingerprint(user.getUserId());
        apps.beginOperation(s.requestId, user.getUserId(), digest, cmd.type.name(), s.taskId, s.version);
        require(digest.equals(apps.operationFingerprint(s.requestId)), "操作号已用于其他请求");
        Integer previous = apps.operationResult(s.requestId);
        if (previous != null) return PreparedOperation.done(previous);
        RecoveryStore.StateView existing = recovery.stateOf(s.requestId);
        if (existing != null) {
            if ("DONE".equals(existing.state) && existing.appId != null) return PreparedOperation.done(existing.appId);
            return PreparedOperation.existing(existing.state);
        }

        BdapApp app;
        AppActionType action;
        String engineCheck;
        ApprovalResubmitPolicy.ResubmitDecision resubmitDecision = null;
        if (cmd.type == CREATE) {
            BdapBusiness biz = businesses.selectBdapBusinessById(cmd.bizId);
            require(biz != null && "ITD".equals(user.getDept().getDeptName()), "业务或申请部门不匹配");
            require(s.appId == null && s.version == null && s.taskId == null, "新申请不能绑定已有任务");
            ApprovalState.NEW.check(SUBMIT_INDEX);
            app = new BdapApp();
            app.setWorkflowId(biz.getWfModelId());
            app.setRefNo(references.getRefNo());
            action = SUBMIT_INDEX;
            forms.validate(cmd, app, biz.getFormId(), action);
            engineCheck = ApprovalWorkflow.decision(app, action);
        } else {
            require(s.appId != null && s.version != null && s.taskId != null && !s.taskId.isEmpty(), STALE);
            recovery.lockAvailable(s.appId);
            app = current(s);
            if (cmd.type == RESUBMIT || cmd.type == CLOSE) {
                access.requireApplicantTask(app, user);
            } else if (cmd.type == CLAIM) {
                require(access.candidate(app, user) && app.getOwner() == null && app.getOwnerId() == null,
                        "无权领取或任务已被领取");
            } else {
                require(access.owns(app, user), "仅当前领取人可办理");
            }
            ApprovalState state = ApprovalState.of(app);
            switch (cmd.type) {
                case CLAIM:
                case RELEASE:
                case REASSIGN:
                    throw new IllegalStateException("归属变更应通过短事务协调入口执行");
                case CLOSE:
                    action = null;
                    break;
                case RESUBMIT:
                    require(Integer.valueOf(state.resubmitCode()).equals(cmd.action), "重新提交动作不匹配");
                    action = RESUBMIT_INDEX;
                    break;
                case REVIEW:
                case BATCH_APPROVE:
                    action = state.reviewAction(cmd.action);
                    require(cmd.type != BATCH_APPROVE || action == APPROVE_INDEX, "批量操作只支持通过");
                    break;
                default:
                    throw new BusinessException("未知操作");
            }
            BdapBusiness biz = cmd.type == CLOSE ? null : businesses.selectBdapBusinessById(app.getBizId());
            if (cmd.type != CLOSE)
                forms.validate(cmd, app, biz.getFormId(), action);
            if (cmd.type == RESUBMIT && state == ApprovalState.RETURNED) {
                resubmitDecision = snapshots.evaluateReturnResubmit(app, biz, cmd);
                engineCheck = resubmitDecision.engineCheck;
            } else {
                if (action == APPROVE_INDEX) {
                    snapshots.verifyCriticalAttachmentsBeforeApprove(app, biz);
                }
                engineCheck = ApprovalWorkflow.decision(app, action);
            }
        }
        ApprovalIntent intent = ApprovalIntent.capture(cmd, action, app, user, digest, engineCheck);
        if (resubmitDecision != null) {
            intent.resubmitRoute = resubmitDecision.routeDecision;
            intent.baselineSnapshotNo = resubmitDecision.baselineSnapshotNo;
            intent.resubmitReasons = resubmitDecision.reasons;
        }
        recovery.enqueue(intent);
        return PreparedOperation.accepted();
    }

    private BdapApp current(ApprovalCommand.Snapshot s) {
        BdapApp app = apps.selectBdapAppById(s.appId);
        require(app != null && s.version.equals(app.getVersion()) && s.taskId.equals(app.getTaskId()), STALE);
        return app;
    }

    private void reserve(BdapApp app, Long actor) {
        require(apps.reserveTask(app) == 1, STALE);
        app.setVersion(app.getVersion() + 1);
        app.setAppUpdatedBy(actor);
        app.setAppUpdatedTime(new Date());
    }

    @Transactional(rollbackFor = Exception.class)
    public int commit(ApprovalIntent intent, int attempt, WorkflowInfoDto receipt) throws Exception {
        ApprovalCommand cmd = intent.command;
        String id = cmd.snapshot.requestId;
        Integer previous = apps.operationResult(id);
        if (previous != null) return previous;
        BdapApp app;
        if (cmd.type == CREATE) {
            app = new BdapApp();
            app.setBizId(cmd.bizId);
            app.setWorkflowId(intent.request.getDeploymentId());
            app.setExecutionId(receipt.getExecutionId());
            app.setRefNo(intent.refNo);
            app.setAssigneeId(intent.actorId);
            app.setSubmittedTime(intent.acceptedAt);
            app.setSubmittedDep(intent.deptId);
            app.setAppCreatedTime(intent.acceptedAt);
            app.setAppCreatedBy(intent.actorId);
            app.setVersion(1);
            workflow.project(app, intent.action, receipt);
            require(apps.insertBdapApp(app) == 1, "申请保存失败");
        } else {
            app = current(cmd.snapshot);
            require(receipt.getExecutionId().equals(app.getExecutionId())
                    && receipt.getSourceTaskId().equals(app.getTaskId()), STALE);
            reserve(app, intent.actorId);
        }
        if (cmd.type != CLOSE) {
            forms.save(cmd, app.getId(), intent.actorId);
            String event = cmd.type == CREATE ? AppConstants.MAKE : cmd.type == RESUBMIT ? AppConstants.RESUBMIT
                    : intent.action == RETURN_INDEX ? AppConstants.OPERATE : AppConstants.CHECK;
            boolean applicant = cmd.type == CREATE || cmd.type == RESUBMIT;
            String remarks = applicant ? null : String.join("\n", cmd.answers.values());
            if (cmd.type == RESUBMIT && ApprovalResubmitPolicy.ROUTE_RE_REVIEW.equals(intent.resubmitRoute)) {
                remarks = "补充材料涉及关键变更，已自动转回复审：" +
                        (intent.resubmitReasons == null ? "" : String.join(", ", intent.resubmitReasons));
            }
            comment(app, intent.actorId, applicant ? intent.actorName : app.getAssignee(), intent.request.getDepartment(),
                    event, intent.action, remarks);
            if (cmd.type == RESUBMIT && intent.resubmitRoute != null) {
                snapshots.recordResubmitAudit(id, app.getId(), intent.baselineSnapshotNo,
                        intent.resubmitRoute, intent.request.getCheck(), intent.resubmitReasons);
            }
        }
        if (cmd.type != CREATE) {
            workflow.project(app, intent.action, receipt);
            require(apps.saveTask(app) == 1, STALE);
            if (intent.action == APPROVE_INDEX && "opwttask".equals(receipt.getTask())) {
                snapshots.captureApprovedSnapshot(app, intent.actorId, intent.sourceNode, receipt.getSourceTaskId(), id);
            }
        }
        inbox.refresh(app);
        require(apps.finishOperation(id, app.getId()) == 1, "操作结果保存失败");
        recovery.complete(id, attempt, app.getId(), receipt,
                "APPLIED".equals(receipt.getOperationState()) ? "HISTORY_REPAIRED" : "DELIVERED");
        return app.getId();
    }

    private void owner(BdapApp app, SysUser user) {
        app.setOwnerId(user == null ? null : user.getUserId());
        app.setOwner(user == null ? null : user.getUserName());
        app.setContactedWith(null);
    }

    private void applyTransfer(BdapApp app, SysUser user, SysUser target) {
        owner(app, target);
        app.setContactedWith(target.getUserName());
        comment(app, user.getUserId(), app.getAssignee(), app.getAssignGroup(),
                AppConstants.REASSIGN, REASSIGN_INDEX, target.getUserName());
    }

    private void comment(BdapApp app, Long actor, String assignee, String dept, String event,
                         AppActionType action, String remarks) {
        BdapComment row = new BdapComment();
        row.setAppId(app.getId());
        row.setVersion(1);
        row.setCreatedTime(new Date());
        row.setCreatedBy(actor);
        row.setActionEvent(event);
        row.setActionType(action.getCode());
        row.setRemarks(remarks);
        row.setAssignee(assignee);
        row.setAssignGroup(dept);
        require(comments.insertBdapComment(row) == 1, "保存意见失败");
    }
}
