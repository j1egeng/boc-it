package com.bocit.bdap.service;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.*;

/**
 * Pure, fail-closed policy evaluating whether an execution-returned (RETURNED) resubmission
 * can return directly to execution (opwttask, check="3") or must trigger re-review (usertask2, check="2").
 */
public final class ApprovalResubmitPolicy {
    public static final String ROUTE_DIRECT_EXECUTION = "DIRECT_EXECUTION";
    public static final String ROUTE_RE_REVIEW = "RE_REVIEW";
    public static final String IMPACT_CRITICAL = "CRITICAL";
    public static final String IMPACT_SUPPLEMENT = "SUPPLEMENT";

    public static final String ATTACHMENT_VERIFIED = "VERIFIED";
    public static final String ATTACHMENT_MISSING = "MISSING";
    public static final String ATTACHMENT_READ_ERROR = "READ_ERROR";

    private ApprovalResubmitPolicy() {}

    public static final class QuestionMeta {
        public final long id;
        public final String type;
        public final boolean required;

        public QuestionMeta(long id, String type, boolean required) {
            this.id = id;
            this.type = type == null ? "" : type;
            this.required = required;
        }

        public boolean isUpload() {
            return "upload".equalsIgnoreCase(type);
        }
    }

    public static final class FieldRule {
        public final long formQnId;
        public final String impactLevel;
        public final String category;

        public FieldRule(long formQnId, String impactLevel, String category) {
            this.formQnId = formQnId;
            this.impactLevel = impactLevel;
            this.category = category;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static final class AttachmentVersion {
        public String name;
        public long size;
        public String sha256;
        public String status;

        public AttachmentVersion() {}

        public AttachmentVersion(String name, long size, String sha256) {
            this(name, size, sha256, ATTACHMENT_VERIFIED);
        }

        public AttachmentVersion(String name, long size, String sha256, String status) {
            this.name = name == null ? "" : name;
            this.size = size;
            this.sha256 = sha256;
            this.status = status;
        }

        public static AttachmentVersion verified(String name, long size, String sha256) {
            return new AttachmentVersion(name, size, sha256, ATTACHMENT_VERIFIED);
        }

        public static AttachmentVersion missing(String name, long size) {
            return new AttachmentVersion(name, size, null, ATTACHMENT_MISSING);
        }

        public static AttachmentVersion readError(String name, long size) {
            return new AttachmentVersion(name, size, null, ATTACHMENT_READ_ERROR);
        }

        /**
         * Returns true ONLY when the entry carries a real 64-hex SHA-256 content digest and is not marked
         * MISSING or READ_ERROR. Legacy snapshots written before explicit status tagging (status == null)
         * are accepted here only if they carry a 64-hex digest; if a legacy snapshot held an old placeholder
         * hash, a still-missing live file fails closed via live status=MISSING and a restored live file fails
         * closed via digest mismatch (ATTACHMENT_CHANGED).
         */
        @JsonIgnore
        public boolean isVerified() {
            boolean hasDigest = sha256 != null && sha256.matches("[0-9a-f]{64}");
            if (status == null || status.isEmpty()) {
                return hasDigest;
            }
            return ATTACHMENT_VERIFIED.equals(status) && hasDigest;
        }

        @JsonIgnore
        public String effectiveStatus() {
            if (status != null && !status.isEmpty()) return status;
            return isVerified() ? ATTACHMENT_VERIFIED : ATTACHMENT_READ_ERROR;
        }

        public boolean contentEquals(AttachmentVersion other) {
            if (other == null) return false;
            return isVerified() && other.isVerified()
                    && size == other.size
                    && Objects.equals(name, other.name)
                    && Objects.equals(sha256, other.sha256);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof AttachmentVersion)) return false;
            AttachmentVersion that = (AttachmentVersion) o;
            return size == that.size
                    && Objects.equals(name, that.name)
                    && Objects.equals(sha256, that.sha256)
                    && Objects.equals(effectiveStatus(), that.effectiveStatus());
        }

        @Override
        public int hashCode() {
            return Objects.hash(name, size, sha256, effectiveStatus());
        }
    }

    public static final class ApprovedSnapshot {
        public final int snapshotNo;
        public final long formId;
        public final int formVersion;
        public final Map<String, String> answers;
        public final Map<String, List<AttachmentVersion>> attachments;

        public ApprovedSnapshot(int snapshotNo, int formVersion,
                                Map<String, String> answers,
                                Map<String, List<AttachmentVersion>> attachments) {
            this(snapshotNo, 1L, formVersion, answers, attachments);
        }

        public ApprovedSnapshot(int snapshotNo, long formId, int formVersion,
                                Map<String, String> answers,
                                Map<String, List<AttachmentVersion>> attachments) {
            this.snapshotNo = snapshotNo;
            this.formId = formId;
            this.formVersion = formVersion;
            this.answers = answers == null ? Collections.emptyMap() : answers;
            this.attachments = attachments == null ? Collections.emptyMap() : attachments;
        }
    }

