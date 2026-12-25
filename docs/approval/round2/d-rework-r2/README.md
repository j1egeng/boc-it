# D 批次二轮定向返工实施与复验报告

## 1. 基线、分支与范围声明

- **开发分支**：`codex/approval-resubmit-rereview`
- **A/B1/B2/C 已验收基线**：`d3ddf7b038cfb92bf99ad9189d1fdc49f3965e60`
- **本轮返工起点**：`2b54bfde22db5b09f6d5644d0b66deb71fff01eb`
- **证据留存目录**：`docs/approval/round2/d-rework-r2/`（未覆盖 `docs/approval/round2/d/` 与 `docs/approval/round2/d-rework/` 历史证据）
- **基线保护声明**：零 `.bpmn` 改动、零 `boc-core-workflow` 改动、未修改任何一至七阶段归档文件或 A / B1 / B2 / C 既有契约、未合并 `main`、未推送 GitHub。

---

## 2. 必改项（P1/P2）与清理项（P3）修复明细

### 2.1 必改项 1（P1）：封堵 `upload` 字段接受文本参数导致的复审绕过与多附件脑裂

- **修复文件**：[ApprovalForms.java](../../../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalForms.java)
- **改动**：
  1. 在 `validate()` 中对任意 `type='upload'` 问题显式检查 `require(!cmd.answers.containsKey(key), "附件字段不能以文本形式提交")`——即使值为空字符串 `""` 亦在 `prepare()` 阶段即拒绝，零 `bdap_operation`、零 `bdap_recovery`、零引擎调用、零 `bdap_form_qn_ans` 写入。
  2. 修正必填校验：`require(upload ? cmd.files.containsKey(key) : !text.trim().isEmpty(), "请填写必填项")`，禁止以文本参数绕过 `is_required='Y'` 的 `upload` 字段。
  3. 在 `save()` 入口先扫描全部 `cmd.answers.keySet()` 确认无任何 `upload` 问题 ID，再执行任何 `bdap_form_qn_ans` 读写（防御性双保险）。
- **验证**：`ResubmitRereviewTest.testApprovalFormsRejectsTextParametersForUploadQuestions` + 端到端 `D-13`（`#46/#47/#48` 覆盖 0 / 1 / 2 附件状态与 `/add`、`/edit/2`、`/edit/3`，以及 Playwright 真实浏览器提交空 `<input type="file">` 均正常通过）。

### 2.2 必改项 2（P1）：打通关键附件物理丢失后“驳回重提”的合法恢复路径

- **修复文件**：[ApprovalSnapshotService.java](../../../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalSnapshotService.java)
- **改动**：
  - 明确每个 `upload` 问题（`form_qn_id`）的**当前生效附件语义**：以该字段最新的 `bdap_attachment` 记录（`att.id` 最大值）为当前生效版本，同时保留全部历史 `bdap_attachment` 行用于审计追踪（零删历史行）。
  - `loadCurrentAttachments()` 按 `att.id ASC` 折叠出各 `form_qn_id` 最新行后再做磁盘校验（避免读取已失效的历史旧文件）；`evaluateReturnResubmit()` 在新上传文件时以新版本替代该字段当前生效附件参与快照比对，依然严格检出同名同大小异内容替换（`ATTACHMENT_CHANGED`）；旧版 2 元素历史快照与新版单生效元素比对时自动 Fail-Closed 触发复审。
- **验证**：
  - `D-14a`（`#49`）：原附件物理丢失 -> 审批被拦 -> 审核人驳回（`action=1`）-> 申请人 `edit/2` 上传新合法附件 -> 审批通过落 `VERIFIED` 快照 `#2`（旧文件仍物理缺失，DB 完整保留 2 条附件审计行）-> 再次退回普通补充直达执行。
  - `D-14b`（`#50`）：原附件物理丢失 -> 审核人驳回 -> 申请人未上传新附件直接 `edit/2` -> 审批依然在引擎前被拒绝（`关键附件不可核验...MISSING`），零放行。

