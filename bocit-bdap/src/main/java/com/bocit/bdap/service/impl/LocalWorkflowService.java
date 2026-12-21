package com.bocit.bdap.service.impl;

import com.bocit.bdap.constants.FilePathConstants;
import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

/** Only the local profile uses this adapter. Recovery uses the actor captured by the authenticated business service. */
@Service
@Profile("local")
@Primary
public class LocalWorkflowService extends BdapWorkflowServiceImpl {
    private final RestTemplate http;
    private final String endpoint;
    private final HttpHeaders headers = new HttpHeaders();

    public LocalWorkflowService(@Value("${BOCIT_WORKFLOW_TOKEN}") String token,
            @Value("${bocit.workflow.port:18083}") int port,
            @Value("${bocit.workflow.timeout:15000}") int timeout) {
        endpoint = "http://127.0.0.1:" + port + "/boc-core/workflow/";
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(timeout);
        http = new RestTemplate(factory);
        headers.set("X-Local-Workflow", token);
    }

    public static class Reply {
        public int code;
        public WorkflowInfoDto data;
    }

    private WorkflowInfoDto call(String action, WorkflowInfoDto request) {
        Map<String,Object> body = new HashMap<>();
        body.put("actor", request.getActor());
        body.put("department", request.getDepartment());
        body.put("roles", request.getRoles());
        body.put("requestId", request.getRequestId());
        body.put("fingerprint", request.getFingerprint());
        body.put("deploymentId", request.getDeploymentId());
        body.put("executionId", request.getExecutionId());
        body.put("taskId", request.getTaskId());
        body.put("check", request.getCheck());
        Reply reply = http.postForObject(endpoint + action,
            new HttpEntity<>(body, headers), Reply.class);
        if (reply == null || reply.code != 200 || reply.data == null)
            throw new IllegalStateException("Invalid local workflow response");
        return reply.data;
    }

    @Override
    public WorkflowInfoDto startWorkflow(WorkflowInfoDto request) {
        return call("startInstanceByKey", request);
    }

    @Override
    public WorkflowInfoDto completeTask(WorkflowInfoDto request) {
        return saveDiagram(call("completeTask", request));
    }

    @Override
    public WorkflowInfoDto operationHistory(WorkflowInfoDto request) {
        WorkflowInfoDto state = call("operationHistory", request);
        return "APPLIED".equals(state.getOperationState()) ? saveDiagram(state) : state;
    }

    private WorkflowInfoDto saveDiagram(WorkflowInfoDto result) {
        try {
            Files.write(Paths.get(FilePathConstants.outputPath, result.getExecutionId() + ".png"),
                result.getDiagramBytes());
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return result;
    }

    @Override
    public WorkflowInfoDto searchInstanceStatus(WorkflowInfoDto request) {
        return call("searchInstanceStatus", request);
    }
}
