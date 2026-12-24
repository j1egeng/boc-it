package com.bocit.bdap.service;

import com.bocit.bdap.Enums.AppActionType;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.bocit.common.exception.BusinessException;
import junit.framework.TestCase;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

public class RecoveryWorkerBoundedTest extends TestCase {

    public void testSlowTaskDoesNotBlockNormalTasksAndRunsOffSchedulerThread() throws Exception {
        ApprovalService service = mock(ApprovalService.class);
        RecoveryStore store = mock(RecoveryStore.class);
        RecoveryMetrics metrics = new RecoveryMetrics();
        CountDownLatch slowStarted = new CountDownLatch(1);
        CountDownLatch releaseSlow = new CountDownLatch(1);
        CountDownLatch normalsDone = new CountDownLatch(3);
        Set<String> workerThreads = ConcurrentHashMap.newKeySet();

        doAnswer(inv -> {
            String id = inv.getArgument(0);
            workerThreads.add(Thread.currentThread().getName());
            if ("slow".equals(id)) {
                slowStarted.countDown();
                releaseSlow.await(5, TimeUnit.SECONDS);
            } else {
                normalsDone.countDown();
            }
            return null;
        }).when(service).attempt(anyString());
        when(store.due(anyInt())).thenReturn(Arrays.asList("slow", "n1", "n2", "n3"));

        ApprovalRecoveryWorker worker = new ApprovalRecoveryWorker(service, store, metrics, 2, 4, 20);
        try {
            worker.recover();
            assertTrue("Slow task should start", slowStarted.await(3, TimeUnit.SECONDS));
            assertTrue("All 3 normal tasks must finish before slow task is released",
                    normalsDone.await(3, TimeUnit.SECONDS));
            for (String name : workerThreads) {
                assertTrue("Expected recovery worker thread, got " + name, name.startsWith("approval-recovery-"));
            }
            releaseSlow.countDown();
            long deadline = System.currentTimeMillis() + 3000;
            while (worker.inFlightCount() > 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertEquals(0, worker.inFlightCount());
        } finally {
            releaseSlow.countDown();
            worker.shutdown();
        }
    }

    public void testInFlightDedupAndCleanupOnExceptionAndShutdown() throws Exception {
        ApprovalService service = mock(ApprovalService.class);
        RecoveryStore store = mock(RecoveryStore.class);
        RecoveryMetrics metrics = new RecoveryMetrics();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger callsForA = new AtomicInteger();

        doAnswer(inv -> {
            String id = inv.getArgument(0);
            if ("a".equals(id)) {
                callsForA.incrementAndGet();
                entered.countDown();
                release.await(5, TimeUnit.SECONDS);
                throw new RuntimeException("simulated worker crash");
            }
            return null;
        }).when(service).attempt(anyString());
        when(store.due(anyInt())).thenReturn(Arrays.asList("a", "b", "c", "d"));

        // Capacity = 1 active thread + 1 queue slot = 2 total
        ApprovalRecoveryWorker worker = new ApprovalRecoveryWorker(service, store, metrics, 1, 1, 10);
        try {
            worker.recover();
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            // Second scan while saturated must NOT duplicate "a" or "b" or exceed capacity 2.
            worker.recover();
            assertEquals(2, worker.inFlightCount());
            assertEquals(1, callsForA.get());

            // Shutting down cancels queued "b" and clears inFlight cleanly.
            worker.shutdown();
            assertEquals(0, worker.inFlightCount());
        } finally {
            release.countDown();
            worker.shutdown();
        }

        // Verify exception path cleans up inFlight so a later scan can re-dispatch.
        ApprovalService failingService = mock(ApprovalService.class);
        CountDownLatch failedDone = new CountDownLatch(1);
        doAnswer(inv -> {
            try {
                throw new RuntimeException("boom");
            } finally {
                failedDone.countDown();
            }
        }).when(failingService).attempt("x");
        when(store.due(anyInt())).thenReturn(Collections.singletonList("x"));
        ApprovalRecoveryWorker worker2 = new ApprovalRecoveryWorker(failingService, store, metrics, 1, 2, 10);
        try {
            worker2.recover();
            assertTrue(failedDone.await(3, TimeUnit.SECONDS));
            long deadline = System.currentTimeMillis() + 3000;
            while (worker2.inFlightCount() > 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertEquals(0, worker2.inFlightCount());
        } finally {
            worker2.shutdown();
        }
    }

    public void testConcurrentStartCompletionRechecksOperationHistory() throws Exception {
        IBdapWorkflowService engine = mock(IBdapWorkflowService.class);
        RecoveryStore store = mock(RecoveryStore.class);
        ApprovalWorkflow wf = new ApprovalWorkflow(engine, store);

        ApprovalIntent intent = new ApprovalIntent();
        intent.action = AppActionType.SUBMIT_INDEX;
        intent.request = new WorkflowInfoDto();
        intent.request.setRequestId("11111111-1111-1111-1111-111111111111");
        intent.request.setDeploymentId("it-COMMON");

        WorkflowInfoDto notStarted = new WorkflowInfoDto();
        notStarted.setOperationState("NOT_STARTED");
        WorkflowInfoDto alreadyMoved = new WorkflowInfoDto();
        alreadyMoved.setProcessInstanceId("inst-1");
        alreadyMoved.setTaskId("t-2");
        alreadyMoved.setTask("usertask2");
        WorkflowInfoDto applied = new WorkflowInfoDto();
        applied.setOperationState("APPLIED");
        applied.setExecutionId("inst-1");
        applied.setSourceTaskId("t-1");

        // Concurrent worker completed usertask1 between operationHistory and startWorkflow -> recovers via APPLIED!
        when(engine.operationHistory(intent.request)).thenReturn(notStarted, applied);
        when(engine.startWorkflow(intent.request)).thenReturn(alreadyMoved);
        WorkflowInfoDto receipt = wf.deliver(intent, 2);
        assertEquals("APPLIED", receipt.getOperationState());
        assertEquals("inst-1", receipt.getExecutionId());
        verify(engine, never()).completeTask(any());

        // If recheck does NOT confirm APPLIED, must fail closed with BusinessException.
        WorkflowInfoDto unexpected = new WorkflowInfoDto();
        unexpected.setOperationState("NOT_APPLIED");
        when(engine.operationHistory(intent.request)).thenReturn(notStarted, unexpected);
        try {
            wf.deliver(intent, 2);
            fail("Expected BusinessException when recheck is not APPLIED");
        } catch (BusinessException expected) {
            assertTrue(expected.getMessage().contains("任务已变更"));
        }
    }
}