### 2.3 必改项 3（P2）：消除写事务行锁内大文件全量进堆与明细表全表扫描

- **流式摘要**：[ApprovalSnapshotService.java](../../../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalSnapshotService.java) `inspectAttachment()` 将 `Files.readAllBytes(p)` 改为固定 `8KB`（`8192` 字节）流式 `InputStream` + `MessageDigest`，实现 O(1) 堆内存占用并精确统计真实字节长度与 SHA-256（由 `testStreamingInspectAttachmentMultiChunkFile` 40KB+ 多分块单测验证）。
- **明细表索引与 `EXPLAIN` 验证**：[rereview.sql](../../../../local/rereview.sql) 幂等创建 `ix_qn_ans_app_id ON bdap_form_qn_ans(app_id, id)` 与 `ix_attachment_app_id ON bdap_attachment(app_id, id)`；在 500+ 行独立克隆库实测 `EXPLAIN`（详见 [explain-output.txt](explain-output.txt)）：
  - `loadCurrentAnswers`：`type=ref, key=ix_qn_ans_app_id, rows=1, Extra=NULL`（无全表扫描、无 filesort）。
  - `loadCurrentAttachments`：`att` 为 `type=ref, key=ix_attachment_app_id, rows=1`，`ans` 为 `type=eq_ref, key=PRIMARY, rows=1`。
- **回滚与数据保护**：新增 [rollback-rereview.sql](rollback-rereview.sql) 幂等删除 3 张 Batch D 表及上述 2 个索引，保留全部核心表行与 `ix_comment_review` / `ix_app_pending_c` / `ix_app_processing_c`（3/3）。

### 2.4 必改项 4（P2）：统一 `it-COMMON` 适用范围

- **修复文件**：[ApprovalSnapshotService.java](../../../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalSnapshotService.java)
- **改动**：新增 `isApplicableWorkflow(workflowId)` 将 Batch D 校验、快照与复审路由统一收口至具备执行退回环节的 `it-OPERATION` 与 `it-OPERATION-PLUS`，排除无 `opwttask` 的 `it-COMMON`。
- **验证**：单元测试 `testApplicableWorkflowScopeExcludesCommon` + 端到端 `D-15`（`#51`，`it-COMMON` 在 `--rereview-enabled=true` 且附件缺失时正常通过，0 快照/0 审计）。

### 2.5 顺带清理项（P3）

1. **详情页复审原因可视化 + 防 XSS**：[commentRenderer.js](../../../../bocit-bdap/src/main/resources/static/js/commentRenderer.js) 在 `actionEvent == 'resubmit'` 且 `comment.remarks` 非空时以 `.text(comment.remarks)` 展示“系统说明：...”，由 [verify_rereview_ui.js](../../../../local/verify_rereview_ui.js) 在真实 Chrome 中验证可见且 `<img src=x onerror=...>` 按纯文本转义（`imgs=0, triggered=false`）。
2. **表结构与索引收敛**：[rereview.sql](../../../../local/rereview.sql) 移除与 `uk_app_snapshot_no` 重复的 `ix_snapshot_app_latest`（旧库升级时幂等 `DROP INDEX`），并将两张表的 `request_id` 统一为 `CHAR(36) CHARACTER SET ascii COLLATE ascii_bin`（旧库升级时幂等 `ALTER TABLE`）。
3. **`form_id` 一致性校验**：[ApprovalResubmitPolicy.java](../../../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalResubmitPolicy.java) `ApprovedSnapshot` 与 `loadLatestSnapshot()` 同时读取并校验 `form_id`，不匹配时 Fail-Closed 输出 `FORM_CHANGED:<old>-><new>`（`testFormIdMismatchFailsClosedIntoReReview` 验证）。
4. **显式配置声明与严格参数校验**：[application-local.yml](../../../../bocit-admin/src/main/resources/application-local.yml) 显式声明 `bocit.approval.rereview.enabled: false`；[run.py](../../../../local/run.py) 对非法 `--rereview-enabled=` 值（如 `yes`、`tru`、空串）抛出 `ValueError` 拒绝启动。

