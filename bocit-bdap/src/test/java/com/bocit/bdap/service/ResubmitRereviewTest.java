package com.bocit.bdap.service;

import com.bocit.bdap.Enums.AppActionType;
import com.bocit.bdap.domain.BdapApp;
import com.bocit.bdap.domain.BdapBusiness;
import com.bocit.bdap.domain.BdapFormQn;
import com.bocit.bdap.domain.BdapFormSec;
import com.bocit.bdap.service.ApprovalResubmitPolicy.*;
import com.bocit.common.exception.BusinessException;
import junit.framework.TestCase;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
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
        return new ApprovedSnapshot(1, 1L, 1, ans, att);
    }

    public void testSupplementOnlyRoutesDirectToExecution() {
        Map<String, String> proposed = new TreeMap<>(baseSnapshot().answers);
        proposed.put("1", "  重启测试环境应用 \r\n");
        proposed.put("2", "补充说明：已确认回滚预案");
        proposed.put("13", "");

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1L, 1, baseQuestions(), baseRules(), proposed, baseSnapshot().attachments);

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
                baseSnapshot(), 1L, 1, baseQuestions(), baseRules(), proposed, baseSnapshot().attachments);

        assertTrue(decision.requiresReReview());
        assertEquals(ApprovalResubmitPolicy.ROUTE_RE_REVIEW, decision.routeDecision);
        assertEquals("2", decision.engineCheck);
        assertEquals(Collections.singletonList("CRITICAL_FIELD_CHANGED:11"), decision.reasons);
    }

    public void testClearingCriticalFieldAndRestoringBothTriggerReReview() {
        Map<String, String> cleared = new TreeMap<>(baseSnapshot().answers);
        cleared.put("11", "   ");

        ResubmitDecision clearDecision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1L, 1, baseQuestions(), baseRules(), cleared, baseSnapshot().attachments);
        assertTrue(clearDecision.requiresReReview());
        assertEquals("2", clearDecision.engineCheck);
        assertEquals(Collections.singletonList("CRITICAL_FIELD_CLEARED:11"), clearDecision.reasons);

        Map<String, String> snap2Answers = new TreeMap<>(baseSnapshot().answers);
        snap2Answers.put("11", "");
        ApprovedSnapshot snap2 = new ApprovedSnapshot(2, 1L, 1, snap2Answers, baseSnapshot().attachments);

        Map<String, String> restored = new TreeMap<>(snap2Answers);
        restored.put("11", "只读权限");
        ResubmitDecision restoreDecision = ApprovalResubmitPolicy.evaluate(
                snap2, 1L, 1, baseQuestions(), baseRules(), restored, baseSnapshot().attachments);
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
                baseSnapshot(), 1L, 1, questions, baseRules(), proposed, baseSnapshot().attachments);

        assertTrue(decision.requiresReReview());
        assertEquals("2", decision.engineCheck);
        assertEquals(Collections.singletonList("UNCLASSIFIED_FIELD_CHANGED:99"), decision.reasons);
    }

    public void testAttachmentReplacementSameFilenameSameSizeDifferentContentTriggersReReview() {
        Map<String, List<AttachmentVersion>> sameSizeDiffContent = new TreeMap<>();
        sameSizeDiffContent.put("10", Collections.singletonList(
                AttachmentVersion.verified("plan.txt", 15L, HASH_V2_SAME_SIZE)));

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1L, 1, baseQuestions(), baseRules(), baseSnapshot().answers, sameSizeDiffContent);

        assertTrue(decision.requiresReReview());
        assertEquals("2", decision.engineCheck);
        assertEquals(Collections.singletonList("ATTACHMENT_CHANGED:10"), decision.reasons);

        Map<Long, FieldRule> supplementAttRules = baseRules();
        supplementAttRules.put(10L, new FieldRule(10L, ApprovalResubmitPolicy.IMPACT_SUPPLEMENT, "SUPPLEMENT_DOC"));
        ResubmitDecision direct = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1L, 1, baseQuestions(), supplementAttRules, baseSnapshot().answers, sameSizeDiffContent);
        assertFalse(direct.requiresReReview());
        assertEquals("3", direct.engineCheck);
    }

    public void testMissingSnapshotOnLegacyInstanceFailsClosedIntoReReview() {
        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                null, 1L, 1, baseQuestions(), baseRules(), baseSnapshot().answers, baseSnapshot().attachments);

        assertTrue(decision.requiresReReview());
        assertEquals("2", decision.engineCheck);
        assertNull(decision.baselineSnapshotNo);
        assertEquals(Collections.singletonList("MISSING_SNAPSHOT"), decision.reasons);
    }

    public void testFormVersionUpgradeTriggersReReviewEvenWithoutFieldChanges() {
        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1L, 2, baseQuestions(), baseRules(), baseSnapshot().answers, baseSnapshot().attachments);

        assertTrue(decision.requiresReReview());
        assertEquals("2", decision.engineCheck);
        assertEquals(Collections.singletonList("FORM_VERSION_UPGRADED:1->2"), decision.reasons);
    }

    public void testFormIdMismatchFailsClosedIntoReReview() {
        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 2L, 1, baseQuestions(), baseRules(), baseSnapshot().answers, baseSnapshot().attachments);

        assertTrue(decision.requiresReReview());
        assertEquals("2", decision.engineCheck);
        assertEquals(Collections.singletonList("FORM_CHANGED:1->2"), decision.reasons);
    }

    public void testMultipleChangesReportedDeterministically() {
        Map<String, String> proposed = new TreeMap<>(baseSnapshot().answers);
        proposed.put("1", "变更生产主库");
        proposed.put("11", "");
        Map<String, List<AttachmentVersion>> changedAtt = new TreeMap<>();
        changedAtt.put("10", Collections.singletonList(AttachmentVersion.verified("plan_v2.txt", 24L, HASH_V3)));

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 2L, 2, baseQuestions(), baseRules(), proposed, changedAtt);

        assertTrue(decision.requiresReReview());
        assertEquals(Arrays.asList(
                "FORM_CHANGED:1->2",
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
                baseSnapshot(), 1L, 1, baseQuestions(), baseRules(), baseSnapshot().answers, liveMissing);
        assertTrue(d1.requiresReReview());
        assertEquals(Collections.singletonList("ATTACHMENT_MISSING:10"), d1.reasons);

        ApprovedSnapshot badSnap = new ApprovedSnapshot(2, 1L, 1, baseSnapshot().answers, liveMissing);
        ResubmitDecision d2 = ApprovalResubmitPolicy.evaluate(
                badSnap, 1L, 1, baseQuestions(), baseRules(), baseSnapshot().answers, liveMissing);
        assertTrue(d2.requiresReReview());
        assertEquals(Arrays.asList("ATTACHMENT_MISSING:10", "SNAPSHOT_ATTACHMENT_UNVERIFIED:10"), d2.reasons);
    }

    public void testReadErrorCriticalAttachmentForcesReReview() {
        Map<String, List<AttachmentVersion>> liveErr = new TreeMap<>();
        liveErr.put("10", Collections.singletonList(AttachmentVersion.readError("plan.txt", 15L)));

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                baseSnapshot(), 1L, 1, baseQuestions(), baseRules(), baseSnapshot().answers, liveErr);
        assertTrue(decision.requiresReReview());
        assertEquals(Collections.singletonList("ATTACHMENT_READ_ERROR:10"), decision.reasons);
    }

    public void testUnverifiedSnapshotBaselineCannotAuthorizeDirectExecution() {
        Map<String, List<AttachmentVersion>> unverifiedSnapAtt = new TreeMap<>();
        unverifiedSnapAtt.put("10", Collections.singletonList(AttachmentVersion.readError("plan.txt", 15L)));
        ApprovedSnapshot badSnap = new ApprovedSnapshot(1, 1L, 1, baseSnapshot().answers, unverifiedSnapAtt);

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                badSnap, 1L, 1, baseQuestions(), baseRules(), baseSnapshot().answers, baseSnapshot().attachments);
        assertTrue(decision.requiresReReview());
        assertEquals(Collections.singletonList("SNAPSHOT_ATTACHMENT_UNVERIFIED:10"), decision.reasons);
    }

    public void testLegacyUntaggedSnapshotCompatibilityAndPlaceholderRejection() {
        Map<String, List<AttachmentVersion>> legacyRealAtt = new TreeMap<>();
        legacyRealAtt.put("10", Collections.singletonList(new AttachmentVersion("plan.txt", 15L, HASH_V1, null)));
        ApprovedSnapshot legacyRealSnap = new ApprovedSnapshot(1, 1L, 1, baseSnapshot().answers, legacyRealAtt);
        ResubmitDecision ok = ApprovalResubmitPolicy.evaluate(
                legacyRealSnap, 1L, 1, baseQuestions(), baseRules(), baseSnapshot().answers, baseSnapshot().attachments);
        assertFalse(ok.requiresReReview());
        assertEquals(Collections.singletonList("SUPPLEMENT_ONLY"), ok.reasons);

        Map<String, List<AttachmentVersion>> legacyPlaceholderAtt = new TreeMap<>();
        legacyPlaceholderAtt.put("10", Collections.singletonList(new AttachmentVersion("plan.txt", 15L, LEGACY_PLACEHOLDER, null)));
        ApprovedSnapshot legacyPlaceholderSnap = new ApprovedSnapshot(2, 1L, 1, baseSnapshot().answers, legacyPlaceholderAtt);

        Map<String, List<AttachmentVersion>> liveMissing = new TreeMap<>();
        liveMissing.put("10", Collections.singletonList(AttachmentVersion.missing("plan.txt", 15L)));
        ResubmitDecision stillMissing = ApprovalResubmitPolicy.evaluate(
                legacyPlaceholderSnap, 1L, 1, baseQuestions(), baseRules(), baseSnapshot().answers, liveMissing);
        assertTrue(stillMissing.requiresReReview());
        assertEquals(Collections.singletonList("ATTACHMENT_MISSING:10"), stillMissing.reasons);

        ResubmitDecision restored = ApprovalResubmitPolicy.evaluate(
                legacyPlaceholderSnap, 1L, 1, baseQuestions(), baseRules(), baseSnapshot().answers, baseSnapshot().attachments);
        assertTrue(restored.requiresReReview());
        assertEquals(Collections.singletonList("ATTACHMENT_CHANGED:10"), restored.reasons);
    }

    public void testLegacyMultiEntrySnapshotFailsClosedAgainstSingleActiveAttachment() {
        Map<String, List<AttachmentVersion>> legacyMulti = new TreeMap<>();
        legacyMulti.put("10", Arrays.asList(
                AttachmentVersion.verified("plan.txt", 15L, HASH_V1),
                AttachmentVersion.verified("plan.txt", 15L, HASH_V2_SAME_SIZE)));
        ApprovedSnapshot oldSnap = new ApprovedSnapshot(2, 1L, 1, baseSnapshot().answers, legacyMulti);

        Map<String, List<AttachmentVersion>> activeOnly = new TreeMap<>();
        activeOnly.put("10", Collections.singletonList(AttachmentVersion.verified("plan.txt", 15L, HASH_V2_SAME_SIZE)));

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                oldSnap, 1L, 1, baseQuestions(), baseRules(), baseSnapshot().answers, activeOnly);
        assertTrue(decision.requiresReReview());
        assertEquals(Collections.singletonList("ATTACHMENT_CHANGED:10"), decision.reasons);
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

            Files.delete(file);
            AttachmentVersion missing = ApprovalSnapshotService.inspectAttachment("plan.txt", file.toString(), payload.length);
            assertFalse(missing.isVerified());
            assertEquals(ApprovalResubmitPolicy.ATTACHMENT_MISSING, missing.status);
            assertNull(missing.sha256);

            Files.createDirectory(file);
            AttachmentVersion readErr = ApprovalSnapshotService.inspectAttachment("plan.txt", file.toString(), payload.length);
            assertFalse(readErr.isVerified());
            assertEquals(ApprovalResubmitPolicy.ATTACHMENT_READ_ERROR, readErr.status);
            assertNull(readErr.sha256);

            AttachmentVersion blank = ApprovalSnapshotService.inspectAttachment("plan.txt", "", 0L);
            assertFalse(blank.isVerified());
            assertEquals(ApprovalResubmitPolicy.ATTACHMENT_MISSING, blank.status);
            assertNull(blank.sha256);
        } finally {
            Files.deleteIfExists(tmpDir.resolve("plan.txt"));
            Files.deleteIfExists(tmpDir);
        }
    }

    public void testStreamingInspectAttachmentMultiChunkFile() throws Exception {
        Path tmpDir = Files.createTempDirectory("bocit-rereview-stream-test-");
        Path bigFile = tmpDir.resolve("multi-chunk.bin");
        try {
            // 40 KB (> 5x 8KB stream buffer) deterministic payload
            byte[] payload = new byte[40 * 1024 + 137];
            for (int i = 0; i < payload.length; i++) {
                payload[i] = (byte) ((i * 31 + 7) & 0xff);
            }
            Files.write(bigFile, payload);

            String expectedHash = ApprovalSnapshotService.sha256Hex(payload);
            AttachmentVersion ver = ApprovalSnapshotService.inspectAttachment("multi-chunk.bin", bigFile.toString(), 1L);
            assertTrue(ver.isVerified());
            assertEquals(ApprovalResubmitPolicy.ATTACHMENT_VERIFIED, ver.status);
            assertEquals(payload.length, ver.size);
            assertEquals(expectedHash, ver.sha256);
        } finally {
            Files.deleteIfExists(bigFile);
            Files.deleteIfExists(tmpDir);
        }
    }

    public void testApplicableWorkflowScopeExcludesCommon() {
        assertTrue(ApprovalSnapshotService.isApplicableWorkflow("it-OPERATION"));
        assertTrue(ApprovalSnapshotService.isApplicableWorkflow("it-OPERATION-PLUS"));
        assertFalse(ApprovalSnapshotService.isApplicableWorkflow("it-COMMON"));
        assertFalse(ApprovalSnapshotService.isApplicableWorkflow(null));
        assertFalse(ApprovalSnapshotService.isApplicableWorkflow(""));

        DataSource throwingDs = throwingDataSource();
        ApprovalSnapshotService enabledSvc = new ApprovalSnapshotService(throwingDs, true);
        BdapApp commonApp = new BdapApp();
        commonApp.setId(99);
        commonApp.setWorkflowId("it-COMMON");
        BdapBusiness biz = new BdapBusiness();
        biz.setId(1);
        biz.setFormId(1L);
        // Must return immediately without touching DB for it-COMMON!
        enabledSvc.verifyCriticalAttachmentsBeforeApprove(commonApp, biz);
    }

    public void testDefaultDisabledFeatureFlagBehavior() throws Exception {
        ApprovalSnapshotService svc = new ApprovalSnapshotService(throwingDataSource());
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

        svc.verifyCriticalAttachmentsBeforeApprove(null, null);
        svc.captureApprovedSnapshot(null, 1L, "usertask2", "10", "req-1");
        svc.recordResubmitAudit("req-1", 1, null, "DIRECT_EXECUTION", "3", Collections.singletonList("REREVIEW_DISABLED"));
    }

    public void testApprovalFormsRejectsTextParametersForUploadQuestions() throws Exception {
        BdapFormSec sec = new BdapFormSec();
        sec.setId(11L);
        sec.setPerms(null);

        BdapFormQn q1 = new BdapFormQn();
        q1.setId(1L);
        q1.setFormSecId(11L);
        q1.setType("text");
        q1.setIsRequired("Y");
        q1.setLength(200);

        BdapFormQn q10 = new BdapFormQn();
        q10.setId(10L);
        q10.setFormSecId(11L);
        q10.setType("upload");
        q10.setIsRequired("N");
        q10.setLength(200);

        BdapFormQn q14ReqUpload = new BdapFormQn();
        q14ReqUpload.setId(14L);
        q14ReqUpload.setFormSecId(11L);
        q14ReqUpload.setType("upload");
        q14ReqUpload.setIsRequired("Y");
        q14ReqUpload.setLength(200);

        IBdapFormSecService secSvc = (IBdapFormSecService) Proxy.newProxyInstance(
                IBdapFormSecService.class.getClassLoader(),
                new Class<?>[]{IBdapFormSecService.class},
                (p, m, a) -> "listBdapFormSecByFormId".equals(m.getName()) ? Collections.singletonList(sec) : null);

        List<BdapFormQn> qns = new ArrayList<>(Arrays.asList(q1, q10));
        IBdapFormQnService qnSvc = (IBdapFormQnService) Proxy.newProxyInstance(
                IBdapFormQnService.class.getClassLoader(),
                new Class<?>[]{IBdapFormQnService.class},
                (p, m, a) -> "listBdapFormQnByFormId".equals(m.getName()) ? qns : null);

        IBdapFormQnAnsService ansSvc = (IBdapFormQnAnsService) Proxy.newProxyInstance(
                IBdapFormQnAnsService.class.getClassLoader(),
                new Class<?>[]{IBdapFormQnAnsService.class},
                (p, m, a) -> { throw new AssertionError("Should not touch answers table: " + m.getName()); });

        IBdapAttachmentService attSvc = (IBdapAttachmentService) Proxy.newProxyInstance(
                IBdapAttachmentService.class.getClassLoader(),
                new Class<?>[]{IBdapAttachmentService.class},
                (p, m, a) -> { throw new AssertionError("Should not touch attachments table: " + m.getName()); });

        ApprovalForms forms = new ApprovalForms(secSvc, qnSvc, ansSvc, attSvc);
        BdapApp app = new BdapApp();
        app.setId(1);

        // 1. Non-empty text on optional upload field -> MUST reject in validate()
        ApprovalCommand forgedText = new ApprovalCommand(ApprovalCommand.Type.RESUBMIT, new ApprovalCommand.Snapshot());
        forgedText.formId = 1L;
        forgedText.answers.put("1", "正常事项");
        forgedText.answers.put("10", "伪造文本值");
        try {
            forms.validate(forgedText, app, 1L, AppActionType.RESUBMIT_INDEX);
            fail("Expected upload text parameter to be rejected");
        } catch (BusinessException ex) {
            assertTrue(ex.getMessage().contains("附件字段不能以文本形式提交"));
        }

        // 2. Empty string on optional upload field -> MUST also reject in validate()
        ApprovalCommand forgedEmpty = new ApprovalCommand(ApprovalCommand.Type.RESUBMIT, new ApprovalCommand.Snapshot());
        forgedEmpty.formId = 1L;
        forgedEmpty.answers.put("1", "正常事项");
        forgedEmpty.answers.put("10", "");
        try {
            forms.validate(forgedEmpty, app, 1L, AppActionType.RESUBMIT_INDEX);
            fail("Expected empty upload text parameter to be rejected");
        } catch (BusinessException ex) {
            assertTrue(ex.getMessage().contains("附件字段不能以文本形式提交"));
        }

        // 3. Defensive check in save() also blocks any upload key in cmd.answers
        try {
            forms.save(forgedText, 1, 1L);
            fail("Expected ApprovalForms.save() to defensively reject upload answer");
        } catch (BusinessException ex) {
            assertTrue(ex.getMessage().contains("附件字段不能以文本形式提交"));
        }

        // 4. Required upload field on CREATE: cannot pass with missing file nor with text param
        qns.add(q14ReqUpload);
        ApprovalCommand missingReqFile = new ApprovalCommand(ApprovalCommand.Type.CREATE, new ApprovalCommand.Snapshot());
        missingReqFile.formId = 1L;
        missingReqFile.answers.put("1", "正常事项");
        try {
            forms.validate(missingReqFile, app, 1L, AppActionType.SUBMIT_INDEX);
            fail("Expected missing required upload to fail validation");
        } catch (BusinessException ex) {
            assertTrue(ex.getMessage().contains("请填写必填项"));
        }

        ApprovalCommand textBypassReqUpload = new ApprovalCommand(ApprovalCommand.Type.CREATE, new ApprovalCommand.Snapshot());
        textBypassReqUpload.formId = 1L;
        textBypassReqUpload.answers.put("1", "正常事项");
        textBypassReqUpload.answers.put("14", "假文件名.txt");
        try {
            forms.validate(textBypassReqUpload, app, 1L, AppActionType.SUBMIT_INDEX);
            fail("Expected text bypass of required upload to be rejected");
        } catch (BusinessException ex) {
            assertTrue(ex.getMessage().contains("附件字段不能以文本形式提交"));
        }

        // 5. Real file upload on required upload field passes validate() cleanly
        ApprovalCommand validReqUpload = new ApprovalCommand(ApprovalCommand.Type.CREATE, new ApprovalCommand.Snapshot());
        validReqUpload.formId = 1L;
        validReqUpload.answers.put("1", "正常事项");
        ApprovalCommand.Upload up = new ApprovalCommand.Upload();
        up.name = "req.txt";
        up.bytes = "ok".getBytes(StandardCharsets.UTF_8);
        validReqUpload.files.put("14", up);
        forms.validate(validReqUpload, app, 1L, AppActionType.SUBMIT_INDEX);
    }

    private static DataSource throwingDataSource() {
        return (DataSource) Proxy.newProxyInstance(
                DataSource.class.getClassLoader(),
                new Class<?>[]{DataSource.class},
                (proxy, method, args) -> {
                    throw new AssertionError("DataSource must not be accessed: " + method.getName());
                });
    }
}
