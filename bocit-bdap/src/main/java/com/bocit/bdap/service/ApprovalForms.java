package com.bocit.bdap.service;

import com.bocit.bdap.Enums.AppActionType;
import com.bocit.bdap.constants.FilePathConstants;
import com.bocit.bdap.domain.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

import static com.bocit.bdap.service.ApprovalAccess.require;
import static com.bocit.bdap.service.ApprovalCommand.Type.*;

@Service
@RequiredArgsConstructor
public class ApprovalForms {
    private final IBdapFormSecService sections;
    private final IBdapFormQnService questions;
    private final IBdapFormQnAnsService answers;
    private final IBdapAttachmentService attachments;

    // Render and validate exactly the same sections, including transfer-only sections.
    public List<BdapFormSec> reviewSections(BdapApp app, Long formId) {
        require(formId != null && formId.toString().equals(String.valueOf(app.getParams().get("formId"))), "申请表单已变更");
        List<BdapFormSec> result = new ArrayList<>();
        for (BdapFormSec sec : sections.listBdapFormSecByFormId(formId)) {
            if (sec.getPerms() == null) continue;
            String[] parts = sec.getPerms().split(":", -1);
            if (parts.length != 3 && parts.length != 4) continue;
            if (!parts[0].equals(app.getAssignee()) || !parts[2].equals(app.getTask())) continue;
            if (!parts[1].equals(app.getAssignGroup()) && !"all".equals(parts[1])) continue;
            if (parts.length == 4 && (!"reassign".equals(parts[3]) || app.getContactedWith() == null
                    || !app.getContactedWith().equals(app.getOwner()))) continue;
            result.add(sec);
        }
        return result;
    }

    void validate(ApprovalCommand cmd, BdapApp app, Long formId, AppActionType action) {
        boolean review = cmd.type == REVIEW || cmd.type == BATCH_APPROVE;
        require(cmd.type == BATCH_APPROVE || formId.equals(cmd.formId), "申请表单已变更");
        Set<Long> allowed = new HashSet<>();
        if (review) {
            for (BdapFormSec sec : reviewSections(app, formId)) allowed.add(sec.getId());
        } else {
            for (BdapFormSec sec : sections.listBdapFormSecByFormId(formId))
                if (sec.getPerms() == null) allowed.add(sec.getId());
        }
        Set<String> supplied = new HashSet<>(cmd.answers.keySet());
        supplied.addAll(cmd.files.keySet());
        for (BdapFormQn q : questions.listBdapFormQnByFormId(formId)) {
            if (!allowed.contains(q.getFormSecId())) continue;
            String key = q.getId().toString();
            boolean upload = "upload".equals(q.getType());
            if (upload) {
                require(!cmd.answers.containsKey(key), "附件字段不能以文本形式提交");
            }
            String text = cmd.answers.getOrDefault(key, "");
            if ("Y".equals(q.getIsRequired()) && !(cmd.type == RESUBMIT && upload))
                require(upload ? cmd.files.containsKey(key) : !text.trim().isEmpty(), "请填写必填项");
            require(q.getLength() == null || q.getLength() <= 0 || text.length() <= q.getLength(), "表单内容过长");
            if (cmd.files.containsKey(key)) require(upload, "附件类型不符");
            supplied.remove(key);
        }
        require(!allowed.isEmpty() && supplied.isEmpty(), "表单字段不属于当前任务");
        if (action == AppActionType.REJECT_INDEX || action == AppActionType.RETURN_INDEX)
            require(cmd.answers.values().stream().anyMatch(s -> !s.trim().isEmpty()), "请填写退回原因");
    }

    void save(ApprovalCommand cmd, Integer appId, Long actor) throws IOException {
        if (cmd.formId != null && !cmd.answers.isEmpty()) {
            Set<Long> uploadIds = new HashSet<>();
            for (BdapFormQn q : questions.listBdapFormQnByFormId(cmd.formId)) {
                if ("upload".equals(q.getType())) uploadIds.add(q.getId());
            }
            for (String key : cmd.answers.keySet()) {
                require(!uploadIds.contains(Long.valueOf(key)), "附件字段不能以文本形式提交");
            }
        }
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
        for (Map.Entry<String,ApprovalCommand.Upload> field : cmd.files.entrySet()) {
            ApprovalCommand.Upload file = field.getValue();
            String name = Paths.get(file.name).getFileName().toString();
            Path path = Paths.get(FilePathConstants.attachmentPath, cmd.snapshot.requestId + "-" + field.getKey());
            Files.write(path, file.bytes);
            BdapFormQnAns answer = insert(appId, cmd.formId, Long.valueOf(field.getKey()), name, actor);
            BdapAttachment attachment = new BdapAttachment();
            attachment.setAppId(appId);
            attachment.setFormQnAnsId(answer.getId());
            attachment.setVersion(1);
            attachment.setFilePath(path.toString());
            attachment.setFileName(name);
            attachment.setFileSize(Long.toString(file.bytes.length));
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
