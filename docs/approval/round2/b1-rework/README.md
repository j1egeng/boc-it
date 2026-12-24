# B1 批次独立验收返工报告（B1-R1 / B1-R2）

- **返工起点**：在 C 返工提交 `4f1db39` 之上独立提交（验收原基线 `d815ae2f649665efe0fd7dbe2ea902f981c8e2ef`）
- **分支**：`codex/approval-query-experiments`
- **本返工范围**：仅修复 B1-R1（未完成操作号静默截断、用户隔离与存储失败降级）与 B1-R2（全载荷网络响应中断原号保留与未知态处理）；保留原有后端 B1 快路径、A 批短事务、B2 批有界补偿与租约接管、审批权限与通知一致性。

---

## 1. 问题根因分析

1. **B1-R1（未完成操作号丢失与截断）**：
   - `bocit-bdap/src/main/resources/static/js/approval.js:47` 的 `saveTracked()` 硬编码 `list.slice(0, 20)`，且 `renderBatchResult()` 逐项循环调用 `remember()`。后端 `ApprovalBatchService` 允许单批最多 100 条申请，导致 21 条合法 `PENDING` 批次刷新后即静默丢弃较早的未完成操作号（21→20、50→20、100→20）。
   - 存储键 `bocit.approval.tracked.v1` 未按当前登录用户隔离，同一浏览器标签页切换账号可能看到上一用户的待核对清单；写入 `sessionStorage` 异常被 `catch (e) {}` 静默吞掉，无降级留存手段。
2. **B1-R2（网络异常时操作号丢失与状态处理）**：
   - `approval.js:323` 的 `.fail()` 分支显式限制 `(!json && data && !(data instanceof FormData) && data.requestId)`，导致 JSON 批量请求（`processAll` / `claimAll`）、`FormData` 表单提交（`add` / `edit`）以及 `detailview.html` 的 URL-encoded 序列化审核表单字符串（`submit-check-form/...`）在响应中断时全部丢失已生成的 `requestId`。
   - `queryStatus()` 在接口异常或未找到记录时未将状态持久化为 `UNKNOWN`，单笔/批量轮询失败路径错误落回 `PENDING`。

---

## 2. 修改文件与具体职责

| 文件 | 职责 |
| --- | --- |
| `bocit-framework/src/main/java/com/bocit/framework/web/service/PermissionService.java` | 新增 `currentUserId()` 返回当前登录用户数字 ID（异常或未登录时返回 `null`，不暴露账号名、密码或会话凭据） |
| `bocit-admin/src/main/resources/templates/include.html` | 在通用 `footer` / `footer-without-layui` 片段注入 `var BOCIT_ACTOR_ID = [[${@permission.currentUserId()}]];`，使所有审批页面获得按用户隔离所需的非敏感数字标识 |
| `bocit-bdap/src/main/resources/static/js/approval.js` | 1）彻底移除 `slice(0, 20)` 静默截断，新增原子批量合并 `rememberMany()` / `forgetMany()`，支持任意单批及多批次 >100 累积留存，仅保留非敏感字段 `{requestId, appId, state, message, updatedAt}`，及时清理 `DONE`/`REJECTED`；2）按 `bocit.approval.tracked.v2.u<userId>` 隔离存储并自动清理旧未隔离键 `v1`；3）存储写入异常时启用内存降级副本、醒目告警 `#approval-storage-warning` 及可复制/导出的操作号文本框 `#approval-export-ids`；4）新增 `extractPendingRefs()` 统一从 JSON 数组、`FormData`、URL-encoded 字符串（`detailview.html`）与普通对象 4 类载荷提取 `{requestId, appId}`（绝不读取/存储表单内容、意见、附件或凭据），断网 `.fail()` 时全部标为 `UNKNOWN` 且禁止自动重提；5）批量轮询采用有界并发队列（最多 4 路 `GET /recovery/{id}`），查询中断/未找到转 `UNKNOWN`（绝不判成功），达上限保留 `PENDING` 并提示手动查询 |
| `local/verify_b1_rework_ui.js` | 真实 Chrome Playwright 回归脚本：覆盖真实 21 条 `PENDING` 刷新恢复与 `DONE` 清理、20/21/50/100 边界、多批累积 120 条、4 类载荷断网留存与敏感内容零泄露、查询中断/未找到/达上限、同标签跨用户隔离（`reviewer` vs `reviewer2`）及 `QuotaExceededError` 存储失败降级 |
| `local/verify_b1_rework.py` | 端到端编排脚本：通过 18085 转发器真实注入 21 条 `503` 验证刷新找回与恢复办结、执行全部 UI 套件并做 3 轮精确逐请求 `performance_schema.events_statements_history_long` SQL 追踪 |

