# D 批次（补充材料复审）实施与验收报告

## 1. 基线与定位

- **开发分支**：`codex/approval-resubmit-rereview`
- **基线提交**：`d3ddf7b038cfb92bf99ad9189d1fdc49f3965e60`（已完成 A / B1 / B2 / C 全部独立验收）
- **实现策略**：**零 BPMN 改动（Zero-BPMN）服务端强制路由策略**。直接复用现有 `it-OPERATION.bpmn` 与 `it-OPERATION-PLUS.bpmn` 中 `usertask1 -> exclusivegateway6` 的既有双分支（`check="3"` 直达执行节点 `opwttask`；`check="2"` 重置 `supplement=false` 并回流首级审批节点 `usertask2`），无需修改 BPMN XML 或 `boc-core-workflow` 引擎。
- **特性开关**：`bocit.approval.rereview.enabled`（默认 `true`；设为 `false` 时立即降级回原直达执行逻辑且不查询新增表）。
- **基线保护声明**：未修改任何 `.bpmn` 文件、`boc-core-workflow` 代码、一至七阶段归档文件（`local/bench.py`、`local/task_indexes.sql`、`docs/performance/*`、`docs/approval/archive.md`）以及已验收的 A / B1 / B2 / C 契约。

### 修改与新增文件清单

| 文件 | 类型 | 职责 |
|---|---|---|
| `local/rereview.sql` | 新增 | 幂等建表脚本：`bdap_field_review_rule`、`bdap_approved_snapshot`、`bdap_resubmit_audit` 及 `form_id=1, v1` 默认规则种子（`qn 1` 关键、`qn 2` 普通补充） |
| `local/run.py` | 修改 | 在 `migrate_approvals()` 中追加执行 `local/rereview.sql`（位于 `notifications.sql` 之后，全库初始化与重启均幂等） |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalResubmitPolicy.java` | 新增 | 纯函数式、Fail-Closed 的规范化与差异判定引擎（字段级、附件 SHA-256 级、表单版本升级、缺失快照） |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalSnapshotService.java` | 新增 | 事务内读写审批快照、解析生效规则、判定退回重提路由、写入 `bdap_resubmit_audit` 与提供脱敏审计视图（含 `enabled=false` 无库查询兜底） |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalIntent.java` | 修改 | 增加可空序列化字段 `resubmitRoute`、`baselineSnapshotNo`、`resubmitReasons` 以在恢复队列与提交阶段透传路由判定 |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalTransactions.java` | 修改 | 在 `prepare()` 行锁内对 `RESUBMIT && RETURNED` 执行服务端路由强制判定；在 `commit()` 原子记录复审审计/系统备注，并仅在 `APPROVE_INDEX` 推进至 `opwttask` 时落库最新生效审批快照 |
| `bocit-bdap/src/main/java/com/bocit/bdap/controller/BdapAppController.java` | 修改 | 新增只读审计端点 `GET /bdap/bdapApp/rereview-audit/{appId}`，受 `access.readable(appId)` 权限保护 |
| `bocit-bdap/src/main/resources/templates/bdap/bdapApp/edit.html` | 修改 | 在 `appStatus == 'rt'` 退回修改页补充非侵入式复审提示文案 |
| `bocit-bdap/src/test/java/com/bocit/bdap/service/ResubmitRereviewTest.java` | 新增 | 8 项单元测试覆盖全部策略分支与规范化/顺序确定性 |
| `local/verify_rereview.py` | 新增 | 独立隔离库 D-1～D-8 全场景端到端自动化验证脚本 |
| `docs/approval/round2/d/rollback-rereview.sql` | 新增 | 独立幂等 DDL 回滚脚本（仅删除 3 张 Batch D 新增表，不触碰任何既有业务表与索引） |

---

## 2. 业务规则与决策矩阵

### 2.1 字段敏感度分级与作用域

- 规则表：`bdap_field_review_rule(biz_id, form_id, form_version, form_qn_id, impact_level, category)`。
- 仅比对**申请人区块**字段（`bdap_form_sec.perms IS NULL`），自动排除审批人与执行人意见区字段。
- 加载顺序：先加载表单级默认规则（`biz_id = 0`），再叠加当前业务专属规则（`biz_id = app.bizId`）。
- 默认种子（`form_id=1, form_version=1`）：
  - `qn 1`（`申请事项`）-> `CRITICAL / SCOPE`（变更必复审）
  - `qn 2`（`申请原因`）-> `SUPPLEMENT / EXPLANATION`（仅补充说明允许直达执行）
