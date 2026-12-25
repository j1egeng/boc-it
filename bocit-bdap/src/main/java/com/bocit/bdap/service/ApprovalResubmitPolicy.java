package com.bocit.bdap.service;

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

    public static final class AttachmentVersion {
        public String name;
        public long size;
        public String sha256;

        public AttachmentVersion() {}

        public AttachmentVersion(String name, long size, String sha256) {
            this.name = name == null ? "" : name;
            this.size = size;
            this.sha256 = sha256 == null ? "" : sha256;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof AttachmentVersion)) return false;
            AttachmentVersion that = (AttachmentVersion) o;
            return size == that.size
                    && Objects.equals(name, that.name)
                    && Objects.equals(sha256, that.sha256);
        }

        @Override
        public int hashCode() {
            return Objects.hash(name, size, sha256);
        }
    }

    public static final class ApprovedSnapshot {
        public final int snapshotNo;
        public final int formVersion;
        public final Map<String, String> answers;
        public final Map<String, List<AttachmentVersion>> attachments;

        public ApprovedSnapshot(int snapshotNo, int formVersion,
                                Map<String, String> answers,
                                Map<String, List<AttachmentVersion>> attachments) {
            this.snapshotNo = snapshotNo;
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

    public static ResubmitDecision evaluate(
            ApprovedSnapshot latestSnapshot,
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

        // 2. Compare attachment versions by form_qn_id (upload fields fail closed as CRITICAL unless explicitly SUPPLEMENT).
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
            String key = String.valueOf(qnId);
            List<AttachmentVersion> before = latestSnapshot.attachments.getOrDefault(key, Collections.emptyList());
            List<AttachmentVersion> after = propAtt.getOrDefault(key, Collections.emptyList());
            if (before.equals(after)) continue;

            FieldRule rule = rMap.get(qnId);
            if (rule == null || !IMPACT_SUPPLEMENT.equalsIgnoreCase(rule.impactLevel)) {
                reasons.add("ATTACHMENT_CHANGED:" + qnId);
            }
        }

        if (!reasons.isEmpty()) {
            return ResubmitDecision.reReview(latestSnapshot.snapshotNo, reasons);
        }
        return ResubmitDecision.directExecution(latestSnapshot.snapshotNo, Collections.singletonList("SUPPLEMENT_ONLY"));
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
