package com.bocit.bdap.service;

import com.bocit.bdap.domain.BdapApp;
import com.bocit.system.domain.SysUser;

import java.util.Objects;

/** Server-side immutable snapshot captured outside the write transaction before remote verification. */
final class OwnershipSnapshot {
    final ApprovalCommand.Type type;
    final Integer appId;
    final Integer version;
    final String executionId;
    final String taskId;
    final String task;
    final String status;
    final String assignGroup;
    final String assignee;
    final Long ownerId;
    final String owner;
    final Long appCreatedBy;
    final Long actorId;
    final Long targetId;

    private OwnershipSnapshot(ApprovalCommand cmd, BdapApp app, SysUser actor) {
        this.type = cmd.type;
        this.appId = app.getId();
        this.version = app.getVersion();
        this.executionId = app.getExecutionId();
        this.taskId = app.getTaskId();
        this.task = app.getTask();
        this.status = app.getStatus();
        this.assignGroup = app.getAssignGroup();
        this.assignee = app.getAssignee();
        this.ownerId = app.getOwnerId();
        this.owner = app.getOwner();
        this.appCreatedBy = app.getAppCreatedBy();
        this.actorId = actor.getUserId();
        this.targetId = cmd.targetId;
    }

    static OwnershipSnapshot of(ApprovalCommand cmd, BdapApp app, SysUser actor) {
        return new OwnershipSnapshot(cmd, app, actor);
    }

    boolean matches(BdapApp app) {
        return app != null
                && Objects.equals(appId, app.getId())
                && Objects.equals(version, app.getVersion())
                && Objects.equals(executionId, app.getExecutionId())
                && Objects.equals(taskId, app.getTaskId())
                && Objects.equals(task, app.getTask())
                && Objects.equals(status, app.getStatus())
                && Objects.equals(assignGroup, app.getAssignGroup())
                && Objects.equals(assignee, app.getAssignee())
                && Objects.equals(ownerId, app.getOwnerId())
                && Objects.equals(owner, app.getOwner())
                && Objects.equals(appCreatedBy, app.getAppCreatedBy());
    }

    static final class Precheck {
        final Integer committedAppId;
        final OwnershipSnapshot snapshot;

        private Precheck(Integer committedAppId, OwnershipSnapshot snapshot) {
            this.committedAppId = committedAppId;
            this.snapshot = snapshot;
        }

        static Precheck done(Integer appId) {
            return new Precheck(appId, null);
        }

        static Precheck proceed(OwnershipSnapshot snapshot) {
            return new Precheck(null, snapshot);
        }
    }
}
