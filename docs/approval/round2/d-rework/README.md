# D 批次定向返工实施与复验报告

## 1. 基线、分支与定位

- **开发分支**：`codex/approval-resubmit-rereview`
- **A/B1/B2/C 已验收基线**：`d3ddf7b038cfb92bf99ad9189d1fdc49f3965e60`
- **返工起点（D 首轮提交）**：`20ef5225a6121ebce1b48a72b1a73695c666ac95`（历史证据保留在 `docs/approval/round2/d/`，未覆盖）
- **本轮证据目录**：`docs/approval/round2/d-rework/`
- **默认行为与启用方式**：
  - `bocit.approval.rereview.enabled` **默认值已改为 `false`**，保留原执行退回直达执行行为，未对未确认业务强行启用新策略。
  - 需启用补充材料复审策略时，显式传入 `--rereview-enabled=true`（或环境变量 `BOCIT_REREVIEW_ENABLED=true` / JVM 参数 `-Dbocit.approval.rereview.enabled=true`）。
- **未改动基线声明**：零 BPMN 改动、零 `boc-core-workflow` 改动、未新增未确认审批权限、未改动历史归档（`local/bench.py`、`local/task_indexes.sql`、`docs/performance/*`、`docs/approval/archive.md`）及 A / B1 / B2 / C 既有契约。

---

## 2. 缺陷根因与定向修复

### 2.1 P1：显式清空关键字段未落库，导致复审界面与后续快照保留旧值

- **根因**：`ApprovalForms.save()` 仅遍历客户端实际提交的 `cmd.answers` 并把显式空字符串 `""` 传入 `updateBdapFormQnAns`；但 `BdapFormQnAnsMapper.xml` 的 `updateBdapFormQnAns`（及 `insertBdapFormQnAns`）带有 `<if test="ansValue != null and ansValue != ''">`，跳过 `ans_value` 列而仅更新 `version` / `updated_time`，导致返回影响行数 `1` 未报错，数据库与后续快照仍保留旧权限值。
- **修复**：
  - [BdapFormQnAnsMapper.xml](../../../../bocit-bdap/src/main/resources/mapper/bdap/BdapFormQnAnsMapper.xml)：将 `insertBdapFormQnAns` 与 `updateBdapFormQnAns` 对 `ansValue` 的动态条件收紧为 `<if test="ansValue != null ">`。
  - **三态语义严格区分**：
    1. **未传字段**：`ApprovalForms.save()` 不遍历未提交键；其他调用方（如 `BdapFormQnAnsController`）未赋值的 `BdapFormQnAns.ansValue` 为 `null`，SQL 跳过 `ans_value` 列，**绝不会意外清空未传字段**。
    2. **显式空字符串 `""`**：必填字段仍由 `ApprovalForms.validate()` 拒绝（`"请填写必填项"`）；非必填字段写入 `ans_value = ''`，复审前数据库与详情页立即反映为空，审批通过后快照 `#2` 记录 `""` 而快照 `#1` 保持旧值，再次退回改回原值必触发 `CRITICAL_FIELD_CHANGED`。
    3. **有效文本**：正常落库并在复审比较时做 CRLF→LF 与 `trim()` 规范化。

### 2.2 P1：关键附件缺失/不可读时不再使用占位摘要，且在引擎推进前拦截

