package com.bocit.bdap.service;

import com.bocit.bdap.service.ApprovalResubmitPolicy.*;
import junit.framework.TestCase;

import java.util.*;

public class ResubmitRereviewTest extends TestCase {

    private Map<Long, QuestionMeta> baseQuestions() {
        Map<Long, QuestionMeta> map = new LinkedHashMap<>();
        map.put(1L, new QuestionMeta(1L, "text", true));       // 申请事项 (SCOPE)
        map.put(2L, new QuestionMeta(2L, "textarea", true));   // 申请原因 (EXPLANATION)
        map.put(10L, new QuestionMeta(10L, "upload", false));  // 关键附件 (ATTACHMENT)
        map.put(11L, new QuestionMeta(11L, "text", false));    // 权限范围 (PERMISSION)
        map.put(12L, new QuestionMeta(12L, "text", false));    // 执行窗口 (EXEC_WINDOW)
        map.put(13L, new QuestionMeta(13L, "textarea", false));// 补充说明 (EXPLANATION)
        return map;
    }

    private Map<Long, FieldRule> baseRules() {
        Map<Long, FieldRule> rules = new HashMap<>();
        rules.put(1L, new FieldRule(1L, ApprovalResubmitPolicy.IMPACT_CRITICAL, "SCOPE"));
        rules.put(2L, new FieldRule(2L, ApprovalResubmitPolicy.IMPACT_SUPPLEMENT, "EXPLANATION"));
        rules.put(10L, new FieldRule(10L, ApprovalResubmitPolicy.IMPACT_CRITICAL, "ATTACHMENT"));
        rules.put(11L, new FieldRule(11L, ApprovalResubmitPolicy.IMPACT_CRITICAL, "PERMISSION"));
        rules.put(12L, new FieldRule(12L, ApprovalResubmitPolicy.IMPACT_CRITICAL, "EXEC_WINDOW"));
        rules.put(13L, new FieldRule(13L, ApprovalResubmitPolicy.IMPACT_SUPPLEMENT, "EXPLANATION"));
        return rules;
    }

    private ApprovedSnapshot baseSnapshot() {
        Map<String, String> ans = new TreeMap<>();
        ans.put("1", "重启测试环境应用");
        ans.put("2", "常规发布说明");
        ans.put("11", "只读权限");
        ans.put("12", "2026-12-26 02:00 ~ 04:00");
        Map<String, List<AttachmentVersion>> att = new TreeMap<>();
        att.put("10", Collections.singletonList(new AttachmentVersion("plan.txt", 128L, "aaa111")));
        return new ApprovedSnapshot(1, 1, ans, att);
    }

    public void testSupplementOnlyRoutesDirectToExecution() {
        Map<String, String> proposed = new TreeMap<>(baseSnapshot().answers);
        // Cosmetic CRLF and surrounding whitespace on critical field #1 should normalize cleanly.
        proposed.put("1", "  重启测试环境应用 \r\n");
        proposed.put("2", "补充说明：已确认回滚预案");
        proposed.put("13", "新增联系备注");

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1, baseQuestions(), baseRules(), proposed, baseSnapshot().attachments);

