package com.bocit.bdap.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

import static com.bocit.bdap.service.ApprovalAccess.require;

/** The route chooses the operation. Clients supply only the snapshot and input fields. */
public class ApprovalCommand {
    public enum Type { CREATE, CLAIM, RELEASE, REASSIGN, REVIEW, BATCH_APPROVE, RESUBMIT, CLOSE }

    @lombok.Data
    public static class Snapshot {
        public Integer appId, version;
        public String taskId, requestId;
    }

    public final Type type;
    public final Snapshot snapshot;
    public Integer bizId, action;
    public Long formId, targetId;
    public final Map<String,String> answers = new TreeMap<>();
    public final Map<String,MultipartFile> files = new TreeMap<>();

    public ApprovalCommand(Type type, Snapshot snapshot) {
        this.type = type;
        this.snapshot = snapshot;
    }

    public void readAnswers(Map<String,String[]> fields) {
        fields.forEach((key, values) -> {
            if (key.matches("[1-9][0-9]*")) answers.put(key, String.join(",", values));
        });
    }

    public void readFiles(Map<String,MultipartFile> uploads) {
        uploads.forEach((key, file) -> {
            if (!file.isEmpty()) {
                require(key.matches("[1-9][0-9]*") && !answers.containsKey(key), "附件字段错误");
                files.put(key, file);
            }
        });
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    String fingerprint(Long actor) throws IOException, NoSuchAlgorithmException {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        Map<String,List<String>> attachments = new TreeMap<>();
        for (Map.Entry<String,MultipartFile> item : files.entrySet()) {
            MultipartFile file = item.getValue();
            attachments.put(item.getKey(), Arrays.asList(file.getOriginalFilename(),
                    Base64.getEncoder().encodeToString(hash.digest(file.getBytes()))));
        }
        byte[] payload = JSON.writeValueAsBytes(Arrays.asList(actor, type, snapshot.appId,
                snapshot.taskId, snapshot.version, bizId, formId, action, targetId, answers, attachments));
        return Base64.getEncoder().encodeToString(hash.digest(payload));
    }
}
