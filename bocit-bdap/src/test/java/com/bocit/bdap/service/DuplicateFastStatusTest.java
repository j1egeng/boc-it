package com.bocit.bdap.service;

import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.bocit.common.exception.BusinessException;
import com.bocit.system.domain.SysUser;
import junit.framework.TestCase;
import org.springframework.web.client.ResourceAccessException;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class DuplicateFastStatusTest extends TestCase {

    private ApprovalCommand sampleReviewCommand() {
        ApprovalCommand.Snapshot s = new ApprovalCommand.Snapshot();
        s.appId = 200;
        s.version = 2;
        s.taskId = "task-200";
        s.requestId = UUID.randomUUID().toString();
        ApprovalCommand cmd = new ApprovalCommand(ApprovalCommand.Type.REVIEW, s);
        cmd.formId = 1L;
        cmd.action = 2;
        cmd.answers.put("3", "同意");
        return cmd;
    }

    private SysUser actor(long id) {
        SysUser user = new SysUser();
        user.setUserId(id);
        return user;
    }

    public void testDuplicateInRunningOrRetryReturnsPendingImmediatelyWithoutEngineCall() throws Exception {
        for (String state : new String[]{"PENDING", "RUNNING", "RETRY"}) {
            ApprovalTransactions tx = mock(ApprovalTransactions.class);
            ApprovalWorkflow wf = mock(ApprovalWorkflow.class);
            RecoveryStore recovery = mock(RecoveryStore.class);
            ApprovalAccess access = mock(ApprovalAccess.class);
            ApprovalService service = new ApprovalService(tx, wf, recovery, access, OwnershipTestHook.NOOP);

            ApprovalCommand cmd = sampleReviewCommand();
            when(access.actor()).thenReturn(actor(2L));
            when(tx.lookupExistingOperation(eq(cmd.snapshot.requestId), eq(2L), anyString()))
                    .thenReturn(PreparedOperation.existing(state));

            try {
                service.execute(cmd);
                fail("Expected PendingApprovalException for state " + state);
            } catch (PendingApprovalException expected) {
                assertEquals("PENDING", expected.state);
                assertEquals(cmd.snapshot.requestId, expected.requestId);
                verify(tx, never()).prepare(any());
                verifyZeroInteractions(wf);
                verifyZeroInteractions(recovery);
            }
        }
    }

    public void testDuplicateInManualReturnsManualImmediatelyWithoutEngineCall() throws Exception {
        ApprovalTransactions tx = mock(ApprovalTransactions.class);
        ApprovalWorkflow wf = mock(ApprovalWorkflow.class);
        RecoveryStore recovery = mock(RecoveryStore.class);
        ApprovalAccess access = mock(ApprovalAccess.class);
        ApprovalService service = new ApprovalService(tx, wf, recovery, access, OwnershipTestHook.NOOP);

        ApprovalCommand cmd = sampleReviewCommand();
        when(access.actor()).thenReturn(actor(2L));
        when(tx.lookupExistingOperation(eq(cmd.snapshot.requestId), eq(2L), anyString()))
                .thenReturn(PreparedOperation.existing("MANUAL"));

        try {
            service.execute(cmd);
            fail("Expected PendingApprovalException MANUAL");
        } catch (PendingApprovalException expected) {
            assertEquals("MANUAL", expected.state);
            assertEquals(cmd.snapshot.requestId, expected.requestId);
            verify(tx, never()).prepare(any());
            verifyZeroInteractions(wf);
            verifyZeroInteractions(recovery);
        }
    }

    public void testDuplicateAfterDoneReturnsOriginalAppIdImmediately() throws Exception {
        ApprovalTransactions tx = mock(ApprovalTransactions.class);
        ApprovalWorkflow wf = mock(ApprovalWorkflow.class);
        RecoveryStore recovery = mock(RecoveryStore.class);
        ApprovalAccess access = mock(ApprovalAccess.class);
        ApprovalService service = new ApprovalService(tx, wf, recovery, access, OwnershipTestHook.NOOP);

        ApprovalCommand cmd = sampleReviewCommand();
        when(access.actor()).thenReturn(actor(2L));
        when(tx.lookupExistingOperation(eq(cmd.snapshot.requestId), eq(2L), anyString()))
                .thenReturn(PreparedOperation.done(200));

        assertEquals(Integer.valueOf(200), service.execute(cmd));
        verify(tx, never()).prepare(any());
        verifyZeroInteractions(wf);
        verifyZeroInteractions(recovery);
    }

    public void testSimultaneousDuplicateDedupedInPrepareSkipsAttempt() throws Exception {
        ApprovalTransactions tx = mock(ApprovalTransactions.class);
        ApprovalWorkflow wf = mock(ApprovalWorkflow.class);
        RecoveryStore recovery = mock(RecoveryStore.class);
        ApprovalAccess access = mock(ApprovalAccess.class);
        ApprovalService service = new ApprovalService(tx, wf, recovery, access, OwnershipTestHook.NOOP);

        ApprovalCommand cmd = sampleReviewCommand();
        when(access.actor()).thenReturn(actor(2L));
        when(tx.lookupExistingOperation(eq(cmd.snapshot.requestId), eq(2L), anyString())).thenReturn(null);
        when(tx.prepare(cmd)).thenReturn(PreparedOperation.existing("RUNNING"));

        try {
            service.execute(cmd);
            fail("Expected PendingApprovalException PENDING");
        } catch (PendingApprovalException expected) {
            assertEquals("PENDING", expected.state);
            assertEquals(cmd.snapshot.requestId, expected.requestId);
            verifyZeroInteractions(wf);
            verifyZeroInteractions(recovery);
        }
    }

    public void testFingerprintConflictRejectedWithoutPrepareOrEngineCall() throws Exception {
        ApprovalTransactions tx = mock(ApprovalTransactions.class);
        ApprovalWorkflow wf = mock(ApprovalWorkflow.class);
        RecoveryStore recovery = mock(RecoveryStore.class);
        ApprovalAccess access = mock(ApprovalAccess.class);
        ApprovalService service = new ApprovalService(tx, wf, recovery, access, OwnershipTestHook.NOOP);

        ApprovalCommand cmd = sampleReviewCommand();
        when(access.actor()).thenReturn(actor(43L));
        when(tx.lookupExistingOperation(eq(cmd.snapshot.requestId), eq(43L), anyString()))
                .thenThrow(new BusinessException("操作号已用于其他请求"));

        try {
            service.execute(cmd);
            fail("Expected BusinessException");
        } catch (BusinessException expected) {
            assertFalse(expected instanceof PendingApprovalException);
            assertTrue(expected.getMessage().contains("操作号"));
            verify(tx, never()).prepare(any());
            verifyZeroInteractions(wf);
            verifyZeroInteractions(recovery);
        }
    }

    public void testNewRequestCompletesSynchronouslyOrReturnsPendingWithSingleStateRead() throws Exception {
        ApprovalTransactions tx = mock(ApprovalTransactions.class);
        ApprovalWorkflow wf = mock(ApprovalWorkflow.class);
        RecoveryStore recovery = mock(RecoveryStore.class);
        ApprovalAccess access = mock(ApprovalAccess.class);
        ApprovalService service = new ApprovalService(tx, wf, recovery, access, OwnershipTestHook.NOOP);

        ApprovalCommand cmd = sampleReviewCommand();
        String id = cmd.snapshot.requestId;
        ApprovalIntent intent = new ApprovalIntent();
        intent.actorId = 2L;
        intent.command = cmd;
        intent.request = new WorkflowInfoDto();
        intent.request.setRequestId(id);
        intent.request.setFingerprint(cmd.fingerprint(2L));

        when(access.actor()).thenReturn(actor(2L));
        when(tx.lookupExistingOperation(eq(id), eq(2L), anyString())).thenReturn(null);
        when(tx.prepare(cmd)).thenReturn(PreparedOperation.accepted());
        when(recovery.acquireInitial(id)).thenReturn(1);
        when(recovery.load(id, 1)).thenReturn(intent);

        // Happy path: synchronous commit returns appId with 0 trailing status polls
        WorkflowInfoDto receipt = new WorkflowInfoDto();
        when(wf.deliver(intent, 1)).thenReturn(receipt);
        when(tx.commit(intent, 1, receipt)).thenReturn(200);
        assertEquals(Integer.valueOf(200), service.execute(cmd));
        verify(recovery, never()).stateOf(anyString());
        verify(recovery, never()).status(anyString());

        // Transient failure path: single stateOf read, no 80-iteration polling loop
        reset(wf, recovery);
        when(recovery.acquireInitial(id)).thenReturn(1);
        when(recovery.load(id, 1)).thenReturn(intent);
        when(wf.deliver(intent, 1)).thenThrow(new ResourceAccessException("read timeout"));
        when(recovery.stateOf(id)).thenReturn(new RecoveryStore.StateView("RETRY", 200));

        try {
            service.execute(cmd);
            fail("Expected PendingApprovalException PENDING");
        } catch (PendingApprovalException expected) {
            assertEquals("PENDING", expected.state);
            assertEquals(id, expected.requestId);
            verify(recovery, times(1)).failed(eq(id), eq(1), eq("ENGINE"), eq(false));
            verify(recovery, times(1)).stateOf(id);
            verify(recovery, never()).status(anyString());
        }
    }
}