- **根因**：旧版 `ApprovalSnapshotService.fileDigest()` 在文件不存在或读取异常时拼装 `sha256("missing:" + filePath + ":" + size)` 作为占位摘要；快照与比较两端复用同一占位逻辑，导致持续缺失时两端占位值相等被误判为 `SUPPLEMENT_ONLY` 放行。
- **修复**：
  - [ApprovalResubmitPolicy.java](../../../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalResubmitPolicy.java)：
    - `AttachmentVersion` 增加显式核验状态：`VERIFIED`（仅真实文件字节 64 位十六进制 SHA-256 + 实时字节长度）、`MISSING`（`sha256 = null`）、`READ_ERROR`（`sha256 = null`）。
    - 彻底取消路径/大小伪摘要；`evaluate()` 对任意非 `VERIFIED` 关键附件（无论活体缺失、读取异常，还是快照自身未核验）一律 Fail-Closed 触发 `RE_REVIEW`（明确区分 `ATTACHMENT_MISSING:<qnId>`、`ATTACHMENT_READ_ERROR:<qnId>`、`SNAPSHOT_ATTACHMENT_UNVERIFIED:<qnId>`、`ATTACHMENT_CHANGED:<qnId>`）。
    - 新增 `findUnverifiableCriticalAttachments(...)` 统一校验关键（及未分类）上传项。
  - [ApprovalSnapshotService.java](../../../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalSnapshotService.java) & [ApprovalTransactions.java](../../../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalTransactions.java)：
    - **引擎推进前校验（`prepare()`）**：当策略启用且执行 `APPROVE_INDEX`（单审或批量审批）时，在 `recovery.enqueue()` 和调用工作流引擎之前执行 `verifyCriticalAttachmentsBeforeApprove()`；若任意关键附件 `MISSING` 或 `READ_ERROR`，直接抛出 `BusinessException` 回滚事务，**零 `bdap_operation`、零 `bdap_recovery`、零引擎推进、零虚假快照**。驳回（`action=1`）与关闭（`remove`）不受阻塞，文件恢复后原任务可继续审批通过。
    - **提交/恢复期间文件状态变化保护（`commit()`）**：若文件在 `prepare()` 校验通过且引擎推进之后、本地 `commit()` 之前消失或不可读，`captureApprovedSnapshot()` 抛出可重试的 `IOException`（非 `BusinessException`），触发 `RETRY_LOCAL_COMMIT`（持续缺失超限转 `MANUAL_LOCAL_COMMIT`），绝不写入不可核验快照；恢复文件后重试/重新入队通过引擎 `HISTORY_APPLIED` 完成 `HISTORY_REPAIRED`，生成 `VERIFIED` 快照且**零重复推进**。
  - **旧版占位摘要兼容策略**：对返工前可能已落库的旧快照（`status == null`）：
    1. 若旧快照记录的是真实文件 SHA-256 且当前磁盘文件存在且内容一致 -> `DIRECT_EXECUTION`（无损兼容）；
    2. 若旧快照记录的是旧 `missing:...` 占位哈希且磁盘文件仍缺失 -> 活体判定为 `MISSING` -> `ATTACHMENT_MISSING:<qnId>`（强制复审，绝不放行）；
    3. 若旧快照记录的是旧占位哈希且磁盘文件已补回 -> 真实字节 SHA-256 与占位哈希不等 -> `ATTACHMENT_CHANGED:<qnId>`（强制复审，复审通过后升级为新版 `VERIFIED` 快照）。

### 2.3 P2：启用范围治理与页面提示同步

- **默认安全策略**：`bocit.approval.rereview.enabled` 默认设为 `false`（保留原直达执行逻辑）；仅在显式启用配置（如 `--rereview-enabled=true`）下生效。
- **试运行/验收范围说明（显式启用时）**：
  - **适用业务与流程**：`bizId=2`（单级 `it-OPERATION`：`usertask2 checker`）与 `bizId=3`（多级 `it-OPERATION-PLUS`：`usertask2 lead -> usertask3 checker`），零 BPMN 修改。
  - **表单与白名单**：`form_id=1, form_version=1`，默认种子 `qn 1`（申请事项）=`CRITICAL/SCOPE`、`qn 2`（申请原因）=`SUPPLEMENT/EXPLANATION`；业务专属规则（`biz_id = app.bizId`）可覆盖表单默认规则（`biz_id = 0`）。
  - **Fail-Closed 例外处置**：未分类字段变更、表单版本升级、历史在途单缺快照、关键附件缺失/读取异常/同名同大小异内容，全部回流首级审批 `usertask2`（多级流程完整走完 `lead -> checker` 后才更新快照）。
- **页面提示同步**：[BdapAppController.java](../../../../bocit-bdap/src/main/java/com/bocit/bdap/controller/BdapAppController.java) 向退回页传递 `rereviewEnabled`；[edit.html](../../../../bocit-bdap/src/main/resources/templates/bdap/bdapApp/edit.html) 改为 `th:if="${appStatus == 'rt' and rereviewEnabled}"`，关闭开关时不展示复审承诺；开启时准确声明需满足“存在有效审批快照、表单版本未升级且关键附件可核验”条件。

---

## 3. 自动化验证、反例复测与全量回归结果

