# 二次优化 B1 批 · 同号重复请求快速返回与批量状态查询（交接与自测证据）

本批次以已验收的 A 批提交 `9a0a5278390fb0f81484b6b1ae04789a2e99c549` 为基线，仅实施 B1 批改造：消除同号重复请求在原请求阻塞期间的 `80 × 50ms` 同步轮询等待，将单次重复请求降为非锁定快路径单次状态查询并立刻返回原操作状态（`DONE` / `PENDING` / `MANUAL`），同时完善前端 `approval.js` 的单笔与批量逐项状态展示、按原号查询进度及操作号持久化找回机制。未实施 B2、C、D 批次，未改写历史归档，未合并 `main`，未推送 GitHub。

## 1. 代码定位与影响范围

| 项目 | 说明 |
| --- | --- |
| 分支 | `codex/approval-fast-duplicate-status` |
| 基线提交 | `codex/approval-short-transactions` (`9a0a5278390fb0f81484b6b1ae04789a2e99c549`) |
| 源码差异 | [code-changes.diff](code-changes.diff)（亦可通过 `git diff 9a0a5278390fb0f81484b6b1ae04789a2e99c549..HEAD -- bocit-bdap local/run.py local/verify_approval.py` 审查） |
| 数据库 DDL 变更 | 无（零新增表、列、索引） |
| 契约与兼容性 | 首次受理的正常请求保持原有同步成功返回（`code=0, data=appId`）；仍在处理或等待重试的同号重复请求立刻返回 `PendingApprovalException("PENDING", requestId, ...)`（`code=301, state="PENDING", requestId=...`），人工核对态返回 `state="MANUAL"`，已完成返回 `code=0, data=appId`；`ApprovalBatchService` 仍返回逐项 `items` 与兼容旧版 `data` 失败映射；`/it/bdap/bdapApp/recovery/{requestId}` 权限控制不变 |
| 在途任务/历史数据迁移 | 无影响，无需数据迁移 |
| 配置默认值 | 无新增线上配置项；`local/run.py` 仅新增本机测试启动模式 `--b1-test`（`18085` 转发、读超时 `6000ms`），常规、`--recovery-test`、`--short-tx-test` 模式不变 |

### 涉及文件与职责

| 文件 | 变更类型 | 职责 |
| --- | --- | --- |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/PreparedOperation.java` | 新增 | 区分持久准备结果：`NEW`（首次新受理）、`DONE`（已完成）、`EXISTING`（已在 `bdap_recovery` 中处理/重试/人工） |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/RecoveryStore.java` | 修改 | 新增轻量主键单查 `stateOf(requestId)`（仅查 `state, app_id`）；`enqueue` 写入 2 秒初始宽限 `due_at` 并提供 `acquireInitial(requestId)`，避免后台 1 秒扫描器在首笔提交的毫秒窗口内抢占，同时保留崩溃后 2 秒自动接管能力 |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalTransactions.java` | 修改 | 新增非锁定只读快路径 `lookupExistingOperation(requestId, actorId, digest)`（核对本人与指纹后直接返回 `DONE` 或单查 `stateOf` 返回 `EXISTING`）；`prepare()` 改返 `PreparedOperation`，并发同毫秒到达时也在锁定后按 `stateOf` 精准返回 `DONE`/`EXISTING` |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalService.java` | 修改 | 移除 `for (int i = 0; i < 80; i++) Thread.sleep(50)` 同步轮询循环；同号重复请求直接返回原状态且不调用 `attempt`/不消耗重试额度；首次新受理请求同步执行 `attempt(id, true)`，成功直接返回 `appId`，失败仅查一次 `stateOf(id)` 返回 `PENDING`/`MANUAL` |
| `bocit-bdap/src/main/resources/static/js/approval.js` | 修改 | 批量接口返回 `items` 时不再仅看顶层错误码，新增逐项结果面板 `#approval-batch-panel` 清晰区分 `成功(DONE) / 待查(PENDING) / 人工(MANUAL) / 拒绝(REJECTED) / 待核对(UNKNOWN)`，逐项提供「查原号进度」（仅 `GET /recovery/{requestId}`），严禁整批自动重提；单笔与批量待查/人工项写入 `sessionStorage`（仅存非敏感元数据）并渲染 `#approval-tracked-panel`，轮询中断、达上限或刷新页面后仍可找回原操作号并手动查询；严格校验 `result.code === 0` 不把 HTTP 200 当业务成功 |
| `bocit-bdap/src/test/java/com/bocit/bdap/service/DuplicateFastStatusTest.java` | 新增 | 6 项单测：覆盖 `PENDING`/`RUNNING`/`RETRY` 快返、`MANUAL` 快返、`DONE` 直返、并发同毫秒在 `prepare` 去重跳过 `attempt`、指纹冲突即刻拒绝、首笔同步成功与瞬时失败单次 `stateOf` 查询 |
| `local/run.py` | 修改 | 新增 `--b1-test` 模式（`18085` 转发、读超时 `6000ms`），支持 2 秒引擎挂起对照实验 |
| `local/verify_approval.py` | 修改 | 保留原 10 轮无延迟 4 路同号并发用例、单次生效与篡改拒绝断言；按新契约统计初始响应 `done`/`pending` 分布，并对所有 `PENDING` 响应按原号查 `GET /recovery/{requestId}` 核验最终办结结果 |
| `local/verify_b1.py` & `local/verify_b1_batch_ui.js` | 新增 | B1 基准/新版 10 轮 2 秒挂起 4 路重复压测脚本（通过 MySQL `performance_schema` 精确采样 `bdap_recovery` 状态 SQL 次数）、B1-2..B1-7 边界验证及 Playwright Chrome 批量 UI 验证 |