- 端到端验证扩展字段（在隔离库验证期间注册）：`qn 10`（变更方案附件，`CRITICAL/ATTACHMENT`）、`qn 11`（权限范围，`CRITICAL/PERMISSION`）、`qn 12`（执行窗口，`CRITICAL/EXEC_WINDOW`）、`qn 13`（补充备注，`SUPPLEMENT/EXPLANATION`）。

### 2.2 最近一次生效审批快照不变量

- 写入时机：仅当 `ApprovalTransactions.commit()` 中 `intent.action == APPROVE_INDEX` 且引擎回执 `receipt.getTask()` 为 `"opwttask"` 时原子写入 `bdap_approved_snapshot`（按 `request_id` 唯一键幂等）。
  - 单级流程（`it-OPERATION`）：`usertask2 (checker)` 通过进入 `opwttask` 时落库快照。
  - 多级流程（`it-OPERATION-PLUS`）：`usertask2 (lead)` 部分通过进入 `usertask3` **不**落库快照；仅最终 `usertask3 (checker)` 通过进入 `opwttask` 时落库快照。
  - 驳回（`REJECT`）、执行退回（`RETURN`）、仅普通补充（`DIRECT_EXECUTION`）均**不**更新审批快照；多次退回后重新审批通过时 `snapshot_no` 递增（`#1 -> #2 -> ...`），后续退回重提始终与**最新有效审批快照**比对。

### 2.3 规范化与 Fail-Closed 路由决策表

- 文本规范化：`\r\n` / `\r` 统一为 `\n` 并 `trim()`，防止跨平台换行或首尾空白触发误报。
- 附件比对：按 `form_qn_id` 比较附件版本序列 `[{name, size, sha256}]`（基于真实文件字节计算 SHA-256），同名不同内容替换必然检出。
- 客户端提交 `POST /bdap/bdapApp/edit/3` 时，服务端在 `prepare()` 持有申请行锁期间计算决策并**忽略客户端意图强制覆盖 `engineCheck`**：

| 场景 / 变更条件 | 判定原因编码（`reasons_json`） | 路由决策 | `engineCheck` | 目标节点 | 快照变化 |
|---|---|---|---|---|---|
| 仅变更 `SUPPLEMENT` 字段（或无实质变更、仅空白/换行变化）且附件未变、版本一致 | `["SUPPLEMENT_ONLY"]` | `DIRECT_EXECUTION` | `"3"` | `opwttask`（同流程实例） | 不变 |
| 修改任意 `CRITICAL` 文本字段 | `["CRITICAL_FIELD_CHANGED:<qnId>"]` | `RE_REVIEW` | `"2"` | `usertask2`（回流复审） | 复审通过进入 `opwttask` 后递增 |
| 清空原已填写的 `CRITICAL` 字段 | `["CRITICAL_FIELD_CLEARED:<qnId>"]` | `RE_REVIEW` | `"2"` | `usertask2` | 复审通过进入 `opwttask` 后递增 |
| 修改未登记规则的字段（Fail-Closed） | `["UNCLASSIFIED_FIELD_CHANGED:<qnId>"]` | `RE_REVIEW` | `"2"` | `usertask2` | 复审通过进入 `opwttask` 后递增 |
| 新增或替换附件（非显式 `SUPPLEMENT` 上传项，含同名不同 SHA-256） | `["ATTACHMENT_CHANGED:<qnId>"]` | `RE_REVIEW` | `"2"` | `usertask2` | 复审通过进入 `opwttask` 后递增 |
| `bdap_form.version` 与最新快照不一致 | `["FORM_VERSION_UPGRADED:<old>-><new>"]` | `RE_REVIEW` | `"2"` | `usertask2` | 复审通过进入 `opwttask` 后递增 |
| 历史在途单缺失审批快照（Fail-Closed） | `["MISSING_SNAPSHOT"]` | `RE_REVIEW` | `"2"` | `usertask2` | 复审通过后补齐 `#1` |
| 非执行退回（`REJECTED` 状态 `edit/2`） | 不走退回补充判定 | 原有重提流程 | `"2"` | `usertask2` | 不变 |

---

## 3. 自动化验证与回归结果

### 3.1 离线归档与单元测试（全部退出码 `0`）

原始日志：[unit-test-output.txt](unit-test-output.txt)

| 校验项 | 用例数 | 结果 |
|---|---|---|
| `local/verify_archive.py`（历史归档完整性保护） | 8,156 样本 / 30 汇总行 | PASS |
| `bocit-bdap` 单元测试（含 8 项新增 `ResubmitRereviewTest`） | 35 / 35（0 失败 / 0 错误） | PASS |
| `boc-core-workflow` 单元测试 | 10 / 10（0 失败 / 0 错误） | PASS |