    public static final class ResubmitDecision {
        public final String routeDecision;
        public final String engineCheck;
        public final Integer baselineSnapshotNo;
        public final List<String> reasons;

        private ResubmitDecision(String routeDecision, String engineCheck, Integer baselineSnapshotNo, List<String> reasons) {
            this.routeDecision = routeDecision;
            this.engineCheck = engineCheck;
            this.baselineSnapshotNo = baselineSnapshotNo;
            this.reasons = Collections.unmodifiableList(new ArrayList<>(reasons));
        }

        public static ResubmitDecision directExecution(Integer snapshotNo, List<String> reasons) {
            return new ResubmitDecision(ROUTE_DIRECT_EXECUTION, "3", snapshotNo, reasons);
        }

        public static ResubmitDecision reReview(Integer snapshotNo, List<String> reasons) {
            return new ResubmitDecision(ROUTE_RE_REVIEW, "2", snapshotNo, reasons);
        }

        public boolean requiresReReview() {
            return ROUTE_RE_REVIEW.equals(routeDecision);
        }
    }

    /** Normalize answer strings so cosmetic CRLF or leading/trailing whitespace does not cause false positives. */
    public static String normalizeValue(String raw) {
        if (raw == null) return "";
        return raw.replace("\r\n", "\n").replace('\r', '\n').trim();
    }

    public static boolean isCriticalUpload(FieldRule rule) {
        return rule == null || !IMPACT_SUPPLEMENT.equalsIgnoreCase(rule.impactLevel);
    }

    /**
     * Collect all unverifiable active attachments belonging to critical (or unclassified) upload fields.
     * Used before engine advancement on APPROVE and before capturing an approved snapshot.
     */
    public static List<String> findUnverifiableCriticalAttachments(
            Map<Long, QuestionMeta> applicantQuestions,
            Map<Long, FieldRule> rulesByQuestionId,
            Map<String, List<AttachmentVersion>> attachments) {
        List<String> failures = new ArrayList<>();
        if (attachments == null || attachments.isEmpty()) return failures;
        Map<Long, QuestionMeta> qMap = applicantQuestions == null ? Collections.emptyMap() : applicantQuestions;
        Map<Long, FieldRule> rMap = rulesByQuestionId == null ? Collections.emptyMap() : rulesByQuestionId;
        TreeSet<Long> uploadIds = new TreeSet<>();
        for (String k : attachments.keySet()) {
            Long id = parseId(k);
            if (id != null) uploadIds.add(id);
        }
        for (Long qnId : uploadIds) {
            QuestionMeta q = qMap.get(qnId);
            if (q != null && !q.isUpload()) continue;
            if (!isCriticalUpload(rMap.get(qnId))) continue;
            List<AttachmentVersion> list = attachments.getOrDefault(String.valueOf(qnId), Collections.emptyList());
            for (AttachmentVersion ver : list) {
                if (ver == null || !ver.isVerified()) {
                    String st = ver == null ? ATTACHMENT_READ_ERROR : ver.effectiveStatus();
                    String nm = ver == null ? "" : ver.name;
                    failures.add("qn=" + qnId + ":" + st + (nm.isEmpty() ? "" : ":" + nm));
                }
            }
        }
        return failures;
    }

    public static ResubmitDecision evaluate(
            ApprovedSnapshot latestSnapshot,
            int currentFormVersion,
            Map<Long, QuestionMeta> applicantQuestions,
            Map<Long, FieldRule> rulesByQuestionId,
            Map<String, String> proposedAnswers,
            Map<String, List<AttachmentVersion>> proposedAttachments) {
        long expectedFormId = latestSnapshot == null ? 1L : latestSnapshot.formId;
        return evaluate(latestSnapshot, expectedFormId, currentFormVersion,
                applicantQuestions, rulesByQuestionId, proposedAnswers, proposedAttachments);
    }