## 2. 优化前后性能对照与验收证据

环境：Windows、JDK 8、Maven 3.9、Python 3 + requests、Node.js v22.9.0 + `playwright-core@1.51.1` + Chrome、MySQL 8.0.39、独立 Activiti 6（`local` 配置、回环地址、虚构数据）。

### 2.1 核心指标对比（10 轮 × 首请求挂起 2 秒 + 4 路并发同号重复 = 10 首请求 + 40 重复请求）

| 指标 | 基线 (`9a0a527`, `#438..#447`) | B1 优化后 (`#448..#457`) | 变化 / 门槛校验 |
| --- | ---: | ---: | --- |
| 首请求 P50（含 2s 引擎挂起） | `2193.95 ms` | `2209.97 ms` | 同步返回语义不变（10/10 `code=0`） |
| 首请求 P95 | `2231.97 ms` | `2261.45 ms` | 同步返回语义不变 |
| 重复请求 P50 | `1584.87 ms` | **`10.84 ms`** | **−99.32%** |
| 重复请求 P95 | `1615.42 ms` | **`22.12 ms`** | **−98.63%**（远低于 ≤ 500 ms 门槛） |
| 重复请求最大值 | `1616.40 ms` | **`25.54 ms`** | **−98.42%** |
| 单个重复请求恢复状态 SQL 均值 | `31.93` 次 | **`1.00` 次** | **−96.87%**（满足 ≤ 2 次门槛） |
| 单个重复请求恢复状态 SQL 最大值 | `33.00` 次 | **`1.00` 次** | **−96.97%**（满足 ≤ 2 次门槛） |
| 引擎 `completeTask` 真正执行次数 | 每轮 `1` 次 | 每轮 **`1` 次** | 全部单次生效、单条审批意见、单个回执 |
| 放行后按原号查最终状态 | 40 / 40 `DONE` | **40 / 40 `DONE`** | 与 `bdap_app` 及引擎历史完全一致 |

原始数据：[baseline-b1.json](baseline-b1.json) · [baseline-b1.txt](baseline-b1.txt) · [after-b1.json](after-b1.json) · [after-b1.txt](after-b1.txt)

### 2.2 B1 边界场景与浏览器端到端验收

