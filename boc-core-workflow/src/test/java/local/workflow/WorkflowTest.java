package local.workflow;

import org.activiti.engine.ProcessEngine;
import org.activiti.engine.ProcessEngineConfiguration;
import org.junit.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.Assert.*;

public class WorkflowTest {
    private static ProcessEngine engine;
    private static WorkflowApi api;
    private final WorkflowApi.Request req = new WorkflowApi.Request();

    @BeforeClass
    public static void setUp() {
        engine = ProcessEngineConfiguration.createStandaloneInMemProcessEngineConfiguration()
                .setHistory("audit").setAsyncExecutorActivate(false).buildProcessEngine();
        api = new WorkflowApi(engine, "test");
    }

    @AfterClass
    public static void close() { if (engine != null) engine.close(); }

    @SuppressWarnings("unchecked")
    private Map<String,Object> call(String op) throws Exception {
        return (Map<String,Object>) api.post("test", op, req).get("data");
    }

    private void start(String key) throws Exception {
        req.actor = "maker";
        req.department = "ITD";
        req.deploymentId = key;
        Map<String,Object> first = call("startInstanceByKey");
        req.taskId = (String) first.get("taskId");
        req.executionId = (String) first.get("processInstanceId");
        assertEquals("usertask1", first.get("task"));
    }

    private void act(String actor,String action,String expectedRole) throws Exception {
        req.actor = actor;
        req.roles = Collections.singletonList(actor);
        req.check = action;
        Map<String,Object> reply = call("completeTask");
        req.taskId = (String) reply.get("taskId");
        assertTrue(((byte[])reply.get("diagramBytes")).length > 100);
        Map<String,Object> state = call("searchInstanceStatus");
        assertEquals(expectedRole, state.get("assignee"));
        assertEquals(expectedRole == null, state.get("completed"));
    }

    @Test public void commonRejectAndResume() throws Exception {
        start("it-COMMON");
        act("maker","2","checker");
        act("checker","1","developer");
        act("maker","2","checker");
        act("checker","2",null);
        assertEquals(4, ((List<?>)api.post("test","history",req).get("data")).size());
    }

    @Test public void previousTaskCannotAdvanceRepeatedNode() throws Exception {
        start("it-OPERATION-PLUS");
        act("maker","2","lead");
        String old = req.taskId;
        act("lead","2","checker");
        act("checker","1","lead");
        String current = req.taskId;
        assertNotEquals(old, current);
        req.taskId = old;
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> act("lead","2","checker"));
        assertEquals(409, ex.getStatus().value());
        assertEquals(current, call("searchInstanceStatus").get("taskId"));
    }

    @Test public void managerReturnsToLead() throws Exception {
        start("it-OPERATION-PLUS");
        act("maker","2","lead");
        act("lead","2","checker");
        act("checker","1","lead");
        act("lead","2","checker");
        act("checker","2","opwt_maker");
        act("opwt_maker","2",null);
    }

    @Test public void supplementAfterExecutionReturn() throws Exception {
        start("it-OPERATION");
        act("maker","2","checker");
        act("checker","2","opwt_maker");
        act("opwt_maker","6","developer");
        act("maker","3","opwt_maker");
        act("opwt_maker","2",null);
    }

    @Test public void onlyAssignedRoleMayAdvance() throws Exception {
        start("it-COMMON");
        act("maker","2","checker");
        assertThrows(ResponseStatusException.class, () -> act("lead","2",null));
        assertEquals("checker",call("searchInstanceStatus").get("assignee"));
        act("checker","1","developer");
        act("maker","1",null);
    }

    @Test public void ordinaryRejectCannotSkipReview() throws Exception {
        start("it-OPERATION-PLUS");
        act("maker","2","lead");
        act("lead","1","developer");
        assertThrows(ResponseStatusException.class, () -> act("maker","3","opwt_maker"));
        act("maker","2","lead");
    }
}