---

## 3. 修复前后行为对比

| 验证项 | 修复前（`d815ae2`） | 修复后（B1 返工） |
| --- | --- | --- |
| 真实 21 条 `PENDING` 批量刷新 | 刷新后找回 20 条，丢 1 条（#149） | 刷新前 21 条、刷新后 **21/21 全集一致（丢失 0）**，1 次 POST；恢复后 `DONE` 21/21 自动清理 |
| 20 / 21 / 50 / 100 批量边界 | 丢 0 / 1 / 30 / 80 条 | 全部 **0 丢失**（20/21/50/100） |
| 多批次累积（65 + 55 = 120 条） | 最多留 20 条，丢 100 条 | 刷新后 **120/120 完整保留（丢失 0）** |
| 响应中断：JSON 批量 / `FormData` / 审核序列化串 / 普通对象 | 仅普通对象留 1 条，其余 3 类全丢 | **4 类载荷全部保留原操作号为 `UNKNOWN`**，0 自动重提，0 表单/意见泄露 |
| 查询中断 / 不存在 / 轮询达上限 | 失败时未持久化 `UNKNOWN` | 中断/未找到均保持 `UNKNOWN`（绝不判成功），达上限保持 `PENDING` 并停轮询，0 POST |
| 同标签页切换登录用户（`u2` → `u43` → `u2`） | 共用未隔离 `v1` 键，互相可见 | `reviewer2` 看到 0 条 `reviewer` 记录，切回后 `reviewer` 原 3 条完整恢复，**0 跨用户泄露** |
| `sessionStorage` 写入失败（`QuotaExceededError`） | 静默吞异常、丢失记录 | 内存保留全部 25 条，弹出降级警告与可复制文本框（含全部 25 个操作号） |

---

## 4. 自动化测试结果与数据库核对

全部测试在全新隔离 ASCII 目录（`BOCIT_DATA_DIR`）下运行，未污染 `.local/` 日常演示库，结束后全部服务与临时目录已清理。

### 4.1 B1 返工专项结果（`b1-rework-results.json` / `b1-rework-output.txt`）
- **真实 21 条 `PENDING` 批量（`#1..#21`）**：`postCount = 1`、`actorId = 2`、`trackedBeforeReload = 21`、`trackedAfterReload = 21`、`missingAfterReload = 0`、`exactSetMatch = true`；刷新时数据库 `RETRY = 21`，解除 503 后全部收敛 `DONE = 21`、`check` 意见 `21` 条、完成申请 `21` 笔（0 重复业务生效）；`real-cleanup` 逐条 `GET /recovery/{id}` 后 `afterQuery = 0`、`afterReload = 0`、`mutationPosts = 0`。
- **Chrome UI 边界/断网/隔离/存储降级套件**：
  - 边界 `20 / 21 / 50 / 100`：全部 `missing = 0`；
  - 多批累积 `65 + 55 = 120`：`afterReload = 120`、`missing = 0`；
  - 4 类载荷断网：`jsonBatch`（5/5 `UNKNOWN`, `posts=1`）、`formData`（1/1 `UNKNOWN`, `sensitiveLeaked=false`, `posts=1`）、`serializedForm`（1/1 `UNKNOWN`, `appId=77`, `sensitiveLeaked=false`, `posts=1`）、`plainObject`（1/1 `UNKNOWN`, `appId=88`, `posts=1`）；
  - 查询状态机：`afterAbort = UNKNOWN`、`afterNotFound = UNKNOWN`、`afterDoneReloadCount = 0`、`posts = 0`；
  - 轮询上限（`maxPolls=3`）：实际 `3` 次 GET 后停止，状态 `PENDING`，`posts = 0`；
  - 用户隔离：`reviewer(2)` vs `reviewer2(43)`，`crossUserLeak = 0`；
  - 存储失败降级：`inMemoryCount = 25`、`warningVisible = true`、`missingInExport = 0`。
- **精确逐请求 SQL 追踪（3 轮，`#22..#24`）**：每轮在首请求持有屏障期间发出 4 路并发重复请求，`events_statements_history_long` 记录到精确 **4 条** `bdap_recovery` `SELECT`（严格 `1.0 / req`，0 同步轮询）。