---

## 3. 全量验证与回归结果（全部退出码 `0`）

所有端到端验证均在全新独立临时目录（`BOCIT_DATA_DIR=E:\bocit_drw2_*`）下完成，测试结束后已停服并确认全部监听端口空闲。

| 类别 | 范围与实测摘要 | 原始证据 |
|---|---|---|
| 归档与单元测试 | `verify_archive.py` PASS；`bocit-bdap` **47/47**（含 20 项 `ResubmitRereviewTest`）；`boc-core-workflow` **10/10** | [unit-test-output.txt](unit-test-output.txt) |
| 参数校验与 D-1～D-15 全场景 | 非法 `--rereview-enabled` (`yes`/`tru`/`''`) 均抛 `ValueError`；默认关闭 `D-11` (`#1`)；启用态 `D-1~D-10`、`D-13` (`#46~#48` 上传文本注入 0/1/2 附件全拦截)、`D-14a/b` (`#49/#50` 驳回重传打通 vs 未重传续拦)、`D-15` (`#51` `it-COMMON` 收口 + 表结构 + `EXPLAIN`)；故障恢复 `D-12a/b` (`#53/#54`) | [d-rework-r2-verification-output.txt](d-rework-r2-verification-output.txt)、[disabled-results.json](disabled-results.json)、[rereview-results.json](rereview-results.json)、[recovery-d-results.json](recovery-d-results.json) |
| Playwright 真实浏览器 UI & XSS | 关闭态 `#2` 隐藏复审横幅；开启态 `#52` 横幅准确、空 `<input type="file">` 提交成功、详情页 `#comment-list` 展示 `系统说明：补充材料涉及关键变更...CRITICAL_FIELD_CHANGED:11`、XSS 注入测试 `triggered=false, imgs=0` | [ui-disabled.json](ui-disabled.json)、[ui-enabled.json](ui-enabled.json) |
| 500 行 `EXPLAIN` 与 DDL 回滚 | `loadCurrentAnswers` 与 `loadCurrentAttachments` 均为 `type=ref` 命中新索引；临时库双次 `rollback-rereview.sql` 删除 3 表 + 2 索引且保留核心表 `[60, 257, 361, 18]` 与 3/3 批次 C 索引；双次重装恢复空表结构 + 2 默认规则 + 2 索引（重装不找回历史快照/审计，删表前需备份） | [explain-output.txt](explain-output.txt)、[rollback-rereview.sql](rollback-rereview.sql) |
| 全量多批次回归 + 跨服务审计 | 常规（`verify_state` / `verify_workflow` / `verify_approval` / `verify_notifications`）、故障恢复（`verify_recovery` + `--ui`）、**A 批次**（`verify_short_tx --rounds 3`）、**B1 批次**（`verify_b1_rework` 全套）、**B2 批次**（`verify_b2 --b2-1`，19/19 提前办结）、**C 批次**（`verify_c_rework` 空库×2 + 跨重启持久回滚 + 旧库无损升级）全部通过；最终 `audit_notifications 1 138` 核对 **138 申请 / 415 完成回执 / 733 唯一通知，0 异常**；全部 40 份快照（除 D-9d 注入样本外）均为 `VERIFIED` 64-hex SHA-256 | [regression-output.txt](regression-output.txt) |
| 原生 LF 补丁验证 | 累计全量补丁（`d3ddf7b..HEAD`，15 文件）与二轮增量补丁（`2b54bfd..HEAD`，10 文件）在 `core.autocrlf=false` 干净基线克隆上均通过 `git apply --check rc=0`、`git apply rc=0`、0 空白告警与全部文件逐字节 SHA-256 一致 | [patch-check-output.txt](patch-check-output.txt) |

