package com.bocit.bdap.controller;

import com.bocit.bdap.service.ApprovalRecoveryWorker;
import com.bocit.bdap.service.RecoveryMetrics;
import com.bocit.bdap.service.RecoveryStore;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.exception.BusinessException;
import com.bocit.framework.util.ShiroUtils;
import com.bocit.system.domain.SysUser;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@Profile("local")
@RequiredArgsConstructor
@RequestMapping("/bdap/bdapApp/recovery")
public class ApprovalRecoveryController {
    private final RecoveryStore store;
    private final RecoveryMetrics metrics;
    private final ObjectProvider<ApprovalRecoveryWorker> worker;

    @GetMapping("/metrics")
    public AjaxResult metrics() {
        requireAdmin();
        ApprovalRecoveryWorker w = worker.getIfAvailable();
        return AjaxResult.success(w != null ? w.metricsSnapshot()
                : metrics.snapshot(0, 0, 0, 0, 0, store.oldestDueWaitMs()));
    }

    @GetMapping("/{id}")
    public AjaxResult status(@PathVariable("id") String id) {
        SysUser user = ShiroUtils.getSysUser();
        Map<String,Object> row = store.status(id);
        if (row == null || (!user.isAdmin() && user.getUserId().longValue() != ((Number)row.get("actor_id")).longValue()))
            return AjaxResult.error("操作不存在或不可见");
        return AjaxResult.success(row);
    }

    @GetMapping("/manual")
    public AjaxResult manual() {
        requireAdmin();
        return AjaxResult.success(store.manual());
    }

    @PostMapping("/{id}/retry")
    public AjaxResult retry(@PathVariable("id") String id) {
        requireAdmin();
        store.requeue(id);
        return AjaxResult.success("已重新排队，将先核对原任务历史");
    }

    private void requireAdmin() {
        if (!ShiroUtils.getSysUser().isAdmin()) throw new BusinessException("仅管理员可处理异常操作");
    }
}