    public static ResubmitDecision evaluate(
            ApprovedSnapshot latestSnapshot,
            long currentFormId,
            int currentFormVersion,
            Map<Long, QuestionMeta> applicantQuestions,
            Map<Long, FieldRule> rulesByQuestionId,
            Map<String, String> proposedAnswers,
            Map<String, List<AttachmentVersion>> proposedAttachments) {
        if (latestSnapshot == null) {
            // Legacy in-flight instance or missing baseline snapshot: fail closed into re-review.
            return ResubmitDecision.reReview(null, Collections.singletonList("MISSING_SNAPSHOT"));
        }

        List<String> reasons = new ArrayList<>();
        if (currentFormId != latestSnapshot.formId) {
            reasons.add("FORM_CHANGED:" + latestSnapshot.formId + "->" + currentFormId);
        }
        if (currentFormVersion != latestSnapshot.formVersion) {
            reasons.add("FORM_VERSION_UPGRADED:" + latestSnapshot.formVersion + "->" + currentFormVersion);
        }

        Map<Long, QuestionMeta> qMap = applicantQuestions == null ? Collections.emptyMap() : applicantQuestions;
        Map<Long, FieldRule> rMap = rulesByQuestionId == null ? Collections.emptyMap() : rulesByQuestionId;
        Map<String, String> propAns = proposedAnswers == null ? Collections.emptyMap() : proposedAnswers;
        Map<String, List<AttachmentVersion>> propAtt = proposedAttachments == null ? Collections.emptyMap() : proposedAttachments;

        // 1. Compare non-upload field answers by form_qn_id (sorted numerically for deterministic audit trails).
        TreeSet<Long> textIds = new TreeSet<>();
        for (String k : latestSnapshot.answers.keySet()) {
            Long id = parseId(k);
            if (id != null && !isUploadQuestion(qMap, id)) textIds.add(id);
        }
        for (String k : propAns.keySet()) {
            Long id = parseId(k);
            if (id != null && !isUploadQuestion(qMap, id)) textIds.add(id);
        }
        for (QuestionMeta q : qMap.values()) {
            if (!q.isUpload()) textIds.add(q.id);
        }

        for (Long qnId : textIds) {
            String key = String.valueOf(qnId);
            String before = normalizeValue(latestSnapshot.answers.get(key));
            String after = normalizeValue(propAns.get(key));
            if (before.equals(after)) continue;

            FieldRule rule = rMap.get(qnId);
            if (rule == null) {
                reasons.add("UNCLASSIFIED_FIELD_CHANGED:" + qnId);
            } else if (!IMPACT_SUPPLEMENT.equalsIgnoreCase(rule.impactLevel)) {
                if (!before.isEmpty() && after.isEmpty()) {
                    reasons.add("CRITICAL_FIELD_CLEARED:" + qnId);
                } else {
                    reasons.add("CRITICAL_FIELD_CHANGED:" + qnId);
                }
            }
        }

        // 2. Compare active attachment versions by form_qn_id (upload fields fail closed as CRITICAL unless explicitly SUPPLEMENT).
        // Unverifiable attachments (MISSING / READ_ERROR / unverified snapshot baseline) ALWAYS force RE_REVIEW.
        TreeSet<Long> uploadIds = new TreeSet<>();
        for (String k : latestSnapshot.attachments.keySet()) {
            Long id = parseId(k);
            if (id != null) uploadIds.add(id);
        }
        for (String k : propAtt.keySet()) {
            Long id = parseId(k);
            if (id != null) uploadIds.add(id);
        }
        for (QuestionMeta q : qMap.values()) {
            if (q.isUpload()) uploadIds.add(q.id);
        }

        for (Long qnId : uploadIds) {
            FieldRule rule = rMap.get(qnId);
            if (!isCriticalUpload(rule)) continue;

            String key = String.valueOf(qnId);
            List<AttachmentVersion> before = latestSnapshot.attachments.getOrDefault(key, Collections.emptyList());
            List<AttachmentVersion> after = propAtt.getOrDefault(key, Collections.emptyList());

            boolean liveMissing = false;
            boolean liveReadError = false;
            for (AttachmentVersion ver : after) {
                if (ver == null || !ver.isVerified()) {
                    String st = ver == null ? ATTACHMENT_READ_ERROR : ver.effectiveStatus();
                    if (ATTACHMENT_MISSING.equals(st)) liveMissing = true;
                    else liveReadError = true;
                }
            }
            if (liveMissing) {
                reasons.add("ATTACHMENT_MISSING:" + qnId);
            }
            if (liveReadError) {
                reasons.add("ATTACHMENT_READ_ERROR:" + qnId);
            }

            boolean snapUnverified = false;
            for (AttachmentVersion ver : before) {
                if (ver == null || !ver.isVerified()) {
                    snapUnverified = true;
                    break;
                }
            }
            if (snapUnverified) {
                reasons.add("SNAPSHOT_ATTACHMENT_UNVERIFIED:" + qnId);
            }

            if (!liveMissing && !liveReadError && !snapUnverified && !attachmentsContentEqual(before, after)) {
                reasons.add("ATTACHMENT_CHANGED:" + qnId);
            }
        }

        if (!reasons.isEmpty()) {
            return ResubmitDecision.reReview(latestSnapshot.snapshotNo, reasons);
        }
        return ResubmitDecision.directExecution(latestSnapshot.snapshotNo, Collections.singletonList("SUPPLEMENT_ONLY"));
    }

    private static boolean attachmentsContentEqual(List<AttachmentVersion> a, List<AttachmentVersion> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).contentEquals(b.get(i))) return false;
        }
        return true;
    }

    private static boolean isUploadQuestion(Map<Long, QuestionMeta> qMap, long id) {
        QuestionMeta q = qMap.get(id);
        return q != null && q.isUpload();
    }

    private static Long parseId(String key) {
        if (key == null || !key.matches("[1-9][0-9]*")) return null;
        return Long.valueOf(key);
    }
}