| 场景 | 实测结果 | 原始证据 |
| --- | --- | --- |
| **B1-2/4 (`RETRY` 退避中重复 + `DONE` 后重放)** | `#458` 503 进入 `RETRY` 后 4 路同号重复全返 `PENDING`（`1.0` SQL/次），`attempts=1, retries=1` 未消耗重试额度，未多调引擎；恢复办结后同号重放直接返回 `code=0`，恢复表 SQL = `0` | [after-b1.json](after-b1.json) |
| **B1-3 (`MANUAL` 态重复与权限隔离)** | `#459` 进入 `MANUAL`（4 次失败）后同号重复 `17.08 ms` 立刻返回 `state="MANUAL"` 与原号，未增重试次数；非本人（`reviewer2`）查 `/recovery/{key}` 被拒绝；管理员重排后第 5 次办结 | [after-b1.json](after-b1.json) |
| **B1-5 (`RUNNING` 期间越权与篡改)** | `#460` 首请求挂起期间，`reviewer2` 冒用原号、本人篡改意见均立即以 `操作号已用于其他请求` 拒绝，未泄露 `state`/`requestId`，引擎调用保持 1 次 | [after-b1.json](after-b1.json) |
| **B1-7 (混合批量 `processAll`)** | `#461`（处理中）、`#462`（正常）、`#463`（非本人）混合批量 `198.47 ms` 返回逐项 `PENDING`/`DONE`/`REJECTED` 及旧版 `data` 失败映射，未阻塞等待 `#461` | [after-b1.json](after-b1.json) |
| **Chrome 批量 UI (`verify_b1.py --ui`)** | `#464..#467` 覆盖 `DONE`/`PENDING`/`MANUAL`/`REJECTED` 四种状态：`processAll` 仅发 **1 次 POST**（无自动整批重提），全成功回调未误触发；页面同时区分四类标签与原操作号；点击 `MANUAL` 项「查原号进度」发起 `GET /recovery/{key}`（1 次）；`PENDING` 项经 `GET` 轮询（2 次）自动更新为 `DONE`；刷新页面后 `#approval-tracked-panel` 仍保留未结 `MANUAL` 操作号 | [batch-ui-output.txt](batch-ui-output.txt) · [batch-ui.json](batch-ui.json) |
| **Chrome 单笔恢复 UI (`verify_recovery.py --ui`)** | `#501` 故障模式下 `PASS browser completion callback, POSTs 1 status reads 2`，兼容原有回调契约 | [regression-verification.txt](regression-verification.txt) |
| **无延迟原并发测试 (`verify_approval.py`)** | `#477..#486` 10 轮 4 路同号并发全部 `done=1, pending=3`、全部按原号查到最终 `DONE` 且每单严格 1 条审批意见、1 次通过 | [regression-verification.txt](regression-verification.txt) |

### 2.3 全量回归与跨库/通知只读审计（退出码全部为 `0`）

详见 [regression-verification.txt](regression-verification.txt)：

1. `local/verify_archive.py`：`PASS`（历史归档完整未破坏）。
2. `bocit-bdap` 单元测试：`ApprovalStateTest`（7/7）+ `DuplicateFastStatusTest`（6/6）+ `OwnershipShortTransactionTest`（6/6）= **19 / 19 PASS**。
3. `boc-core-workflow` 单元测试：`WorkflowTest` **10 / 10 PASS**。
4. 五段连续样本跨库与通知只读审计全部 `PASS`：
   - B1 基准与边界（`448..463`）：16 单办结 / 32 操作 / 64 通知
   - B1 批量 UI（`464..467`）：4 单办结 / 8 操作 / 16 通知
   - 常规模式回归（`468..495`：`verify_state` + `verify_workflow` + `verify_approval` + `verify_notifications`）：28 单（24 办结、4 关闭）/ 79 操作 / 135 通知
   - 故障模式恢复与单笔 UI（`496..501`：`verify_recovery` + `verify_recovery --ui`）：6 单办结 / 14 操作 / 26 通知
   - A 批回归（`502..531`：`verify_short_tx --rounds 3`）：30 单办结 / 60 操作 / 120 通知（A1 9/9 拿锁、A2–A5 及 A4 实例不符全通过）

## 3. 复测命令

