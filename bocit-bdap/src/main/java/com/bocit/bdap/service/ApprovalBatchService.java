package com.bocit.bdap.service;

import com.bocit.common.exception.BusinessException;
import com.bocit.common.core.domain.AjaxResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;

import static com.bocit.bdap.service.ApprovalAccess.require;
import static com.bocit.bdap.service.ApprovalCommand.Type.*;

/** Deliberately not transactional. Each execute call crosses the single-item transaction proxy. */
@Service
@RequiredArgsConstructor
public class ApprovalBatchService {
    private final ApprovalService approvals;

    public AjaxResult execute(List<ApprovalCommand.Snapshot> items, ApprovalCommand.Type type)
            throws Exception {
        require(type == CLAIM || type == BATCH_APPROVE, "不支持的批量动作");
        require(items != null && !items.isEmpty() && items.size() <= 100, "请选择 1 至 100 条申请");
        Set<Integer> ids = new HashSet<>();
        Set<String> requests = new HashSet<>();
        for (ApprovalCommand.Snapshot item : items) {
            require(item != null && item.appId != null && item.requestId != null
                    && ids.add(item.appId) && requests.add(item.requestId), "批次中存在重复或无效的申请或操作号");
        }
        List<Map<String,Object>> results = new ArrayList<>();
        Map<Integer,String> failures = new LinkedHashMap<>();
        for (ApprovalCommand.Snapshot item : items) {
            ApprovalCommand cmd = new ApprovalCommand(type, item);
            if (type == BATCH_APPROVE) cmd.action = 2;
            Map<String,Object> result = new LinkedHashMap<>();
            result.put("appId", item.appId);
            result.put("requestId", item.requestId);
            results.add(result);
            try {
                approvals.execute(cmd);
                result.put("state", "DONE");
            } catch (BusinessException e) {
                failures.put(item.appId, e.getMessage());
                result.put("state", e instanceof PendingApprovalException
                        ? ((PendingApprovalException)e).state : "REJECTED");
                result.put("message", e.getMessage());
            } catch (Exception ex) {
                failures.put(item.appId, "结果待核对，请保留原操作号");
                result.put("state", "UNKNOWN");
            }
        }
        AjaxResult response = failures.isEmpty() ? AjaxResult.success()
                : AjaxResult.error("以下申请需核对 " + failures, failures);
        response.put("items", results);
        return response;
    }
}
