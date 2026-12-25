package com.bocit.bdap.service;

import com.bocit.bdap.service.ApprovalResubmitPolicy.*;
import junit.framework.TestCase;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class ResubmitRereviewTest extends TestCase {
    private static final String HASH_V1 = ApprovalSnapshotService.sha256Hex("plan-v1-content".getBytes(StandardCharsets.UTF_8));
    private static final String HASH_V2_SAME_SIZE = ApprovalSnapshotService.sha256Hex("plan-v2-content".getBytes(StandardCharsets.UTF_8));
    private static final String HASH_V3 = ApprovalSnapshotService.sha256Hex("plan-v3-expanded-content".getBytes(StandardCharsets.UTF_8));
    private static final String LEGACY_PLACEHOLDER = ApprovalSnapshotService.sha256Hex("missing:/tmp/plan.txt:15".getBytes(StandardCharsets.UTF_8));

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
        ans.put("13", "初始备注");
        Map<String, List<AttachmentVersion>> att = new TreeMap<>();
        att.put("10", Collections.singletonList(AttachmentVersion.verified("plan.txt", 15L, HASH_V1)));
        return new ApprovedSnapshot(1, 1, ans, att);
    }

    public void testSupplementOnlyRoutesDirectToExecution() {
        Map<String, String> proposed = new TreeMap<>(baseSnapshot().answers);
        // Cosmetic CRLF and surrounding whitespace on critical field #1 should normalize cleanly;
        // clearing a SUPPLEMENT field (#13) must also remain DIRECT_EXECUTION.
        proposed.put("1", "  重启测试环境应用 \r\n");
        proposed.put("2", "补充说明：已确认回滚预案");
        proposed.put("13", "");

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

    public void testClearingCriticalFieldAndRestoringBothTriggerReReview() {
        Map<String, String> cleared = new TreeMap<>(baseSnapshot().answers);
        cleared.put("11", "   ");

        ResubmitDecision clearDecision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1, baseQuestions(), baseRules(), cleared, baseSnapshot().attachments);
        assertTrue(clearDecision.requiresReReview());
        assertEquals("2", clearDecision.engineCheck);
        assertEquals(Collections.singletonList("CRITICAL_FIELD_CLEARED:11"), clearDecision.reasons);

        // Once approved with empty field #11 in Snapshot #2, restoring the old value must trigger RE_REVIEW.
        Map<String, String> snap2Answers = new TreeMap<>(baseSnapshot().answers);
        snap2Answers.put("11", "");
        ApprovedSnapshot snap2 = new ApprovedSnapshot(2, 1, snap2Answers, baseSnapshot().attachments);

        Map<String, String> restored = new TreeMap<>(snap2Answers);
        restored.put("11", "只读权限");
        ResubmitDecision restoreDecision = ApprovalResubmitPolicy.evaluate(
                snap2, 1, baseQuestions(), baseRules(), restored, baseSnapshot().attachments);
        assertTrue(restoreDecision.requiresReReview());
        assertEquals(Integer.valueOf(2), restoreDecision.baselineSnapshotNo);
        assertEquals(Collections.singletonList("CRITICAL_FIELD_CHANGED:11"), restoreDecision.reasons);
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

    public void testAttachmentReplacementSameFilenameSameSizeDifferentContentTriggersReReview() {
        Map<String, List<AttachmentVersion>> sameSizeDiffContent = new TreeMap<>();
        sameSizeDiffContent.put("10", Collections.singletonList(
                AttachmentVersion.verified("plan.txt", 15L, HASH_V2_SAME_SIZE)));

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1, baseQuestions(), baseRules(), baseSnapshot().answers, sameSizeDiffContent);

        assertTrue(decision.requiresReReview());
        assertEquals("2", decision.engineCheck);
        assertEquals(Collections.singletonList("ATTACHMENT_CHANGED:10"), decision.reasons);

        // If explicitly configured as SUPPLEMENT attachment, change stays direct.
        Map<Long, FieldRule> supplementAttRules = baseRules();
        supplementAttRules.put(10L, new FieldRule(10L, ApprovalResubmitPolicy.IMPACT_SUPPLEMENT, "SUPPLEMENT_DOC"));
        ResubmitDecision direct = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1, baseQuestions(), supplementAttRules, baseSnapshot().answers, sameSizeDiffContent);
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
        changedAtt.put("10", Collections.singletonList(AttachmentVersion.verified("plan_v2.txt", 24L, HASH_V3)));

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

    public void testMissingCriticalAttachmentNeverTreatedAsUnchanged() {
        Map<String, List<AttachmentVersion>> liveMissing = new TreeMap<>();
        liveMissing.put("10", Collections.singletonList(AttachmentVersion.missing("plan.txt", 15L)));

        ResubmitDecision d1 = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1, baseQuestions(), baseRules(), baseSnapshot().answers, liveMissing);
        assertTrue(d1.requiresReReview());
        assertEquals(Collections.singletonList("ATTACHMENT_MISSING:10"), d1.reasons);

        // Even if a corrupted/unverified snapshot also says MISSING, two MISSING entries must NEVER match!
        ApprovedSnapshot badSnap = new ApprovedSnapshot(2, 1, baseSnapshot().answers, liveMissing);
        ResubmitDecision d2 = ApprovalResubmitPolicy.evaluate(
                badSnap, 1, baseQuestions(), baseRules(), baseSnapshot().answers, liveMissing);
        assertTrue(d2.requiresReReview());
        assertEquals(Arrays.asList("ATTACHMENT_MISSING:10", "SNAPSHOT_ATTACHMENT_UNVERIFIED:10"), d2.reasons);
    }

    public void testReadErrorCriticalAttachmentForcesReReview() {
        Map<String, List<AttachmentVersion>> liveErr = new TreeMap<>();
        liveErr.put("10", Collections.singletonList(AttachmentVersion.readError("plan.txt", 15L)));

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1, baseQuestions(), baseRules(), baseSnapshot().answers, liveErr);
        assertTrue(decision.requiresReReview());
        assertEquals(Collections.singletonList("ATTACHMENT_READ_ERROR:10"), decision.reasons);
    }

    public void testUnverifiedSnapshotBaselineCannotAuthorizeDirectExecution() {
        Map<String, List<AttachmentVersion>> unverifiedSnapAtt = new TreeMap<>();
        unverifiedSnapAtt.put("10", Collections.singletonList(AttachmentVersion.readError("plan.txt", 15L)));
        ApprovedSnapshot badSnap = new ApprovedSnapshot(1, 1, baseSnapshot().answers, unverifiedSnapAtt);

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                badSnap, 1, baseQuestions(), baseRules(), baseSnapshot().answers, baseSnapshot().attachments);
        assertTrue(decision.requiresReReview());
        assertEquals(Collections.singletonList("SNAPSHOT_ATTACHMENT_UNVERIFIED:10"), decision.reasons);
    }

    public void testLegacyUntaggedSnapshotCompatibilityAndPlaceholderRejection() {
        // Legacy snapshot (status == null) with real content hash + identical verified live file -> DIRECT_EXECUTION.
        Map<String, List<AttachmentVersion>> legacyRealAtt = new TreeMap<>();
        legacyRealAtt.put("10", Collections.singletonList(new AttachmentVersion("plan.txt", 15L, HASH_V1, null)));
        ApprovedSnapshot legacyRealSnap = new ApprovedSnapshot(1, 1, baseSnapshot().answers, legacyRealAtt);
        ResubmitDecision ok = ApprovalResubmitPolicy.evaluate(
                legacyRealSnap, 1, baseQuestions(), baseRules(), baseSnapshot().answers, baseSnapshot().attachments);
        assertFalse(ok.requiresReReview());
        assertEquals(Collections.singletonList("SUPPLEMENT_ONLY"), ok.reasons);

        // Legacy snapshot holding old "missing:..." placeholder hash:
        Map<String, List<AttachmentVersion>> legacyPlaceholderAtt = new TreeMap<>();
        legacyPlaceholderAtt.put("10", Collections.singletonList(new AttachmentVersion("plan.txt", 15L, LEGACY_PLACEHOLDER, null)));
        ApprovedSnapshot legacyPlaceholderSnap = new ApprovedSnapshot(2, 1, baseSnapshot().answers, legacyPlaceholderAtt);

        // (a) File still missing on disk -> live is MISSING -> ATTACHMENT_MISSING:10 (NEVER direct!).
        Map<String, List<AttachmentVersion>> liveMissing = new TreeMap<>();
        liveMissing.put("10", Collections.singletonList(AttachmentVersion.missing("plan.txt", 15L)));
        ResubmitDecision stillMissing = ApprovalResubmitPolicy.evaluate(
                legacyPlaceholderSnap, 1, baseQuestions(), baseRules(), baseSnapshot().answers, liveMissing);
        assertTrue(stillMissing.requiresReReview());
        assertEquals(Collections.singletonList("ATTACHMENT_MISSING:10"), stillMissing.reasons);

        // (b) File restored on disk -> real SHA-256 differs from placeholder -> ATTACHMENT_CHANGED:10 -> re-review writes verified snap!
        ResubmitDecision restored = ApprovalResubmitPolicy.evaluate(
                legacyPlaceholderSnap, 1, baseQuestions(), baseRules(), baseSnapshot().answers, baseSnapshot().attachments);
        assertTrue(restored.requiresReReview());
        assertEquals(Collections.singletonList("ATTACHMENT_CHANGED:10"), restored.reasons);
    }

    public void testFindUnverifiableCriticalAttachmentsBlocksMissingAndReadError() {
        assertTrue(ApprovalResubmitPolicy.findUnverifiableCriticalAttachments(
                baseQuestions(), baseRules(), baseSnapshot().attachments).isEmpty());

        Map<String, List<AttachmentVersion>> broken = new TreeMap<>();
        broken.put("10", Arrays.asList(
                AttachmentVersion.missing("plan.txt", 15L),
                AttachmentVersion.readError("extra.txt", 20L)));
        List<String> issues = ApprovalResubmitPolicy.findUnverifiableCriticalAttachments(
                baseQuestions(), baseRules(), broken);
        assertEquals(Arrays.asList("qn=10:MISSING:plan.txt", "qn=10:READ_ERROR:extra.txt"), issues);

        // Explicitly SUPPLEMENT upload does not block approval.
        Map<Long, FieldRule> suppRules = baseRules();
        suppRules.put(10L, new FieldRule(10L, ApprovalResubmitPolicy.IMPACT_SUPPLEMENT, "SUPPLEMENT_DOC"));
        assertTrue(ApprovalResubmitPolicy.findUnverifiableCriticalAttachments(
                baseQuestions(), suppRules, broken).isEmpty());
    }

    public void testInspectAttachmentRealDiskStates() throws Exception {
        Path tmpDir = Files.createTempDirectory("bocit-rereview-att-test-");
        try {
            Path file = tmpDir.resolve("plan.txt");
            byte[] payload = "plan-v1-content".getBytes(StandardCharsets.UTF_8);
            Files.write(file, payload);

            AttachmentVersion verified = ApprovalSnapshotService.inspectAttachment("plan.txt", file.toString(), 999L);
            assertTrue(verified.isVerified());
            assertEquals(ApprovalResubmitPolicy.ATTACHMENT_VERIFIED, verified.status);
            assertEquals(payload.length, verified.size);
            assertEquals(HASH_V1, verified.sha256);

            // Missing file -> MISSING with null sha256 (no placeholder digest!).
            Files.delete(file);
            AttachmentVersion missing = ApprovalSnapshotService.inspectAttachment("plan.txt", file.toString(), payload.length);
            assertFalse(missing.isVerified());
            assertEquals(ApprovalResubmitPolicy.ATTACHMENT_MISSING, missing.status);
            assertNull(missing.sha256);

            // Directory occupying file path -> READ_ERROR with null sha256.
            Files.createDirectory(file);
            AttachmentVersion readErr = ApprovalSnapshotService.inspectAttachment("plan.txt", file.toString(), payload.length);
            assertFalse(readErr.isVerified());
            assertEquals(ApprovalResubmitPolicy.ATTACHMENT_READ_ERROR, readErr.status);
            assertNull(readErr.sha256);

            // Empty file path -> MISSING.
            AttachmentVersion blank = ApprovalSnapshotService.inspectAttachment("plan.txt", "", 0L);
            assertFalse(blank.isVerified());
            assertEquals(ApprovalResubmitPolicy.ATTACHMENT_MISSING, blank.status);
            assertNull(blank.sha256);
        } finally {
            Files.deleteIfExists(tmpDir.resolve("plan.txt"));
            Files.deleteIfExists(tmpDir);
        }
    }

    public void testDefaultDisabledFeatureFlagBehavior() throws Exception {
        javax.sql.DataSource throwingDs = (javax.sql.DataSource) java.lang.reflect.Proxy.newProxyInstance(
                javax.sql.DataSource.class.getClassLoader(),
                new Class<?>[]{javax.sql.DataSource.class},
                (proxy, method, args) -> {
                    throw new AssertionError("DataSource must not be accessed when rereview is disabled: " + method.getName());
                });
        ApprovalSnapshotService svc = new ApprovalSnapshotService(throwingDs);
        assertFalse(svc.isEnabled());

        Map<String, Object> view = svc.auditView(1);
        assertEquals(Boolean.FALSE, view.get("enabled"));
        assertNull(view.get("latestSnapshot"));
        assertEquals(0, view.get("snapshotCount"));
        assertTrue(((List<?>) view.get("resubmitHistory")).isEmpty());

        ResubmitDecision dec = svc.evaluateReturnResubmit(null, null, null);
        assertFalse(dec.requiresReReview());
        assertEquals("3", dec.engineCheck);
        assertEquals(Collections.singletonList("REREVIEW_DISABLED"), dec.reasons);

        // Pre-approve verification and snapshot capture are safe no-ops when disabled.
        svc.verifyCriticalAttachmentsBeforeApprove(null, null);
        svc.captureApprovedSnapshot(null, 1L, "usertask2", "10", "req-1");
        svc.recordResubmitAudit("req-1", 1, null, "DIRECT_EXECUTION", "3", Collections.singletonList("REREVIEW_DISABLED"));
    }
}