### 3.2 Batch D 独立隔离库全场景验收（D-1～D-8 + 审计 + 回滚演练）

原始结果：[rereview-results.json](rereview-results.json)、[d-verification-output.txt](d-verification-output.txt)

| 用例 | 覆盖内容 | 实测结果 |
|---|---|---|
| **D-1** (`#1`) | 普通补充（仅改 `SUPPLEMENT` 字段 + 关键字段空白/CRLF 差异，附件未变）+ 退回页复审提示检查 | `DIRECT_EXECUTION` (`check=3`)，直达 `opwttask`，同流程实例，快照保持 `#1`，历史 `02635` — **PASS** |
| **D-2** (`#2`) | 客户端提交 `edit/3` 同时篡改权限(`11`)与执行窗口(`12`)；复审驳回后快照保留，改后通过写入快照 `#2` | `RE_REVIEW` (`["CRITICAL_FIELD_CHANGED:11","CRITICAL_FIELD_CHANGED:12"]`)，驳回后 `snapshotCount=1`，再通过后 `snapshotCount=2` — **PASS** |
| **D-3** (`#3`) | 清空原已填写的关键字段 `11` | `RE_REVIEW` (`["CRITICAL_FIELD_CLEARED:11"]`)，重审通过后写入快照 `#2` — **PASS** |
| **D-4** (`#4`) | 同名 `plan.txt` 不同内容替换触发复审；二次退回不改附件直接普通补充 | 首次 `RE_REVIEW` (`["ATTACHMENT_CHANGED:10"]`)；二次 `DIRECT_EXECUTION` (`["SUPPLEMENT_ONLY"]`) — **PASS** |
| **D-5** (`#5`) | 多级 `it-OPERATION-PLUS`：初审 `lead` 不落快照、终审 `reviewer` 落 `#1`；连续 3 次退回覆盖普通补充->关键变更复审落 `#2`->基于 `#2` 普通补充 | 3 次退回决策依次为 `DIRECT_EXECUTION(#1)` -> `RE_REVIEW(#1)` -> `DIRECT_EXECUTION(#2)` — **PASS** |
| **D-6** (`#6`) | 表单版本 `bdap_form.version` 从 `1` 升级到 `2` 后即使仅普通补充 | `RE_REVIEW` (`["FORM_VERSION_UPGRADED:1->2"]`)，复审通过后落库 `form_version=2` 快照 — **PASS** |
| **D-7** (`#7`) | 模拟历史在途单缺失快照（删除快照记录）后执行普通补充 | `RE_REVIEW` (`["MISSING_SNAPSHOT"]`)，复审通过补齐 `#1` 后再次普通补充正常 `DIRECT_EXECUTION` — **PASS** |
| **D-8** (`#8`) | 外部无权限用户 `outside` 访问 `GET /rereview-audit/{appId}`；2 路并发重提竞争 + 胜出 `requestId` 幂等重放 | `outside` 被拒；并发精确 1 胜 1 败；幂等重放无重复审计与重复提交 — **PASS** |
| **跨服务与通知审计** | `audit_notifications.py 1 8` | 8/8 申请、58/58 操作与回执、0 评论异常、88/88 通知卡片、0 失配 — **PASS** |
| **DDL 回滚与重启恢复** | `rollback-rereview.sql` 幂等执行 2 次 -> 停机 -> 重启 `local/run.py` | 3 张新表清零、核心表行数 `bdap_app=8 / bdap_comment=58 / bdap_attachment=3` 100% 保留；重启后 3 张新表完整恢复 — **PASS** |

### 3.3 全量多模式非回归验证（独立隔离库）

原始日志：[regression-output.txt](regression-output.txt)

| 模式 | 验证脚本 | 结果摘要 | 退出码 |
|---|---|---|---|
| 常规模式 | `verify_state.py` | 转办、混合批量、退回与关闭全部通过 | `0` |
| 常规模式 | `verify_workflow.py` | `0132`、`02635`、`01321225` 全部通过（未修改任何旧断言） | `0` |
| 常规模式 | `verify_approval.py` | 权限矩阵、10/10 并发竞争、多级重审、批量归属全部通过 | `0` |
| 常规模式 | `verify_notifications.py` + `audit_notifications.py 1 28` | `#23~#28` 全场景 + 28 单 / 79 操作 / 135 通知卡片 0 异常 | `0` |
| 故障恢复模式 (`--recovery-test`) | `verify_recovery.py` + `verify_recovery.py --ui` | 丢失启动/完成、本地提交失败、人工队列、Playwright 回调 (`POSTs 1, reads 2`) 全部通过 | `0` |
| B1 模式 (`--b1-test`) | `verify_b1_rework.py` | `querySeq` 500/1000/1500 清零、自动办结刷新 ×2、真实 21 条 PENDING 刷新恢复 `missing=0`、乱序响应 ×2、UI 边界全套、3 轮 `1.0 SQL/req` 全部通过 | `0` |
| B2 模式 (`--b2-test`) | `verify_b2.py --b2-1` | 有界隔离池 `19/19` 正常任务在慢任务释放前办结 (`P50=1553.23ms`, `P95=1939.86ms`) | `0` |

