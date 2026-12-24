package com.bocit.bdap.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Local test-only barrier between remote verification and the short write transaction.
 * Not instantiated unless profile=local and JVM property bocit.approval.test-barrier-port is set.
 */
@Component
@Profile("local")
@ConditionalOnProperty(name = "bocit.approval.test-barrier-port")
class LocalOwnershipBarrier implements OwnershipTestHook {
    private final RestTemplate http;
    private final String url;
    private final HttpHeaders headers = new HttpHeaders();

    LocalOwnershipBarrier(
            @Value("${bocit.approval.test-barrier-port}") int port,
            @Value("${BOCIT_WORKFLOW_TOKEN:}") String token) {
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Invalid local test barrier port: " + port);
        }
        this.url = "http://127.0.0.1:" + port + "/barrier/after-verify";
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(20000);
        this.http = new RestTemplate(factory);
        this.headers.set("X-Local-Workflow", token);
    }

    @Override
    public void afterVerifyBeforeCommit(ApprovalCommand cmd, OwnershipSnapshot snapshot) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requestId", cmd.snapshot.requestId);
        body.put("appId", snapshot.appId);
        body.put("action", snapshot.type.name());
        body.put("executionId", snapshot.executionId);
        body.put("taskId", snapshot.taskId);
        body.put("version", snapshot.version);
        http.postForObject(url, new HttpEntity<>(body, headers), String.class);
    }
}
