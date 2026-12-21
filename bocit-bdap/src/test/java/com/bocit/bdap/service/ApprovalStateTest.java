package com.bocit.bdap.service;

import com.bocit.bdap.Enums.AppActionType;
import com.bocit.bdap.Enums.AppStatus;
import com.bocit.bdap.domain.*;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.bocit.common.exception.BusinessException;
import junit.framework.TestCase;

import java.util.Collections;
import static com.bocit.bdap.service.ApprovalState.*;
import static org.mockito.Mockito.*;

public class ApprovalStateTest extends TestCase {
    private void matrix(ApprovalState state, String allowed) {
        for (AppActionType action : AppActionType.values())
            assertEquals(state + " " + action, allowed.contains(action.getCode()), state.allows(action));
    }

    public void testSevenActionsAcrossEightStates() {
        assertEquals(7, AppActionType.values().length);
        matrix(NEW, "0");
        matrix(REVIEW, "124");
        matrix(EXECUTION, "456");
        matrix(REJECTED, "3");
        matrix(RETURNED, "3");
        matrix(COMPLETE, "");
        matrix(CLOSED, "");
        matrix(INVALID, "");
    }

    private ApprovalState state(String status, String task) {
        BdapApp app = new BdapApp();
        app.setStatus(status);
        app.setTask(task);
        return ApprovalState.of(app);
    }

    public void testClassifyActualTask() {
        assertEquals(REVIEW, state("p", "usertask2"));
        assertEquals(REVIEW, state("p", "usertask3"));
        assertEquals(EXECUTION, state("p", "opwttask"));
        assertEquals(REJECTED, state("r", "usertask1"));
        assertEquals(RETURNED, state("rt", "usertask1"));
        assertEquals(CLOSED, state("x", null));
        assertEquals(COMPLETE, state("c", null));
    }

    public void testInvalidPairsFailClosed() {
        for (String status : new String[]{"p", "c", "x", "r", "rt", null, "unknown"})
            assertEquals(INVALID, state(status, "customTask"));
        assertEquals(INVALID, state("p", "usertask1"));
        assertEquals(INVALID, state("r", "usertask2"));
        assertEquals(INVALID, state("rt", "opwttask"));
        assertEquals(INVALID, state("c", "opwttask"));
        assertEquals(INVALID, state("x", "usertask1"));
    }

    private void rejected(Runnable request) {
        try {
            request.run();
            fail("Expected business rejection");
        } catch (BusinessException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    public void testReviewEndpointCannotTransferOrSubmit() {
        for (ApprovalState state : values()) {
            for (Integer code : new Integer[]{null, -1, 0, 3, 4, 7})
                rejected(() -> state.reviewAction(code));
        }
        rejected(() -> REVIEW.reviewAction(5));
        rejected(() -> EXECUTION.reviewAction(2));
        assertEquals(AppActionType.FINISH_INDEX, EXECUTION.reviewAction(5));
        assertEquals(AppActionType.APPROVE_INDEX, REVIEW.reviewAction(2));
    }

    public void testResubmitIntentMatchesReason() {
        assertEquals(2, REJECTED.resubmitCode());
        assertEquals(3, RETURNED.resubmitCode());
        assertEquals(AppActionType.REJECT_INDEX, REJECTED.reasonAction());
        assertEquals(AppActionType.RETURN_INDEX, RETURNED.reasonAction());
        rejected(() -> REVIEW.resubmitCode());
    }

    public void testStatusFollowsActualEngineReply() {
        WorkflowInfoDto next = new WorkflowInfoDto();
        rejected(() -> ApprovalWorkflow.displayStatus(AppActionType.APPROVE_INDEX, next));
        next.setTaskId("active");
        next.setAssignGroup("ITD");
        next.setAssignee("lead");
        next.setTask("usertask2");
        assertEquals(AppStatus.PROCESSING_INDEX, ApprovalWorkflow.displayStatus(AppActionType.REJECT_INDEX, next));
        next.setTask("usertask1");
        next.setAssignee("developer");
        assertEquals(AppStatus.RESET_INDEX, ApprovalWorkflow.displayStatus(AppActionType.REJECT_INDEX, next));
        assertEquals(AppStatus.RETURN_INDEX, ApprovalWorkflow.displayStatus(AppActionType.RETURN_INDEX, next));
        next.setCompleted(true);
        assertEquals(AppStatus.COMPLETE_INDEX, ApprovalWorkflow.displayStatus(AppActionType.APPROVE_INDEX, next));
    }

    public void testBatchCannotSkipRequiredReviewFields() {
        IBdapFormSecService sections = mock(IBdapFormSecService.class);
        IBdapFormQnService questions = mock(IBdapFormQnService.class);
        ApprovalForms forms = new ApprovalForms(sections, questions, null, null);
        BdapApp app = new BdapApp();
        app.getParams().put("formId", 1L);
        app.setAssignee("checker");
        app.setAssignGroup("ITD");
        app.setTask("usertask2");
        BdapFormSec section = new BdapFormSec();
        section.setId(12L);
        section.setPerms("checker:ITD:usertask2");
        BdapFormQn q = new BdapFormQn();
        q.setId(3L);
        q.setFormSecId(12L);
        q.setIsRequired("Y");
        when(sections.listBdapFormSecByFormId(1L)).thenReturn(Collections.singletonList(section));
        when(questions.listBdapFormQnByFormId(1L)).thenReturn(Collections.singletonList(q));
        ApprovalCommand batch = new ApprovalCommand(ApprovalCommand.Type.BATCH_APPROVE, null);
        ApprovalCommand single = new ApprovalCommand(ApprovalCommand.Type.REVIEW, null);
        single.formId = 1L;
        rejected(() -> forms.validate(batch, app, 1L, AppActionType.APPROVE_INDEX));
        rejected(() -> forms.validate(single, app, 1L, AppActionType.APPROVE_INDEX));
        single.answers.put("3", "ok");
        forms.validate(single, app, 1L, AppActionType.APPROVE_INDEX);
        q.setIsRequired("N");
        forms.validate(batch, app, 1L, AppActionType.APPROVE_INDEX);
    }
}
