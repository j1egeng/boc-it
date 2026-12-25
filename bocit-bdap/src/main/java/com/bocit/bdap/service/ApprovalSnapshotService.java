package com.bocit.bdap.service;

import com.bocit.bdap.domain.BdapApp;
import com.bocit.bdap.domain.BdapBusiness;
import com.bocit.bdap.service.ApprovalResubmitPolicy.*;
import com.bocit.common.exception.BusinessException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/**
 * Persists structured snapshots of the most recent effective approval (answers + active verified attachment versions),
 * resolves per-business/per-form-version field sensitivity rules, enforces pre-approval critical attachment
 * verifiability for workflows with execution-return semantics (it-OPERATION, it-OPERATION-PLUS), and records
 * resubmit routing audits.
 *
 * Active attachment semantics: for each upload question (form_qn_id), the newest bdap_attachment row (highest id)
 * is the current effective attachment while older rows remain in bdap_attachment for audit history. Re-uploading
 * after rejection supersedes a missing old attachment on that field while still triggering ATTACHMENT_CHANGED on
 * return-resubmit comparisons.
 *
 * Disabled by default (bocit.approval.rereview.enabled=false) to preserve pre-D routing until explicitly enabled.
 */
@Service
public class ApprovalSnapshotService {
    private static final Logger LOG = LoggerFactory.getLogger(ApprovalSnapshotService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int STREAM_BUFFER_SIZE = 8192;
    private static final Set<String> SUPPORTED_WORKFLOWS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("it-OPERATION", "it-OPERATION-PLUS")));

    private final JdbcTemplate db;
    private final boolean enabled;

    @Autowired
    public ApprovalSnapshotService(DataSource source,
            @Value("${bocit.approval.rereview.enabled:false}") boolean enabled) {
        this.db = new JdbcTemplate(source);
        this.enabled = enabled;
    }

    ApprovalSnapshotService(DataSource source) {
        this(source, false);
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** Only workflows with an execution node (opwttask) and return-resubmit cycle participate in Batch D. */
    public static boolean isApplicableWorkflow(String workflowId) {
        return workflowId != null && SUPPORTED_WORKFLOWS.contains(workflowId);
    }

    /**
     * Pre-engine verification for APPROVE_INDEX: fails closed BEFORE enqueueing or advancing the workflow engine
     * if any active critical (or unclassified) attachment on an applicable workflow (it-OPERATION / it-OPERATION-PLUS)
     * is missing or unreadable on disk. Workflows without execution-return semantics (e.g. it-COMMON) are unaffected.
     * Reviewers can reject (action=1) so the applicant can re-upload a valid replacement, or ops can restore the file.
     */
    public void verifyCriticalAttachmentsBeforeApprove(BdapApp app, BdapBusiness biz) {
        if (!enabled || app == null || biz == null || !isApplicableWorkflow(app.getWorkflowId())) return;
        Long formId = biz.getFormId();
        int currentFormVersion = loadFormVersion(formId);
        Map<Long, QuestionMeta> questions = loadApplicantQuestions(formId);
        Map<Long, FieldRule> rules = loadEffectiveRules(biz.getId(), formId, currentFormVersion);
        Map<String, List<AttachmentVersion>> attachments = loadCurrentAttachments(app.getId(), questions);
        List<String> unverifiable = ApprovalResubmitPolicy.findUnverifiableCriticalAttachments(questions, rules, attachments);
        if (!unverifiable.isEmpty()) {
            LOG.warn("Blocked approval before engine advancement due to unverifiable critical attachments app={} workflow={} issues={}",
                    app.getId(), app.getWorkflowId(), unverifiable);
            throw new BusinessException("关键附件不可核验，禁止审批通过（请恢复附件或驳回重提）："
                    + String.join(", ", unverifiable));
        }
    }

    /**
     * Evaluate an execution-returned (RETURNED) resubmission against the latest effective approval snapshot.
     * Runs inside ApprovalTransactions.prepare() while the application row lock is held.
     */
    public ResubmitDecision evaluateReturnResubmit(BdapApp app, BdapBusiness biz, ApprovalCommand cmd) throws IOException {
        if (!enabled || app == null || biz == null || !isApplicableWorkflow(app.getWorkflowId())) {
            return ResubmitDecision.directExecution(null, Collections.singletonList("REREVIEW_DISABLED"));
        }
        Long formId = biz.getFormId();
        int currentFormVersion = loadFormVersion(formId);
        Map<Long, QuestionMeta> questions = loadApplicantQuestions(formId);
        Map<Long, FieldRule> rules = loadEffectiveRules(biz.getId(), formId, currentFormVersion);
        ApprovedSnapshot latest = loadLatestSnapshot(app.getId());

        // Project exact post-resubmit state: current DB values overlaid by incoming command answers & active uploads.
        Map<String, String> proposedAnswers = loadCurrentAnswers(app.getId(), questions);
        for (Map.Entry<String, String> entry : cmd.answers.entrySet()) {
            String key = entry.getKey();
            Long qnId = key.matches("[1-9][0-9]*") ? Long.valueOf(key) : null;
            if (qnId != null && questions.containsKey(qnId) && !questions.get(qnId).isUpload()) {
                proposedAnswers.put(key, ApprovalResubmitPolicy.normalizeValue(entry.getValue()));
            }
        }

        Map<String, List<AttachmentVersion>> proposedAttachments = loadCurrentAttachments(app.getId(), questions);
        for (Map.Entry<String, ApprovalCommand.Upload> entry : cmd.files.entrySet()) {
            String key = entry.getKey();
            Long qnId = key.matches("[1-9][0-9]*") ? Long.valueOf(key) : null;
            if (qnId == null || !questions.containsKey(qnId)) continue;
            ApprovalCommand.Upload up = entry.getValue();
            String safeName = Paths.get(up.name).getFileName().toString();
            AttachmentVersion ver = AttachmentVersion.verified(safeName, up.bytes.length, sha256Hex(up.bytes));
            // A new upload for form_qn_id becomes the new active effective attachment for that field.
            proposedAttachments.put(key, Collections.singletonList(ver));
        }

        ResubmitDecision decision = ApprovalResubmitPolicy.evaluate(
                latest, formId, currentFormVersion, questions, rules, proposedAnswers, proposedAttachments);
        LOG.info("Return resubmit evaluated app={} snapshotNo={} route={} check={} reasons={}",
                app.getId(), decision.baselineSnapshotNo, decision.routeDecision, decision.engineCheck, decision.reasons);
        return decision;
    }

    /**
     * Atomically capture the most recent effective approval snapshot when approval advances into execution (opwttask).
     * Idempotent by request_id (uk_snapshot_request).
     * If an active critical attachment vanished or became unreadable between prepare() and commit(),
     * throws a retryable IOException so recovery retries / escalates to MANUAL without writing an unverified baseline
     * or duplicating engine advancement (workflow operationHistory replays HISTORY_APPLIED).
     */
    public void captureApprovedSnapshot(BdapApp app, Long approvedBy, String approvedTask,
                                        String approvedTaskId, String requestId) throws IOException {
        if (!enabled || app == null || !isApplicableWorkflow(app.getWorkflowId())) return;
        Integer exists = db.queryForObject(
                "select count(*) from bdap_approved_snapshot where request_id=?", Integer.class, requestId);
        if (exists != null && exists > 0) return;

        Long formId = db.queryForObject("select form_id from bdap_business where id=?", Long.class, app.getBizId());
        int formVersion = loadFormVersion(formId);
        Map<Long, QuestionMeta> questions = loadApplicantQuestions(formId);
        Map<Long, FieldRule> rules = loadEffectiveRules(app.getBizId(), formId, formVersion);
        Map<String, String> answers = loadCurrentAnswers(app.getId(), questions);
        Map<String, List<AttachmentVersion>> attachments = loadCurrentAttachments(app.getId(), questions);

        List<String> unverifiable = ApprovalResubmitPolicy.findUnverifiableCriticalAttachments(questions, rules, attachments);
        if (!unverifiable.isEmpty()) {
            LOG.warn("Deferring snapshot commit due to unverifiable critical attachments app={} request={} issues={}",
                    app.getId(), requestId, unverifiable);
            throw new IOException("关键附件不可核验，暂无法生成审批快照（请恢复附件后重试/重新入队）："
                    + String.join(", ", unverifiable));
        }

        String answersJson = JSON.writeValueAsString(answers);
        String attachmentsJson = JSON.writeValueAsString(attachments);
        String digest = sha256Hex((formId + ":" + formVersion + ":" + answersJson + ":" + attachmentsJson)
                .getBytes(StandardCharsets.UTF_8));

        Integer maxNo = db.queryForObject(
                "select coalesce(max(snapshot_no), 0) from bdap_approved_snapshot where app_id=?",
                Integer.class, app.getId());
        int nextNo = (maxNo == null ? 0 : maxNo) + 1;

        db.update("insert into bdap_approved_snapshot(" +
                        "app_id, snapshot_no, biz_id, form_id, form_version, approved_by, approved_task, " +
                        "approved_task_id, request_id, answers_json, attachments_json, snapshot_digest) " +
                        "values(?,?,?,?,?,?,?,?,?,?,?,?)",
                app.getId(), nextNo, app.getBizId(), formId, formVersion, approvedBy, approvedTask,
                approvedTaskId, requestId, answersJson, attachmentsJson, digest);
        LOG.info("Captured approved snapshot app={} snapshotNo={} formId={} formVersion={} task={} request={}",
                app.getId(), nextNo, formId, formVersion, approvedTask, requestId);
    }

    /** Record structured resubmit routing audit atomically during commit (idempotent by request_id). */
    public void recordResubmitAudit(String requestId, Integer appId, Integer snapshotNo,
                                    String routeDecision, String engineCheck, List<String> reasons) throws IOException {
        if (!enabled || routeDecision == null) return;
        String reasonsJson = JSON.writeValueAsString(reasons == null ? Collections.emptyList() : reasons);
        db.update("insert ignore into bdap_resubmit_audit(" +
                        "request_id, app_id, snapshot_no, route_decision, engine_check, reasons_json) " +
                        "values(?,?,?,?,?,?)",
                requestId, appId, snapshotNo, routeDecision, engineCheck, reasonsJson);
    }

    /** Non-sensitive audit summary for authorized readers (gated by ApprovalAccess.readable in controller). */
    public Map<String, Object> auditView(Integer appId) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enabled", enabled);
        if (!enabled) {
            out.put("latestSnapshot", null);
            out.put("snapshotCount", 0);
            out.put("resubmitHistory", Collections.emptyList());
            return out;
        }
        List<Map<String, Object>> snaps = db.queryForList(
                "select snapshot_no, biz_id, form_id, form_version, approved_by, approved_task, " +
                        "approved_task_id, request_id, snapshot_digest, created_at " +
                        "from bdap_approved_snapshot where app_id=? order by snapshot_no desc", appId);
        List<Map<String, Object>> audits = db.queryForList(
                "select request_id, app_id, snapshot_no, route_decision, engine_check, reasons_json, created_at " +
                        "from bdap_resubmit_audit where app_id=? order by created_at asc", appId);
        out.put("latestSnapshot", snaps.isEmpty() ? null : snaps.get(0));
        out.put("snapshotCount", snaps.size());
        out.put("resubmitHistory", audits);
        return out;
    }

    private int loadFormVersion(Long formId) {
        Integer ver = db.queryForObject("select coalesce(version, 1) from bdap_form where id=?", Integer.class, formId);
        return ver == null ? 1 : ver;
    }

    private Map<Long, QuestionMeta> loadApplicantQuestions(Long formId) {
        Map<Long, QuestionMeta> out = new LinkedHashMap<>();
        db.query("select q.id, q.type, q.is_required from bdap_form_qn q " +
                        "join bdap_form_sec s on s.id = q.form_sec_id " +
                        "where q.form_id=? and s.perms is null order by q.id asc",
                rs -> {
                    long id = rs.getLong("id");
                    out.put(id, new QuestionMeta(id, rs.getString("type"), "Y".equalsIgnoreCase(rs.getString("is_required"))));
                }, formId);
        return out;
    }

    private Map<Long, FieldRule> loadEffectiveRules(Integer bizId, Long formId, int formVersion) {
        Map<Long, FieldRule> rules = new HashMap<>();
        // Load form-level defaults (biz_id = 0) first, then overlay business-specific rules (biz_id = app.bizId).
        db.query("select biz_id, form_qn_id, impact_level, category from bdap_field_review_rule " +
                        "where form_id=? and form_version=? and biz_id in (0, ?) order by biz_id asc",
                rs -> {
                    long qnId = rs.getLong("form_qn_id");
                    rules.put(qnId, new FieldRule(qnId, rs.getString("impact_level"), rs.getString("category")));
                }, formId, formVersion, bizId == null ? 0 : bizId);
        return rules;
    }

    private ApprovedSnapshot loadLatestSnapshot(Integer appId) throws IOException {
        List<Map<String, Object>> rows = db.queryForList(
                "select snapshot_no, form_id, form_version, answers_json, attachments_json " +
                        "from bdap_approved_snapshot where app_id=? order by snapshot_no desc limit 1", appId);
        if (rows.isEmpty()) return null;
        Map<String, Object> row = rows.get(0);
        Map<String, String> ans = JSON.readValue(String.valueOf(row.get("answers_json")),
                new TypeReference<TreeMap<String, String>>() {});
        Map<String, List<AttachmentVersion>> att = JSON.readValue(String.valueOf(row.get("attachments_json")),
                new TypeReference<TreeMap<String, List<AttachmentVersion>>>() {});
        return new ApprovedSnapshot(
                ((Number) row.get("snapshot_no")).intValue(),
                ((Number) row.get("form_id")).longValue(),
                ((Number) row.get("form_version")).intValue(),
                ans, att);
    }

    private Map<String, String> loadCurrentAnswers(Integer appId, Map<Long, QuestionMeta> applicantQuestions) {
        Map<String, String> out = new TreeMap<>();
        db.query("select id, form_qn_id, ans_value from bdap_form_qn_ans where app_id=? order by id asc",
                rs -> {
                    long qnId = rs.getLong("form_qn_id");
                    QuestionMeta meta = applicantQuestions.get(qnId);
                    if (meta != null && !meta.isUpload()) {
                        out.put(String.valueOf(qnId), ApprovalResubmitPolicy.normalizeValue(rs.getString("ans_value")));
                    }
                }, appId);
        return out;
    }

    private static final class AttachmentRow {
        final String fileName;
        final String filePath;
        final long recordedSize;

        AttachmentRow(String fileName, String filePath, long recordedSize) {
            this.fileName = fileName;
            this.filePath = filePath;
            this.recordedSize = recordedSize;
        }
    }

    /**
     * Load the current effective (latest by att.id) attachment for each applicant upload question,
     * keeping superseded historical rows intact in bdap_attachment for audit history without reading them from disk.
     */
    private Map<String, List<AttachmentVersion>> loadCurrentAttachments(Integer appId, Map<Long, QuestionMeta> applicantQuestions) {
        Map<Long, AttachmentRow> latestByQn = new LinkedHashMap<>();
        db.query("select att.id, ans.form_qn_id, att.file_name, att.file_path, att.file_size " +
                        "from bdap_attachment att join bdap_form_qn_ans ans on ans.id = att.form_qn_ans_id " +
                        "where att.app_id=? order by att.id asc",
                rs -> {
                    long qnId = rs.getLong("form_qn_id");
                    if (!applicantQuestions.containsKey(qnId)) return;
                    latestByQn.put(qnId, new AttachmentRow(
                            rs.getString("file_name"),
                            rs.getString("file_path"),
                            parseSize(rs.getString("file_size"))));
                }, appId);
        Map<String, List<AttachmentVersion>> out = new TreeMap<>();
        for (Map.Entry<Long, AttachmentRow> e : latestByQn.entrySet()) {
            AttachmentRow row = e.getValue();
            out.put(String.valueOf(e.getKey()),
                    Collections.singletonList(inspectAttachment(row.fileName, row.filePath, row.recordedSize)));
        }
        return out;
    }

    /**
     * Inspect an attachment file on disk using fixed 8KB streaming I/O (O(1) heap memory) without fabricating
     * placeholder hashes. Distinguishes VERIFIED (real content SHA-256 + live byte length), MISSING, and READ_ERROR.
     */
    static AttachmentVersion inspectAttachment(String fileName, String filePath, long recordedSize) {
        if (filePath == null || filePath.trim().isEmpty()) {
            return AttachmentVersion.missing(fileName, recordedSize);
        }
        Path p = Paths.get(filePath);
        if (Files.notExists(p)) {
            return AttachmentVersion.missing(fileName, recordedSize);
        }
        if (!Files.isRegularFile(p)) {
            return AttachmentVersion.readError(fileName, recordedSize);
        }
        try (InputStream in = Files.newInputStream(p)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[STREAM_BUFFER_SIZE];
            long total = 0L;
            int n;
            while ((n = in.read(buf)) != -1) {
                md.update(buf, 0, n);
                total += n;
            }
            return AttachmentVersion.verified(fileName, total, toHex(md.digest()));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        } catch (IOException | SecurityException ex) {
            return AttachmentVersion.readError(fileName, recordedSize);
        }
    }

    private static long parseSize(String raw) {
        if (raw == null || raw.trim().isEmpty()) return 0L;
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    static String sha256Hex(byte[] bytes) {
        try {
            return toHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String toHex(byte[] digest) {
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }
}