所有测试均在全新独立临时隔离目录（`BOCIT_DATA_DIR=E:\bocit_drw_*`）运行，零污染 `.local/` 日常演示库；测试结束后已停服并确认全部监听端口空闲。

### 3.1 离线归档与单元测试（全部退出码 `0`）

原始输出：[unit-test-output.txt](unit-test-output.txt)

| 校验项 | 用例数 | 结果 |
|---|---|---|
| `local/verify_archive.py` | 8,156 样本 / 30 汇总行 | PASS |
| `bocit-bdap` 单元测试（含扩充后 **15 项** `ResubmitRereviewTest`） | 42 / 42（0 失败 / 0 错误） | PASS |
| `boc-core-workflow` 单元测试 | 10 / 10（0 失败 / 0 错误） | PASS |

### 3.2 独立隔离库 Batch D 全场景与验收反例复测（全部退出码 `0`）

原始日志与结果：[d-rework-verification-output.txt](d-rework-verification-output.txt)、[disabled-results.json](disabled-results.json)、[rereview-results.json](rereview-results.json)、[recovery-d-results.json](recovery-d-results.json)

| 编号 / 脚本 | 实际申请号 | 验证重点与实测结果 | 退出码 |
|---|---|---|---|
| **D-11** (`--mode disabled`) | `#1` | 默认关闭态：`enabled=false`、退回页隐藏复审提示、改关键字段直达 `opwttask`、0 快照/0 审计、缺失附件不阻塞旧流程 | `0` |
| **验收脚本 `disabled.py`** | `#2` | `page still promises automatic review for a critical change: False`、`opwttask`、`0/0` 记录 | `0` |
| **D-1** | `#31` | 普通补充 + CRLF 空白规范化 -> `DIRECT_EXECUTION`，同流程实例，快照不变，退回页显示准确条件提示，历史 `02635` | `0` |
| **D-2** | `#32` | 关键权限/窗口变更 -> `RE_REVIEW`，驳回保留快照 `#1`，修改后重审通过写入 `#2` | `0` |
| **D-3a**（值级升级） | `#33` | 显式清空 `qn 11=""` -> 复审前 DB `[]` 且详情页无旧值 -> `#1` 保留旧值、`#2` 记录 `""` -> 二次退回恢复 `'只读权限'` 触发 `CRITICAL_FIELD_CHANGED:11` -> `#3` | `0` |
| **D-3b**（清空边界） | `#34` | 未传 `qn 11` 保留 `['保留权限']`；显式清空 `SUPPLEMENT qn 13=""` 实际落库 `[]` 且直达执行；必填 `qn 1='   '` 被拒且零副作用 | `0` |
| **D-4**（同名同大小异内容） | `#35` | `plan.txt` 15 字节 `plan-ver-1-AAAA` -> 15 字节 `plan-ver-2-BBBB` 触发 `ATTACHMENT_CHANGED:10` 并核对真实 SHA-256；二次不传附件直达执行 | `0` |
| **D-5** | `#36` | 多级 `it-OPERATION-PLUS`：初审 `lead` 不落快照、终审 `reviewer` 落 `#1`、连续 3 次退回与 `#1 -> #2` 演进 | `0` |
| **D-6** | `#37` | `bdap_form.version` `1->2` -> `FORM_VERSION_UPGRADED:1->2` -> 落库 v2 快照 | `0` |
| **D-7** | `#38` | 历史缺失快照 -> `MISSING_SNAPSHOT` -> 重审补齐后后续普通补充直达执行 | `0` |
| **D-8** | `#39` | 外部用户 `outside` 访问 `GET /rereview-audit` 被拒；2 路并发重提精确 1 胜 1 败 + 幂等重放无重复写入 | `0` |
| **D-9a**（首次批准前缺失） | `#40` | 首次审批前移走关键附件 -> 审批在引擎前被明确拒绝（`关键附件不可核验...MISSING`），`bdap_recovery=0`、`bdap_operation=0`、快照 `0`；恢复文件后审批通过写 `VERIFIED` 快照 `#1` | `0` |
| **D-9b**（批准后缺失+持续不可读+补回） | `#41` | 批准后移走附件 -> 重提触发 `ATTACHMENT_MISSING:10` -> 缺失期间复审通过被引擎前拒绝（快照停留在 `#1`，零伪快照 `#2`）-> 补回原件通过生成 `VERIFIED` 快照 `#2` -> 再次普通补充直达执行 | `0` |
| **D-9c**（真实 `READ_ERROR`） | `#42` | 目录占据附件路径 -> `ATTACHMENT_READ_ERROR:10` 且审批被拒（含 `READ_ERROR`），恢复文件后办结 | `0` |
| **D-9d**（旧占位快照兼容） | `#43` | 注入 `status=null` 旧 `missing:...` 占位哈希 -> 真实文件恢复后触发 `ATTACHMENT_CHANGED:10` 并升级为 `VERIFIED` 快照 `#2` | `0` |
| **D-10** + **验收脚本 `rules.py`** | `#44/#45`、`#47/#48` | 业务专属覆盖（`CRITICAL_FIELD_CHANGED:13`）与未分类字段变更（`UNCLASSIFIED_FIELD_CHANGED:13`）均触发复审 | `0` |
| **验收脚本 `repeat-clear.py`** | `#46` | 显式清空落库 `[]`、快照 `#2` 为 `""`、恢复旧值触发 `CRITICAL_FIELD_CHANGED:11` 回 `usertask2` | `0` |
| **D-12a** + **验收脚本 `recover-d.py`** | `#49`、`#51` | 重提与复审双回执超时 -> `HISTORY_REPAIRED`，每次 `completeTask=1`，重放安全，1 审计 / 2 快照 | `0` |
| **D-12b**（恢复重试期间文件丢失） | `#50` | `prepare()` 与引擎推进完成后移走附件 -> 重试触发 `RETRY_LOCAL_COMMIT`（0 伪快照、不误进执行、`completeTask=1`）-> 补回文件后重试 `HISTORY_REPAIRED` 写入 `VERIFIED` 快照 `#1`（事件序列完整留存） | `0` |

