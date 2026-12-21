package com.bocit.bdap.service;

import com.bocit.bdap.entity.dto.WorkflowInfoDto;
import com.bocit.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;

import java.util.Map;

import static com.bocit.bdap.service.ApprovalAccess.require;

@Service
@RequiredArgsConstructor
public class ApprovalService {
    private static final Logger LOG = LoggerFactory.getLogger(ApprovalService.class);
    private final ApprovalTransactions transactions;
    private final ApprovalWorkflow workflow;
    private final RecoveryStore recovery;

    public Integer execute(ApprovalCommand cmd) throws Exception {
        Integer result = transactions.prepare(cmd);
        if (result != null) return result;
        String id = cmd.snapshot.requestId;
        attempt(id);
        // A duplicate request can arrive while another thread is finishing the original.
        for (int i = 0; i < 80; i++) {
            Map<String,Object> status = recovery.status(id);
            String state = (String) status.get("state");
            if ("DONE".equals(state)) return ((Number) status.get("app_id")).intValue();
            if ("MANUAL".equals(state)) throw new PendingApprovalException("MANUAL", id, "操作需人工核对，操作号 ");
            if (!"RUNNING".equals(state)) break;
            Thread.sleep(50);
        }
        throw new PendingApprovalException("PENDING", id, "操作已受理，正在对账，请勿重新发起。操作号 ");
    }

    void attempt(String id) {
        int attempt = recovery.acquire(id);
        if (attempt == 0) return;
        String stage = "LOAD";
        try {
            ApprovalIntent intent = recovery.load(id, attempt);
            require(id.equals(intent.request.getRequestId()) && id.equals(intent.command.snapshot.requestId)
                    && intent.request.getFingerprint().equals(intent.command.fingerprint(intent.actorId)),
                    "操作内容不匹配");
            stage = "ENGINE";
            WorkflowInfoDto receipt = workflow.deliver(intent, attempt);
            stage = "LOCAL_COMMIT";
            transactions.commit(intent, attempt, receipt);
        } catch (Exception ex) {
            boolean permanent = ex instanceof BusinessException || ex instanceof HttpClientErrorException;
            String reason = stage + (ex instanceof HttpClientErrorException
                    ? "_" + ((HttpClientErrorException) ex).getRawStatusCode() : "");
            LOG.warn("Approval request {} attempt {} failed at {} ({})",
                    id, attempt, reason, ex.getClass().getSimpleName());
            recovery.failed(id, attempt, reason, permanent);
        }
    }
}