均在仓库根目录执行（请勿使用 Python `-O`）。浏览器用例依赖 Chrome、Node.js 及可解析的 `playwright-core`（若未全局安装，可执行 `npm install --prefix .local --no-save playwright-core@1.51.1`，本脚本已自动拼接 `.local/node_modules` 到 `NODE_PATH`）。

### 3.1 单元测试与离线归档核对

```powershell
python -X utf8 local/verify_archive.py
mvn.cmd -B -ntp -pl bocit-bdap -am "-Dtest=ApprovalStateTest,OwnershipShortTransactionTest,DuplicateFastStatusTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-DfailIfNoTests=false" test
mvn.cmd -B -ntp -f boc-core-workflow/pom.xml test
```

### 3.2 基线 B1 对照复现（在独立 `9a0a527` 副本中运行）

```powershell
git worktree add ../boc-it-baseline-9a0a527 9a0a5278390fb0f81484b6b1ae04789a2e99c549
Copy-Item local/verify_b1.py ../boc-it-baseline-9a0a527/local/verify_b1.py
# 若基线 local/run.py 尚无 --b1-test，可复制本分支的 local/run.py 到基线副本（不改任何 Java 源码）
Copy-Item local/run.py ../boc-it-baseline-9a0a527/local/run.py
Push-Location ../boc-it-baseline-9a0a527
python -X utf8 local/run.py --build --b1-test
python -X utf8 local/verify_b1.py --baseline --rounds 10
python -X utf8 local/run.py --stop
Pop-Location
```

### 3.3 新版本 B1 压测、边界用例与 Chrome 批量 UI 一键复测

```powershell
python -X utf8 local/run.py --build --b1-test
python -X utf8 local/verify_b1.py --rounds 10 --out docs/approval/round2/b1/after-b1.json
python -X utf8 local/verify_b1.py --ui --out docs/approval/round2/b1/batch-ui.json
python -X utf8 local/run.py --stop
```

### 3.4 常规、故障（含单笔 UI）及 A 批回归

```powershell
# 常规模式
python -X utf8 local/run.py
python -X utf8 local/verify_state.py
python -X utf8 local/verify_workflow.py
python -X utf8 local/verify_approval.py
python -X utf8 local/verify_notifications.py
python -X utf8 local/run.py --stop

# 故障模式（含 Chrome 单笔恢复 UI）
$env:NODE_PATH = (Resolve-Path .local/node_modules).Path
python -X utf8 local/run.py --recovery-test
python -X utf8 local/verify_recovery.py
python -X utf8 local/verify_recovery.py --ui
python -X utf8 local/run.py --stop

# A 批回归
python -X utf8 local/run.py --short-tx-test
python -X utf8 local/verify_short_tx.py --rounds 3
python -X utf8 local/run.py --stop
```

## 4. 失败样本、已知边界与回退步骤

1. **自测过程中的发现与处理**：初版 `verify_b1.py` 的 `run_batch_ui()` 误用单笔断言 `assert_pending` 校验 `processAll` 响应，实测前已更正为校验 `items[0]['state'] == 'PENDING'`；此外在设计阶段注意到 `enqueue` 写入 `due_at=now(3)` 时 1 秒后台扫描器在极端时序下可能抢占新受理请求，已通过 2 秒初始宽限 + `acquireInitial` 消除该竞态同时保留崩溃恢复能力。
2. **已知边界与未覆盖项**：
   - 浏览器侧 `sessionStorage` 跟踪仅在当前浏览器会话标签页内有效，跨设备或清理站点数据后仍需凭保留的操作号调用 `/recovery/{requestId}` 或管理员 `/recovery/manual` 查询。
   - 本批未实施 B2（慢补偿隔离与有界执行器、租约过期双处理者验证）、C（查询索引与延迟关联对照）、D（补充材料复审规则）。
3. **回退步骤**：本批零 DDL 改动。停止本地服务后执行：
   ```powershell
   python -X utf8 local/run.py --stop
   git checkout codex/approval-short-transactions
   # 或在当前分支执行 git revert <本批提交SHA>
   ```
   无需执行任何数据库回滚脚本，不影响历史数据与 Phase 1–7 及 Batch A 归档。