        assertFalse(decision.requiresReReview());
        assertEquals(ApprovalResubmitPolicy.ROUTE_DIRECT_EXECUTION, decision.routeDecision);
        assertEquals("3", decision.engineCheck);
        assertEquals(Integer.valueOf(1), decision.baselineSnapshotNo);
        assertEquals(Collections.singletonList("SUPPLEMENT_ONLY"), decision.reasons);
    }

    public void testCriticalFieldChangeTriggersReReview() {
        Map<String, String> proposed = new TreeMap<>(baseSnapshot().answers);
        proposed.put("11", "生产管理员读写权限");

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1, baseQuestions(), baseRules(), proposed, baseSnapshot().attachments);

        assertTrue(decision.requiresReReview());
        assertEquals(ApprovalResubmitPolicy.ROUTE_RE_REVIEW, decision.routeDecision);
        assertEquals("2", decision.engineCheck);
        assertEquals(Collections.singletonList("CRITICAL_FIELD_CHANGED:11"), decision.reasons);
    }

    public void testClearingCriticalFieldTriggersReReview() {
        Map<String, String> proposed = new TreeMap<>(baseSnapshot().answers);
        proposed.put("11", "   ");

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1, baseQuestions(), baseRules(), proposed, baseSnapshot().attachments);

        assertTrue(decision.requiresReReview());
        assertEquals("2", decision.engineCheck);
        assertEquals(Collections.singletonList("CRITICAL_FIELD_CLEARED:11"), decision.reasons);
    }

    public void testUnclassifiedFieldChangeFailsClosedIntoReReview() {
        Map<Long, QuestionMeta> questions = baseQuestions();
        questions.put(99L, new QuestionMeta(99L, "text", false));
        Map<String, String> proposed = new TreeMap<>(baseSnapshot().answers);
        proposed.put("99", "未分类新字段值");

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1, questions, baseRules(), proposed, baseSnapshot().attachments);

        assertTrue(decision.requiresReReview());
        assertEquals("2", decision.engineCheck);
        assertEquals(Collections.singletonList("UNCLASSIFIED_FIELD_CHANGED:99"), decision.reasons);
    }

    public void testAttachmentReplacementTriggersReReviewEvenWithSameFilename() {
        Map<String, List<AttachmentVersion>> changedAtt = new TreeMap<>();
        changedAtt.put("10", Arrays.asList(
                new AttachmentVersion("plan.txt", 128L, "aaa111"),
                new AttachmentVersion("plan.txt", 140L, "bbb222")));

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1, baseQuestions(), baseRules(), baseSnapshot().answers, changedAtt);

        assertTrue(decision.requiresReReview());
        assertEquals("2", decision.engineCheck);
        assertEquals(Collections.singletonList("ATTACHMENT_CHANGED:10"), decision.reasons);

        // If explicitly configured as SUPPLEMENT attachment, change stays direct.
        Map<Long, FieldRule> supplementAttRules = baseRules();
        supplementAttRules.put(10L, new FieldRule(10L, ApprovalResubmitPolicy.IMPACT_SUPPLEMENT, "SUPPLEMENT_DOC"));
        ResubmitDecision direct = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1, baseQuestions(), supplementAttRules, baseSnapshot().answers, changedAtt);
        assertFalse(direct.requiresReReview());
        assertEquals("3", direct.engineCheck);
    }

    public void testMissingSnapshotOnLegacyInstanceFailsClosedIntoReReview() {
        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                null, 1, baseQuestions(), baseRules(), baseSnapshot().answers, baseSnapshot().attachments);

        assertTrue(decision.requiresReReview());
        assertEquals("2", decision.engineCheck);
        assertNull(decision.baselineSnapshotNo);
        assertEquals(Collections.singletonList("MISSING_SNAPSHOT"), decision.reasons);
    }

    public void testFormVersionUpgradeTriggersReReviewEvenWithoutFieldChanges() {
        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 2, baseQuestions(), baseRules(), baseSnapshot().answers, baseSnapshot().attachments);

        assertTrue(decision.requiresReReview());
        assertEquals("2", decision.engineCheck);
        assertEquals(Collections.singletonList("FORM_VERSION_UPGRADED:1->2"), decision.reasons);
    }

    public void testMultipleChangesReportedDeterministically() {
        Map<String, String> proposed = new TreeMap<>(baseSnapshot().answers);
        proposed.put("1", "变更生产主库");
        proposed.put("11", "");
        Map<String, List<AttachmentVersion>> changedAtt = new TreeMap<>();
        changedAtt.put("10", Collections.singletonList(new AttachmentVersion("plan_v2.txt", 256L, "ccc333")));

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 2, baseQuestions(), baseRules(), proposed, changedAtt);

        assertTrue(decision.requiresReReview());
        assertEquals(Arrays.asList(
                "FORM_VERSION_UPGRADED:1->2",
                "CRITICAL_FIELD_CHANGED:1",
                "CRITICAL_FIELD_CLEARED:11",
                "ATTACHMENT_CHANGED:10"
        ), decision.reasons);
    }
}
