package com.bocit.bdap.service;

import com.bocit.bdap.constants.FilePathConstants;
import com.bocit.bdap.domain.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

import static com.bocit.bdap.service.ApprovalAccess.require;
import static com.bocit.bdap.service.ApprovalCommand.Type.*;

@Service
@RequiredArgsConstructor
class ApprovalForms {
    private final IBdapFormSecService sections;
    private final IBdapFormQnService questions;
    private final IBdapFormQnAnsService answers;
    private final IBdapAttachmentService attachments;

    void validate(ApprovalCommand cmd, BdapApp app, Long formId) {
        require(formId.equals(cmd.formId), "申请表单已变更");
        Set<Long> allowed = new HashSet<>();
        String permission = app.getAssignee() + ":" + app.getAssignGroup() + ":" + app.getTask();
        for (BdapFormSec sec : sections.listBdapFormSecByFormId(formId)) {
            if (cmd.type == REVIEW ? permission.equals(sec.getPerms()) : sec.getPerms() == null)
                allowed.add(sec.getId());
        }
        Set<String> supplied = new HashSet<>(cmd.answers.keySet());
        supplied.addAll(cmd.files.keySet());
        for (BdapFormQn q : questions.listBdapFormQnByFormId(formId)) {
            if (!allowed.contains(q.getFormSecId())) continue;
            String key = q.getId().toString();
            String text = cmd.answers.getOrDefault(key, "");
            if ("Y".equals(q.getIsRequired()) && !(cmd.type == RESUBMIT && "upload".equals(q.getType())))
                require(!text.trim().isEmpty() || cmd.files.containsKey(key), "请填写必填项");
            require(q.getLength() == null || q.getLength() <= 0 || text.length() <= q.getLength(), "表单内容过长");
            if (cmd.files.containsKey(key)) require("upload".equals(q.getType()), "附件类型不符");
            supplied.remove(key);
        }
        require(!allowed.isEmpty() && supplied.isEmpty(), "表单字段不属于当前任务");
        if (cmd.type == REVIEW && (cmd.action == 1 || cmd.action == 6))
            require(cmd.answers.values().stream().anyMatch(s -> !s.trim().isEmpty()), "请填写退回原因");
    }

    void save(ApprovalCommand cmd, Integer appId, Long actor) throws IOException {
        for (Map.Entry<String,String> field : cmd.answers.entrySet()) {
            Long id = Long.valueOf(field.getKey());
            BdapFormQnAns answer = cmd.type == RESUBMIT ? answers.selectBdapFormQnAnsByQnIdAppId(id, appId) : null;
            if (answer == null) {
                insert(appId, cmd.formId, id, field.getValue(), actor);
            } else {
                answer.setAnsValue(field.getValue());
                answer.setVersion(answer.getVersion() + 1);
                answer.setUpdatedBy(actor);
                answer.setUpdatedTime(new Date());
                require(answers.updateBdapFormQnAns(answer) == 1, "保存表单失败");
            }
        }
        for (Map.Entry<String,MultipartFile> field : cmd.files.entrySet()) {
            MultipartFile file = field.getValue();
            String name = Paths.get(file.getOriginalFilename()).getFileName().toString();
            Path path = Paths.get(FilePathConstants.attachmentPath, UUID.randomUUID().toString());
            Files.write(path, file.getBytes(), StandardOpenOption.CREATE_NEW);
            BdapFormQnAns answer = insert(appId, cmd.formId, Long.valueOf(field.getKey()), name, actor);
            BdapAttachment attachment = new BdapAttachment();
            attachment.setAppId(appId);
            attachment.setFormQnAnsId(answer.getId());
            attachment.setVersion(1);
            attachment.setFilePath(path.toString());
            attachment.setFileName(name);
            attachment.setFileSize(Long.toString(file.getSize()));
            attachment.setCreatedBy(actor);
            attachment.setCreatedTime(new Date());
            require(attachments.insertBdapAttachment(attachment) == 1, "保存附件失败");
        }
    }

    private BdapFormQnAns insert(Integer appId, Long formId, Long id, String value, Long actor) {
        BdapFormQnAns answer = new BdapFormQnAns();
        answer.setFormQnId(id);
        answer.setFormId(formId);
        answer.setAppId(appId);
        answer.setAnsValue(value);
        answer.setVersion(1);
        answer.setCreatedBy(actor);
        answer.setCreatedTime(new Date());
        require(answers.insertBdapFormQnAns(answer) == 1, "保存答案失败");
        return answer;
    }
}