### 3.3 全量多模式回归、独立数据库审计与 DDL 回滚演练（全部退出码 `0`）

原始日志：[regression-output.txt](regression-output.txt)、[d-rework-verification-output.txt](d-rework-verification-output.txt)

- **常规模式（默认关闭态）**：`verify_state.py`、`verify_workflow.py`、`verify_approval.py`、`verify_notifications.py`（`#3~#30`）全通过。
- **故障恢复模式（`--recovery-test --rereview-enabled=true`）**：`verify_recovery.py`、`verify_recovery.py --ui`（`#52~#57`，Playwright `POSTs 1, status reads 2`）全通过。
- **独立数据库与快照完整性审计（`#1~#57`）**：
  - `audit_notifications.py 1 57`：57 申请（53 办结、4 关闭、0 异常终态）、241/241 操作与回执、0 评论异常、395/395 唯一通知卡片。
  - 7 项独立完整性指标全为 `0`：`non_terminal_apps=0`、`orphan_instances=0`、`duplicate_receipts=0`、`uncleared_recovery=0`、`live_tasks=0`、`remaining_triggers=0`、`extra_final_events=0`。
  - 扫描全部 40 份 `bdap_approved_snapshot`（除 `D-9d` 人为注入的 `snapshot_no=1` 兼容样本外）：100% 均为 `status='VERIFIED'` 与真实 64 位 SHA-256。
- **临时库 DDL 回滚与重装演练**：克隆 `bocit_local` 至独立临时库 `d_rework_ddl_dryrun`，连续执行两次 `rollback-rereview.sql` 后核心表行数 `[57, 239, 9]` 100% 保留、3 张 D 表清零；连续执行两次 `local/rereview.sql` 后恢复空表结构与 2 条默认种子（`[0, 0, 2]`），**确认重装不会找回原有 40 份历史快照、26 条审计和自定义规则**。
- **B1 & B2 回归 + 全库最终审计（`#1~#105`）**：
  - `verify_b1_rework.py`（`#58~#85`，含 `querySeq` 500/1000/1500 清零、自动办结刷新 ×2、真实 21 条 PENDING 恢复、乱序 ×2、UI 边界套件、3 轮 `1.0 SQL/req`）全通过。
  - `verify_b2.py --b2-1`（`#86~#105`，19/19 正常任务在慢任务释放前办结，`P50=1506.59ms`, `P95=1900.22ms`）全通过。
  - 最终 `audit_notifications.py 1 105`：**105 申请（101 办结、4 关闭）、337/337 完成回执、587/587 唯一通知卡片、0 异常**。

