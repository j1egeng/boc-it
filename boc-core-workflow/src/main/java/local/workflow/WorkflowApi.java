package local.workflow;

import org.activiti.engine.*;
import org.activiti.engine.history.HistoricProcessInstance;
import org.activiti.engine.history.HistoricTaskInstance;
import org.activiti.engine.task.Task;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.util.StreamUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

@RestController
@RequestMapping("/workflow")
public class WorkflowApi {
    static final List<String> MODELS = Arrays.asList("it-COMMON","it-OPERATION","it-OPERATION-PLUS");
    private final ProcessEngine engine;
    private final TaskService tasks;
    private final RuntimeService runtime;
    private final String token;
    private final WorkflowJournal journal;

    public WorkflowApi(ProcessEngine engine, @Value("${BOCIT_WORKFLOW_TOKEN}") String token) {
        this.engine = engine;
        this.tasks = engine.getTaskService();
        this.runtime = engine.getRuntimeService();
        this.token = token;
        this.journal = new WorkflowJournal(engine);
        // Package only the three reviewed repository models. No arbitrary XML upload.
        for (String key : MODELS) {
            engine.getRepositoryService().createDeployment().name(key)
                .enableDuplicateFiltering().addClasspathResource("workflow/" + key + ".bpmn").deploy();
        }
    }

    public static class Request {
        public String deploymentId, executionId, taskId, actor, department, check, requestId, fingerprint;
        public List<String> roles = new ArrayList<>();
    }

    @GetMapping("/ready")
    public List<String> ready() { return MODELS; }