---

## 4. 复测命令

均在仓库根目录执行，使用独立临时 `BOCIT_DATA_DIR`（避免污染 `.local/` 日常演示库）：

```powershell
# 1. 归档校验与单元测试
python -X utf8 local/verify_archive.py
mvn.cmd -B -ntp -pl bocit-bdap -am "-Dtest=ApprovalStateTest,OwnershipShortTransactionTest,DuplicateFastStatusTest,RecoveryWorkerBoundedTest,DeferredJoinQueryTest,ResubmitRereviewTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-DfailIfNoTests=false" test
mvn.cmd -B -ntp -f boc-core-workflow/pom.xml test

# 2. 独立隔离库 Batch D 全场景 + 通知审计（需先设置 $env:BOCIT_DATA_DIR='E:\bocit_d_verify'）
python -X utf8 local/run.py --build
python -X utf8 local/verify_rereview.py --out docs/approval/round2/d/rereview-results.json
python -X utf8 local/audit_notifications.py 1 8
python -X utf8 local/run.py --stop

# 3. 常规 / 故障恢复 / B1 / B2 回归（独立 BOCIT_DATA_DIR，UI 测试需设置 NODE_PATH=.local\node_modules）
python -X utf8 local/run.py
python -X utf8 local/verify_state.py
python -X utf8 local/verify_workflow.py
python -X utf8 local/verify_approval.py
python -X utf8 local/verify_notifications.py
python -X utf8 local/audit_notifications.py 1 28
python -X utf8 local/run.py --stop
```

---

## 5. 已知边界与风险

1. **新表单字段规则维护**：本批次默认采用 Fail-Closed 策略；若运营新增表单问题但尚未在 `bdap_field_review_rule` 登记，修改该字段将自动触发复审（`UNCLASSIFIED_FIELD_CHANGED`），不会静默放行，但需在上线新表单版本时同步维护字段分级表。
2. **重新上传相同附件**：现有 `ApprovalForms.save()` 对每次上传均追加新 `bdap_attachment` 记录，因此即使申请人重新上传字节完全相同的附件，附件版本列表长度仍会增加并保守触发 `ATTACHMENT_CHANGED`；不重传附件时保持不变并允许 `DIRECT_EXECUTION`。
3. **本地启动脚本迁移行为**：与 `notifications.sql` / `recovery.sql` 一致，`local/run.py` 启动时幂等执行 `local/rereview.sql`。因此若需永久移除 3 张新增表并保持跨重启不恢复，应先回退代码提交（或移除 `local/run.py` 调用）再执行 `rollback-rereview.sql`；若仅需应急关闭复审判定，使用运行时参数即可。

---

## 6. 回滚步骤

1. **应急运行时关闭（零停机数据改动）**：启动参数设置 `--bocit.approval.rereview.enabled=false`（或 `-Dbocit.approval.rereview.enabled=false`）。所有退回重提将直接按原逻辑走 `check="3"` 直达执行，且不写入快照/审计表；`GET /rereview-audit/{appId}` 安全返回 `enabled=false` 空视图。
2. **代码回退**：在分支上执行 `git revert <Batch-D-Commit-SHA>` 并重新构建 WAR。
3. **DDL 清理（可选，幂等、不伤业务数据）**：在 `bocit_local` 库执行 [rollback-rereview.sql](rollback-rereview.sql)，安全删除 `bdap_resubmit_audit`、`bdap_approved_snapshot`、`bdap_field_review_rule` 三张新增表。

---

## 7. 交付附件

- 代码差异补丁：[code-changes.diff](code-changes.diff)
- DDL 回滚脚本：[rollback-rereview.sql](rollback-rereview.sql)
- 原始单元测试输出：[unit-test-output.txt](unit-test-output.txt)
- Batch D 原始场景结果 JSON：[rereview-results.json](rereview-results.json)
- Batch D 原始执行与回滚演练日志：[d-verification-output.txt](d-verification-output.txt)
- 全量多模式回归日志：[regression-output.txt](regression-output.txt)