---

## 4. 可执行启停、验证与回退命令

所有测试命令均在仓库根目录使用独立临时目录（`$env:BOCIT_DATA_DIR='E:\bocit_d_verify'`）执行：

```powershell
# 1. 离线归档与 52 项单元测试
python -X utf8 local/verify_archive.py
mvn.cmd -B -ntp -pl bocit-bdap -am "-Dtest=ApprovalStateTest,OwnershipShortTransactionTest,DuplicateFastStatusTest,RecoveryWorkerBoundedTest,DeferredJoinQueryTest,ResubmitRereviewTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-DfailIfNoTests=false" test
mvn.cmd -B -ntp -f boc-core-workflow/pom.xml test

# 2. 默认关闭态启动与验证（bocit.approval.rereview.enabled=false）
python -X utf8 local/run.py --build
python -X utf8 local/verify_rereview.py --mode disabled --out docs/approval/round2/d-rework/disabled-results.json
python -X utf8 local/verify_state.py
python -X utf8 local/verify_workflow.py
python -X utf8 local/verify_approval.py
python -X utf8 local/verify_notifications.py
python -X utf8 local/run.py --stop

# 3. 显式启用复审策略验证（D-1 ~ D-10）
python -X utf8 local/run.py --rereview-enabled=true
python -X utf8 local/verify_rereview.py --mode enabled --out docs/approval/round2/d-rework/rereview-results.json
python -X utf8 local/run.py --stop

# 4. 故障恢复态 + 复审策略验证（D-12a/b + 核心恢复 + 浏览器回调）
$env:NODE_PATH = (Resolve-Path ".local\node_modules").Path
python -X utf8 local/run.py --recovery-test --rereview-enabled=true
python -X utf8 local/verify_rereview.py --mode recovery --out docs/approval/round2/d-rework/recovery-d-results.json
python -X utf8 local/verify_recovery.py
python -X utf8 local/verify_recovery.py --ui
python -X utf8 local/audit_notifications.py 1 57
python -X utf8 local/run.py --stop
```

### 回退步骤与数据保护提醒

1. **停用策略（零数据损失，无需删表）**：移除 `--rereview-enabled=true`（或显式传入 `--rereview-enabled=false`）重启即可回退到原有直达执行逻辑，历史快照与审计表完整保留。
2. **代码回退**：在分支上回退 D 批次提交并重新构建 WAR。
3. **DDL 清理注意事项**：执行 [rollback-rereview.sql](../d/rollback-rereview.sql) 仅删除 `bdap_resubmit_audit`、`bdap_approved_snapshot`、`bdap_field_review_rule` 三张表，不影响任何业务核心表；**但删表后重新运行 `local/rereview.sql` 只能重建空表结构和 2 条默认规则，无法找回历史快照、审计记录和自定义规则。如需保留历史数据，删表前务必先做 `mysqldump` 备份并演练恢复。**

---

## 5. 原生补丁与交付附件

补丁均由 Git 原生二进制输出生成，并在独立 `core.autocrlf=false` 干净基线克隆上通过 `git apply --check`（退出码 `0`）、`git apply`（退出码 `0`）以及全部文件逐字节 SHA-256 一致性校验（详见 [patch-check-output.txt](patch-check-output.txt)）：

- 累计全量代码补丁（`d3ddf7b..HEAD`，11 个代码/映射/模板/脚本文件）：[code-changes-since-d3ddf7b.diff](code-changes-since-d3ddf7b.diff)
- 本轮增量返工补丁（`20ef522..HEAD`，9 个变更文件）：[rework-changes-since-20ef522.diff](rework-changes-since-20ef522.diff)
- 干净基线补丁应用校验日志：[patch-check-output.txt](patch-check-output.txt)
- 离线归档与 52 项单元测试日志：[unit-test-output.txt](unit-test-output.txt)
- Batch D 返工全场景与数据库/DDL 审计日志：[d-rework-verification-output.txt](d-rework-verification-output.txt)
- 全量多模式回归日志：[regression-output.txt](regression-output.txt)
- 原始 JSON 结果：[disabled-results.json](disabled-results.json)、[rereview-results.json](rereview-results.json)、[recovery-d-results.json](recovery-d-results.json)