---

## 4. 一键复测与回退命令

在仓库根目录配合独立 `$env:BOCIT_DATA_DIR` 执行：

```powershell
# 1. 离线归档 + 57 项单元测试
python -X utf8 local/verify_archive.py
mvn.cmd -B -ntp -pl bocit-bdap -am "-Dtest=ApprovalStateTest,OwnershipShortTransactionTest,DuplicateFastStatusTest,RecoveryWorkerBoundedTest,DeferredJoinQueryTest,ResubmitRereviewTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-DfailIfNoTests=false" test
mvn.cmd -B -ntp -f boc-core-workflow/pom.xml test

# 2. 默认关闭态 + 常规回归
python -X utf8 local/run.py --build
python -X utf8 local/verify_rereview.py --mode disabled --out docs/approval/round2/d-rework-r2/disabled-results.json
python -X utf8 local/verify_state.py
python -X utf8 local/verify_workflow.py
python -X utf8 local/verify_approval.py
python -X utf8 local/verify_notifications.py
python -X utf8 local/run.py --stop

# 3. 显式启用态（D-1 ~ D-15 + Playwright UI/XSS）
$env:NODE_PATH = (Resolve-Path ".local\node_modules").Path
python -X utf8 local/run.py --rereview-enabled=true
python -X utf8 local/verify_rereview.py --mode enabled --out docs/approval/round2/d-rework-r2/rereview-results.json
# 对任意退回态单据 id 运行真实浏览器校验：node local/verify_rereview_ui.js enabled <id>
python -X utf8 local/run.py --stop

# 4. 故障恢复态 + D-12a/b
python -X utf8 local/run.py --recovery-test --rereview-enabled=true
python -X utf8 local/verify_rereview.py --mode recovery --out docs/approval/round2/d-rework-r2/recovery-d-results.json
python -X utf8 local/verify_recovery.py
python -X utf8 local/verify_recovery.py --ui
python -X utf8 local/run.py --stop
```

**回退说明**：
- 仅停用策略：移除 `--rereview-enabled=true`（或传 `--rereview-enabled=false`）重启即可无损恢复旧行为，无需删表。
- DDL 彻底回退：执行 [rollback-rereview.sql](rollback-rereview.sql) 移除 3 张 Batch D 表与 2 个新增索引；**注意删表后重装 `local/rereview.sql` 仅重建空表与 2 条默认种子，不恢复历史快照/审计/自定义规则，如需保留历史请先 `mysqldump` 备份。**

---

## 5. 交付附件清单

- 累计原生 LF 补丁（`d3ddf7b..HEAD`，15 文件）：[code-changes-since-d3ddf7b.diff](code-changes-since-d3ddf7b.diff)
- 二轮增量 LF 补丁（`2b54bfd..HEAD`，10 文件）：[rework-r2-changes-since-2b54bfd.diff](rework-r2-changes-since-2b54bfd.diff)
- 干净基线补丁校验日志：[patch-check-output.txt](patch-check-output.txt)
- DDL 与索引回滚脚本：[rollback-rereview.sql](rollback-rereview.sql)
- `EXPLAIN` 索引执行计划输出：[explain-output.txt](explain-output.txt)
- 离线归档与 57 项单元测试输出：[unit-test-output.txt](unit-test-output.txt)
- Batch D 二轮全场景、UI/XSS、数据库与 DDL 审计日志：[d-rework-r2-verification-output.txt](d-rework-r2-verification-output.txt)
- 常规 / 故障+UI / A / B1 / B2-1 / C 全量回归日志：[regression-output.txt](regression-output.txt)
- 原始 JSON 证据：[disabled-results.json](disabled-results.json)、[rereview-results.json](rereview-results.json)、[recovery-d-results.json](recovery-d-results.json)、[ui-disabled.json](ui-disabled.json)、[ui-enabled.json](ui-enabled.json)