### 4.2 B1 原时延/并发/混合批量回归与 DB 审计（`b1-benchmark.json` / `b1-batch-ui.json`）
- **10×4 并发重复请求压测（`#25..#34`）**：首请求 P50 `2181.39 ms`，重复请求 **P50 `8.83 ms`、P95 `10.71 ms`、最大 `11.78 ms`**（远优于 ≤ 500 ms 要求），轮均 SQL `0.97 / req`、最高轮均 `1.00 / req`，每轮引擎仅执行 `1` 次；权限越权、指纹冲突、无延迟并发及 4 态混合批量浏览器用例全部 PASS。
- **B1 隔离库审计 `audit_notifications.py 1 40`**：40 笔申请全部办结、0 无效终态、80/80 历史任务与回执匹配、0 意见不一致、160/160 通知投递一致、0 过期或不可追溯提醒，**PASS**。

### 4.3 全量兼容回归（`regression-output.txt` / `b2-compat-b2-1.json`）
- `verify_archive.py`：PASS（8,156 历史样本与 30 行汇总无损）
- `bocit-bdap` 单元测试：**27/27 PASS**；`boc-core-workflow` 单元测试：**10/10 PASS**
- 隔离常规库 `verify_state`、`verify_workflow`、`verify_approval`、`verify_notifications` 与 `audit_notifications.py 1 28`（28 笔申请、79/79 回执、135/135 通知）：全 PASS
- 隔离故障库 `verify_recovery` 与 `verify_recovery --ui`：全 PASS
- B2 兼容性抽查 `verify_b2 --b2-1`：正常单 `19/19` 提前办结（P95 `2523.99 ms`，整批 `6773.97 ms`），PASS

---

## 5. 实际测试命令与退出码

```powershell
# 1. 历史归档与单元测试 -> 退出码 0
python -X utf8 local/verify_archive.py
mvn.cmd -B -ntp -pl bocit-bdap -am "-Dtest=ApprovalStateTest,OwnershipShortTransactionTest,DuplicateFastStatusTest,RecoveryWorkerBoundedTest,DeferredJoinQueryTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-DfailIfNoTests=false" test
mvn.cmd -B -ntp -f boc-core-workflow/pom.xml test

# 2. 隔离目录执行 B1 返工与原 B1 压测/UI/审计（设置 BOCIT_DATA_DIR 与 NODE_PATH） -> 退出码 0
python -X utf8 local/run.py --build --b1-test
python -X utf8 local/verify_b1_rework.py --out docs/approval/round2/b1-rework/b1-rework-results.json
python -X utf8 local/verify_b1.py --out docs/approval/round2/b1-rework/b1-benchmark.json
python -X utf8 local/verify_b1.py --ui --out docs/approval/round2/b1-rework/b1-batch-ui.json
python -X utf8 local/audit_notifications.py 1 40
python -X utf8 local/run.py --stop

# 3. 隔离目录执行常规 / 故障 / B2 兼容性回归 -> 退出码 0
python -X utf8 local/run.py
python -X utf8 local/verify_state.py
python -X utf8 local/verify_workflow.py
python -X utf8 local/verify_approval.py
python -X utf8 local/verify_notifications.py
python -X utf8 local/audit_notifications.py 1 28
python -X utf8 local/run.py --stop
python -X utf8 local/run.py --recovery-test
python -X utf8 local/verify_recovery.py
python -X utf8 local/verify_recovery.py --ui
python -X utf8 local/run.py --stop
python -X utf8 local/run.py --b2-test
python -X utf8 local/verify_b2.py --b2-1 --out docs/approval/round2/b1-rework/b2-compat-b2-1.json
python -X utf8 local/run.py --stop
```

---

## 6. 未解决问题、已知风险与回滚步骤

- **已知边界**：`sessionStorage` 作用域为单个浏览器标签页会话；若用户在未解决 `UNKNOWN`/`PENDING` 操作前关闭整个标签页，需依赖事先复制导出的操作号或后端管理员补偿面板找回。极端高容量单页累积（数千条）受浏览器 `sessionStorage` 5 MB 配额限制，超限时将自动切换至内存副本 + 导出文本框降级模式。
- **回滚步骤**：
  - 本次返工仅涉及前端模板/JS 与只读 `PermissionService.currentUserId()`，无任何数据库表结构变更，直接 `git revert <B1_REWORK_SHA>` 即可完整回退。

---

## 7. 证据文件清单

- `docs/approval/round2/b1-rework/b1-rework-results.json` & `b1-rework-output.txt`
- `docs/approval/round2/b1-rework/b1-benchmark.json` & `b1-batch-ui.json`
- `docs/approval/round2/b1-rework/b2-compat-b2-1.json` & `regression-output.txt`
- `docs/approval/round2/b1-rework/code-changes.diff`
