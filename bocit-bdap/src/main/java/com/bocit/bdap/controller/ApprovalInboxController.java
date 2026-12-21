package com.bocit.bdap.controller;

import com.bocit.bdap.service.ApprovalAccess;
import com.bocit.bdap.service.ApprovalInbox;
import com.bocit.bdap.service.ApprovalReminder;
import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("local")
@RequiredArgsConstructor
@RequestMapping("/bdap/bdapApp/inbox")
public class ApprovalInboxController {
    private final ApprovalAccess access;
    private final ApprovalInbox inbox;
    private final ApprovalReminder reminder;

    @GetMapping
    public AjaxResult list(@RequestParam(defaultValue = "1", name = "page") int page) {
        if (page < 1) return AjaxResult.error("页码无效");
        return AjaxResult.success(inbox.list(access.actor().getUserId(), page));
    }

    @PostMapping("/{id}/read")
    public AjaxResult read(@PathVariable("id") long id) {
        return inbox.read(access.actor().getUserId(), id) == 1
                ? AjaxResult.success() : AjaxResult.error("通知已失效或不可见");
    }

    @GetMapping("/failed")
    public AjaxResult failed() {
        requireAdmin();
        return AjaxResult.success(reminder.failed());
    }

    @PostMapping("/{id}/retry")
    public AjaxResult retry(@PathVariable("id") long id) {
        requireAdmin();
        return reminder.retry(id) ? AjaxResult.success() : AjaxResult.error("催办已失效或无需重试");
    }

    private void requireAdmin() {
        if (!access.actor().isAdmin()) throw new BusinessException("仅管理员可重试催办");
    }
}