    @PostMapping("/{operation}")
    public Map<String,Object> post(@RequestHeader("X-Local-Workflow") String secret,
            @PathVariable String operation, @RequestBody Request input) throws IOException {
        if (!token.equals(secret)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        Object result;
        switch (operation) {
            case "startInstanceByKey":
                if (!MODELS.contains(input.deploymentId) || input.actor == null)
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                WorkflowJournal.Receipt start = journal.record(input, "START", () ->
                    runtime.startProcessInstanceByKey(input.deploymentId,
                        Collections.<String,Object>singletonMap("applicant", input.actor)).getId());
                result = status(start.instanceId, false);
                break;
            case "completeTask":
                if (input.executionId == null || input.taskId == null || input.check == null)
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                WorkflowJournal.Receipt done = journal.record(input, "COMPLETE", () -> {
                    advance(input);
                    return input.executionId;
                });
                result = applied(done);
                break;
            case "operationHistory":
                result = reconcile(input);
                break;
            case "searchInstanceStatus":
                result = status(input.executionId, false);
                break;
            case "history":
                result = history(input.executionId);
                break;
            default: throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        Map<String,Object> response = new LinkedHashMap<>();
        response.put("code", 200);
        response.put("data", result);
        return response;
    }

    private Map<String,Object> applied(WorkflowJournal.Receipt receipt) throws IOException {
        HistoricTaskInstance task = engine.getHistoryService().createHistoricTaskInstanceQuery()
                .processInstanceId(receipt.instanceId).taskId(receipt.taskId).singleResult();
        if (task == null || task.getEndTime() == null)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Receipt has no finished task");
        Map<String,Object> state = status(receipt.instanceId, true);
        state.put("operationState", "APPLIED");
        state.put("sourceTaskId", receipt.taskId);
        return state;
    }

    private Map<String,Object> reconcile(Request in) throws IOException {
        WorkflowJournal.Receipt done = journal.find(in, "COMPLETE");
        if (done != null) return applied(done);
        if (in.executionId == null) {
            if (!MODELS.contains(in.deploymentId)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            WorkflowJournal.Receipt start = journal.find(in, "START");
            if (start == null) return Collections.singletonMap("operationState", "NOT_STARTED");
            Map<String,Object> state = status(start.instanceId, false);
            if (!"usertask1".equals(state.get("task")))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Initial task changed");
            state.put("operationState", "STARTED");
            return state;
        }
        Map<String,Object> state = status(in.executionId, false);
        if (in.taskId == null || !in.taskId.equals(state.get("taskId")))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No matching receipt for changed task");
        state.put("operationState", "NOT_APPLIED");
        return state;
    }

    private String group(Task task) {
        return tasks.getIdentityLinksForTask(task.getId()).stream()
            .filter(link -> "candidate".equals(link.getType()) && link.getGroupId() != null)
            .map(link -> link.getGroupId()).findFirst().orElseThrow(IllegalStateException::new);
    }

    private void advance(Request in) {
        if (in.executionId == null || in.actor == null || in.check == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Task task = tasks.createTaskQuery().processInstanceId(in.executionId).singleResult();
        if (task == null || !task.getId().equals(in.taskId))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Task changed");
        boolean submit = "usertask1".equals(task.getTaskDefinitionKey());
        boolean execute = "opwttask".equals(task.getTaskDefinitionKey());
        boolean applicant = in.actor.equals(runtime.getVariable(in.executionId, "applicant"));
        if (submit != applicant || !group(task).equals(in.department)
                || (!submit && !in.roles.contains(task.getAssignee()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Actor does not match current task");
        }
        // The original UI sends 1 from the applicant's close action, 3 after
        // an operator requests additional information, and 2 for normal resubmission.
        if (submit && "1".equals(in.check)) {
            runtime.deleteProcessInstance(in.executionId, "Applicant closed request");
            return;
        }
        boolean approved = "2".equals(in.check);
        if (!approved && !(submit ? "3" : execute ? "6" : "1").equals(in.check))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unexpected action");
        if (submit && !approved && !Boolean.TRUE.equals(runtime.getVariable(in.executionId, "supplement")))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Supplement not requested");
        Map<String,Object> vars = new HashMap<>();
        vars.put("Participant", Collections.singletonMap("check", approved));
        vars.put("supplement", execute && !approved);
        tasks.complete(task.getId(), vars);
    }

    private Map<String,Object> status(String id, boolean diagram) throws IOException {
        if (id == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        HistoricProcessInstance proc = engine.getHistoryService().createHistoricProcessInstanceQuery()
            .processInstanceId(id).singleResult();
        if (proc == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Task next = tasks.createTaskQuery().processInstanceId(id).singleResult();
        Map<String,Object> state = new LinkedHashMap<>();
        state.put("executionId", id);
        state.put("processInstanceId", id);
        state.put("completed", proc.getEndTime() != null);
        if (next != null) {
            state.put("taskId", next.getId());
            state.put("task", next.getTaskDefinitionKey());
            state.put("assignee", next.getAssignee());
            state.put("assignGroup", group(next));
        }
        if (diagram) {
            List<String> active = next == null ? Collections.emptyList() :
                Collections.singletonList(next.getTaskDefinitionKey());
            try (InputStream png = engine.getProcessEngineConfiguration().getProcessDiagramGenerator()
                    .generateDiagram(engine.getRepositoryService().getBpmnModel(proc.getProcessDefinitionId()),
                        "png", active, Collections.emptyList(), 1.0)) {
                state.put("diagramBytes", StreamUtils.copyToByteArray(png));
            }
        }
        return state;
    }

    private List<Map<String,Object>> history(String id) {
        if (id == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        List<Map<String,Object>> rows = new ArrayList<>();
        for (HistoricTaskInstance t : engine.getHistoryService().createHistoricTaskInstanceQuery()
                .processInstanceId(id).orderByHistoricTaskInstanceStartTime().asc().list()) {
            Map<String,Object> row = new LinkedHashMap<>();
            row.put("taskId", t.getId());
            row.put("task", t.getTaskDefinitionKey());
            row.put("role", t.getAssignee());
            row.put("started", t.getStartTime());
            row.put("ended", t.getEndTime());
            rows.add(row);
        }
        return rows;
    }
}
