package com.bocit.bdap.service;

import com.bocit.bdap.domain.BdapApp;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.bocit.common.exception.BusinessException;
import com.bocit.system.domain.SysUser;
import junit.framework.TestCase;
import org.apache.ibatis.session.ExecutorType;
import org.apache.ibatis.session.SqlSession;
import org.mockito.InOrder;
import org.mybatis.spring.SqlSessionHolder;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.ResourceAccessException;

import java.sql.Connection;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class OwnershipShortTransactionTest extends TestCase {

    private OwnershipSnapshot sampleSnapshot(ApprovalCommand cmd) {
        BdapApp app = new BdapApp();
        app.setId(cmd.snapshot.appId);
        app.setVersion(cmd.snapshot.version);
        app.setExecutionId("exec-100");
        app.setTaskId(cmd.snapshot.taskId);
        app.setTask("usertask2");
        app.setStatus("p");
        app.setAssignGroup("ITD");
        app.setAssignee("checker");
        app.setAppCreatedBy(1L);
        SysUser actor = new SysUser();
        actor.setUserId(2L);
        return OwnershipSnapshot.of(cmd, app, actor);
    }

    private ApprovalCommand sampleClaimCommand() {
        ApprovalCommand.Snapshot s = new ApprovalCommand.Snapshot();
        s.appId = 100;
        s.version = 1;
        s.taskId = "task-1";
        s.requestId = UUID.randomUUID().toString();
        return new ApprovalCommand(ApprovalCommand.Type.CLAIM, s);
    }

    private SysUser activeActor(long id) {
        SysUser user = new SysUser();
        user.setUserId(id);
        return user;
    }

    public void testVerifyRejectsActiveTransactionOrBoundResources() throws Exception {
        IBdapWorkflowService engine = mock(IBdapWorkflowService.class);
        ApprovalWorkflow workflow = new ApprovalWorkflow(engine, mock(RecoveryStore.class));
        OwnershipSnapshot expected = sampleSnapshot(sampleClaimCommand());

        // 1. Active transaction must be rejected before calling engine
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            workflow.verify(expected);
            fail("Expected IllegalStateException when transaction is active");
        } catch (IllegalStateException ok) {
            verifyZeroInteractions(engine);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }

        // 2. Thread-bound JDBC ConnectionHolder must be rejected before calling engine
        Object dsKey = new Object();
        TransactionSynchronizationManager.bindResource(dsKey, new ConnectionHolder(mock(Connection.class)));
        try {
            workflow.verify(expected);
            fail("Expected IllegalStateException when JDBC connection is bound");
        } catch (IllegalStateException ok) {
            verifyZeroInteractions(engine);
        } finally {
            TransactionSynchronizationManager.unbindResource(dsKey);
        }

        // 3. Thread-bound MyBatis SqlSessionHolder must be rejected before calling engine
        Object sfKey = new Object();
        TransactionSynchronizationManager.bindResource(sfKey,
                new SqlSessionHolder(mock(SqlSession.class), ExecutorType.SIMPLE, null));
        try {
            workflow.verify(expected);
            fail("Expected IllegalStateException when SqlSession is bound");
        } catch (IllegalStateException ok) {
            verifyZeroInteractions(engine);
        } finally {
            TransactionSynchronizationManager.unbindResource(sfKey);
        }

        // 4. Clean thread (no tx, no connection, no SqlSession) succeeds when live state matches
        WorkflowInfoDto live = new WorkflowInfoDto();
        live.setCompleted(false);
        live.setTaskId("task-1");
        live.setTask("usertask2");
        live.setAssignee("checker");
        live.setAssignGroup("ITD");
        when(engine.searchInstanceStatus(any(WorkflowInfoDto.class))).thenReturn(live);
        workflow.verify(expected);
        verify(engine, times(1)).searchInstanceStatus(any(WorkflowInfoDto.class));

        // 5. Completed or mismatched task rejected
        live.setCompleted(true);
        try {
            workflow.verify(expected);
            fail("Expected BusinessException for completed task");
        } catch (BusinessException ok) {
            assertTrue(ok.getMessage().contains("任务已变更"));
        }
    }

    public void testFastPathReplaySkipsEngineAndCommit() throws Exception {
        ApprovalTransactions tx = mock(ApprovalTransactions.class);
        ApprovalWorkflow wf = mock(ApprovalWorkflow.class);
        ApprovalAccess access = mock(ApprovalAccess.class);
        OwnershipTestHook hook = mock(OwnershipTestHook.class);
        ApprovalService service = new ApprovalService(tx, wf, mock(RecoveryStore.class), access, hook);

        ApprovalCommand cmd = sampleClaimCommand();
        when(access.actor()).thenReturn(activeActor(2L));
        when(tx.precheckOwnership(eq(cmd), any(SysUser.class), anyString()))
                .thenReturn(OwnershipSnapshot.Precheck.done(100));

        assertEquals(Integer.valueOf(100), service.execute(cmd));
        verifyZeroInteractions(wf);
        verifyZeroInteractions(hook);
        verify(tx, never()).commitOwnership(any(), any(), any());
    }

    public void testConcurrentTwinCommittedDuringPrecheckOrVerifyReturnsCommittedResult() throws Exception {
        ApprovalTransactions tx = mock(ApprovalTransactions.class);
        ApprovalWorkflow wf = mock(ApprovalWorkflow.class);
        ApprovalAccess access = mock(ApprovalAccess.class);
        ApprovalService service = new ApprovalService(tx, wf, mock(RecoveryStore.class), access, OwnershipTestHook.NOOP);

        ApprovalCommand cmd = sampleClaimCommand();
        when(access.actor()).thenReturn(activeActor(2L));

        // Case 1: Precheck sees stale version because identical twin just committed
        when(tx.precheckOwnership(eq(cmd), any(SysUser.class), anyString()))
                .thenThrow(new BusinessException("任务已变更，请刷新后重试"));
        when(tx.findCommittedOperation(eq(cmd.snapshot.requestId), eq(2L), anyString())).thenReturn(100);
        assertEquals(Integer.valueOf(100), service.execute(cmd));
        verifyZeroInteractions(wf);
        verify(tx, never()).commitOwnership(any(), any(), any());

        // Case 2: Engine verify fails after identical twin committed
        OwnershipSnapshot snap = sampleSnapshot(cmd);
        reset(tx, wf);
        when(tx.precheckOwnership(eq(cmd), any(SysUser.class), anyString()))
                .thenReturn(OwnershipSnapshot.Precheck.proceed(snap));
        doThrow(new ResourceAccessException("read timeout")).when(wf).verify(snap);
        when(tx.findCommittedOperation(eq(cmd.snapshot.requestId), eq(2L), anyString())).thenReturn(100);
        assertEquals(Integer.valueOf(100), service.execute(cmd));
        verify(tx, never()).commitOwnership(any(), any(), any());
    }

    public void testEngineFailureWithoutCommittedTwinDoesNotCommit() throws Exception {
        ApprovalTransactions tx = mock(ApprovalTransactions.class);
        ApprovalWorkflow wf = mock(ApprovalWorkflow.class);
        ApprovalAccess access = mock(ApprovalAccess.class);
        OwnershipTestHook hook = mock(OwnershipTestHook.class);
        ApprovalService service = new ApprovalService(tx, wf, mock(RecoveryStore.class), access, hook);

        ApprovalCommand cmd = sampleClaimCommand();
        OwnershipSnapshot snap = sampleSnapshot(cmd);
        when(access.actor()).thenReturn(activeActor(2L));
        when(tx.precheckOwnership(eq(cmd), any(SysUser.class), anyString()))
                .thenReturn(OwnershipSnapshot.Precheck.proceed(snap));
        doThrow(new ResourceAccessException("read timeout")).when(wf).verify(snap);
        when(tx.findCommittedOperation(eq(cmd.snapshot.requestId), eq(2L), anyString())).thenReturn(null);

        try {
            service.execute(cmd);
            fail("Expected ResourceAccessException");
        } catch (ResourceAccessException ok) {
            verifyZeroInteractions(hook);
            verify(tx, never()).commitOwnership(any(), any(), any());
        }
    }

    public void testStrictPhaseOrderPrecheckVerifyHookCommit() throws Exception {
        ApprovalTransactions tx = mock(ApprovalTransactions.class);
        ApprovalWorkflow wf = mock(ApprovalWorkflow.class);
        ApprovalAccess access = mock(ApprovalAccess.class);
        OwnershipTestHook hook = mock(OwnershipTestHook.class);
        ApprovalService service = new ApprovalService(tx, wf, mock(RecoveryStore.class), access, hook);

        ApprovalCommand cmd = sampleClaimCommand();
        OwnershipSnapshot snap = sampleSnapshot(cmd);
        when(access.actor()).thenReturn(activeActor(2L));
        when(tx.precheckOwnership(eq(cmd), any(SysUser.class), anyString()))
                .thenReturn(OwnershipSnapshot.Precheck.proceed(snap));
        when(tx.commitOwnership(eq(cmd), anyString(), eq(snap))).thenReturn(100);

        assertEquals(Integer.valueOf(100), service.execute(cmd));
        InOrder order = inOrder(tx, wf, hook);
        order.verify(tx).precheckOwnership(eq(cmd), any(SysUser.class), anyString());
        order.verify(wf).verify(snap);
        order.verify(hook).afterVerifyBeforeCommit(cmd, snap);
        order.verify(tx).commitOwnership(eq(cmd), anyString(), eq(snap));
    }
}
