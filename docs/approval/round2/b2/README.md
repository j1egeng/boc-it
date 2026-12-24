# 二次优化 B2 批 · 隔离慢补偿与租约接管并发验证（交接与自测证据）

本批次以已完成的 B1 批提交 `278e01e63d44dc564969b8d0116890751cd48c88` 为基线，仅实施 B2 批改造：将 `ApprovalRecoveryWorker` 从单线程串行恢复升级为**可配置的有界执行器（默认 4 线程 + 16 队列）与进程内去重派发**，工作线程真正执行时才领取租约，补充线程安全恢复指标与脱敏日志，并修复并发 `START` 竞态下的历史回执二次核对；同时完成 B2-1（慢单隔离对照）、B2-2（100 单饱和与真实重启恢复）、B2-3（`START`/`COMPLETE` 租约过期双处理者 3 种到达顺序全覆盖）与 B2-4（原恢复与催办回归）。未实施 C、D 批次，未改写历史归档，未合并 `main`，未推送 GitHub。

## 1. 代码定位与影响范围

| 项目 | 说明 |
| --- | --- |
| 分支 | `codex/approval-recovery-isolation` |
| 基线提交 | `codex/approval-fast-duplicate-status` (`278e01e63d44dc564969b8d0116890751cd48c88`) |
| 源码差异 | [code-changes.diff](code-changes.diff)（亦可通过 `git diff 278e01e63d44dc564969b8d0116890751cd48c88..HEAD -- bocit-bdap local/run.py` 审查） |
| 数据库 DDL 变更 | 无（零新增表、列、索引） |
| 配置与默认值 | `bocit.recovery.threads=4`、`bocit.recovery.queue-capacity=16`、`bocit.recovery.batch-size=20`、`bocit.recovery.scan-delay-ms=1000`、`bocit.recovery.lease-seconds=75`；`local/run.py` 新增本机测试启动项 `--b2-test`（`18085` 转发、读超时 `12000ms`） |
| 外部接口/在途任务/迁移 | 现有审批、批量、恢复与通知契约完全不变；仅在 `@Profile("local")` 的 `ApprovalRecoveryController` 新增管理员只读指标接口 `GET /it/bdap/bdapApp/recovery/metrics`；无需数据迁移 |

### 涉及文件与职责

| 文件 | 变更类型 | 职责 |
| --- | --- | --- |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalRecoveryWorker.java` | 修改 | 改为可配置有界 `ThreadPoolExecutor`（`ArrayBlockingQueue` + `AbortPolicy`，禁止调度线程执行慢任务）；按剩余容量扫描并派发，使用 `ConcurrentHashMap.newKeySet()` 进程内去重，在正常、异常、拒绝与 `@PreDestroy` 取消路径全部清理；被拒绝任务保留在库中不增失败次数；工作线程执行 `service.attempt(id)` 时才调用 `acquire` 领取租约 |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/RecoveryMetrics.java` | 新增 | 线程安全指标聚合：领取成功/冲突、派发/拒绝、完成/失败、转人工、管理员重排、处理耗时（平均/最大）、活动线程数、队列深度、在途数与最老到期等待时间 |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/RecoveryStore.java` | 修改 | 暴露 `due(int limit)` 与 `oldestDueWaitMs()`，可配置租约秒数（默认 75s），在 `acquire`/`acquireInitial`/`failed(MANUAL)`/`requeue` 埋点并输出仅含模拟标识的脱敏日志 |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalService.java` | 修改 | 在 `attempt` 记录处理耗时与结果指标，输出含线程名、尝试号、结果与耗时的脱敏日志（不记录表单、会话或附件）；后台线程仅使用已持久化操作人快照 |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalWorkflow.java` | 修改 | `deliver()` 在 `SUBMIT_INDEX` 路径遇到并发处理者已先完成 `usertask1` 导致 `startWorkflow` 返回非 `usertask1` 时，二次调用 `operationHistory` 核对 `APPLIED` 回执，避免把可安全补写的并发 `START` 误判转人工 |
| `bocit-bdap/src/main/java/com/bocit/bdap/controller/ApprovalRecoveryController.java` | 修改 | 新增管理员只读 `GET /it/bdap/bdapApp/recovery/metrics` 供观测与饱和验证 |
| `bocit-bdap/src/test/java/com/bocit/bdap/service/RecoveryWorkerBoundedTest.java` | 新增 | 3 项单测：覆盖慢单不阻塞正常单且非调度线程执行、容量饱和去重及异常/拒绝/关闭清理、并发 `START` 二次核对回执与失败闭环 |
| `local/run.py` & `local/verify_b2.py` | 修改/新增 | 新增 `--b2-test` 启动模式及 B2-1（含 `--baseline-b2-1`）、B2-2（100 单饱和 + 真实停启）、B2-3（6 组双处理者租约接管）独立验证脚本 |

## 2. B2-1 至 B2-4 实测对比与验收证据

### 2.1 B2-1 慢单隔离对照（20 单同时到期，首单引擎阻塞 5 秒，其余 19 单正常）

| 指标 | 串行基线 (`278e01e`, `#552..#571`) | B2 有界池 (`#572..#591`) | 变化 / 门槛校验 |
| --- | ---: | ---: | --- |
| 慢单放行前已办结的正常任务数 | `0 / 19` | **`19 / 19`** | 远超 ≥ 15 / 19 门槛 |
| 正常任务等待 P50 | `8040.35 ms` | **`1995.71 ms`** | **−75.18%** |
| 正常任务等待 P95 | `8973.41 ms` | **`2456.34 ms`** | **−72.63%** |
| 整批 20 单总耗时 | `9073.89 ms` | **`6524.65 ms`** | **−28.09%** |
| 跨库与通知只读审计 | 20/20 办结 | **20/20 办结（40 操作 / 80 通知）** | 零分歧 |

原始证据：[baseline-b2-1.json](baseline-b2-1.json) · [baseline-b2-1.txt](baseline-b2-1.txt) · [after-b2-1.json](after-b2-1.json) · [after-b2-1.txt](after-b2-1.txt)

### 2.2 B2-2 100 单超容量饱和、重复扫描与真实服务重启（`#700..#799`）

- 100 张已入队 `RETRY`（`attempts=1, retries=1`）申请同时到期，在 500ms 模拟延迟下持续采样 `/recovery/metrics`：
  - 峰值 `activeThreads = 4 / 4`、`queueDepth = 12 / 16`、`inFlight = 16 / 20`，严格有界；
  - 停服前快照：`DONE=32, RUNNING=4, RETRY=64`，未开始的 64 条 `RETRY` 记录 **`burned_retry = 0`**（无空耗租约或重试额度）；
- 执行真实 `local/run.py --stop` 与重启后：
  - 重启时处于 `RUNNING` 的 8 条在到期后被自动接管，全部 **100 / 100 `DONE`**，`final_running = 0`，无丢失、无重复意见、无永久 `RUNNING`；
  - `audit_notifications.py 700 799` 核对 **100 单办结 / 200 回执与历史任务 / 400 通知全部匹配**。

原始证据：[after-b2-2-pause.json](after-b2-2-pause.json) · [after-b2-2-pause.txt](after-b2-2-pause.txt) · [after-b2-2-resume.json](after-b2-2-resume.json) · [after-b2-2-resume.txt](after-b2-2-resume.txt)

### 2.3 B2-3 双独立处理者租约过期接管（`START` 与 `COMPLETE` × 3 种到达顺序）

测试不绕过真实领取逻辑，亦不伪造 `attempts`、回执或完成结果：处理者 A 为真实 HTTP 线程（`attempt=1`），处理者 B 为真实 `ApprovalRecoveryWorker` 后台线程（`approval-recovery-*`，在仅提前目标行 `due_at` 使租约过期后真实领取 `attempt=2`）。

| 阶段 | 到达顺序 | 申请 ID | 终态尝试数 & 结论 | 验证摘要（含线程日志见 [after-b2-3.json](after-b2-3.json)） |
| --- | --- | ---: | --- | --- |
| `START` | A 先到引擎 | `#593` | `attempts=2, HISTORY_REPAIRED` | A（`http-nio-...-exec-24`）先建实例并完成 `usertask1`，在业务提交时被 `attempts=1 != 2` 拦截回滚（消耗 AUTO_INCREMENT `#592` 随后回滚）；B（`approval-recovery-4`）查 `HISTORY_APPLIED` 补写业务单 `#593`；引擎仅 1 实例、1 `START`、1 `COMPLETE` |
| `START` | B 先到引擎 | `#594` | `attempts=2, DELIVERED` | B（`approval-recovery-3`）先提交 `DONE`；后到 A（`exec-25`）见 `HISTORY_APPLIED` 进入 `commit` 直接读取已提交 `operationResult` 返回，未覆盖 B |
| `START` | 同时到达 | `#596` | `attempts=3, HISTORY_REPAIRED` | A（`exec-19`）与 B（`approval-recovery-2`）在 `startInstanceByKey` 屏障同时放行，引擎主键 `wf_operation(request_id,'START')` 仅放行 1 实例、回滚另一实例；A 在本地被 `attempts=1` 拦截回滚（`#595` 回滚），第 3 次（`approval-recovery-1`）凭 `HISTORY_APPLIED` 补写 `#596` |
| `COMPLETE` | A 先到引擎 | `#597` | `attempts=2, HISTORY_REPAIRED` | A（`exec-25`）先推进引擎后被 `attempts=1` 回滚，B（`approval-recovery-4`）凭 `HISTORY_APPLIED` 补写办结 |
| `COMPLETE` | B 先到引擎 | `#598` | `attempts=2, DELIVERED` | B（`approval-recovery-3`）先办结，后到 A（`exec-13`）读已提交结果未覆盖 |
| `COMPLETE` | 同时到达 | `#599` | `attempts=2, DELIVERED` | A（`exec-4`）与 B（`approval-recovery-2`）在 `completeTask` 屏障同时放行，引擎乐观锁 + 回执唯一键仅推进一次，B 办结、A 回滚 |

6 单经 `audit_notifications.py 593 594` 与 `audit_notifications.py 596 599` 核对均 `PASS`。原始证据：[after-b2-3.json](after-b2-3.json) · [after-b2-3.txt](after-b2-3.txt)

### 2.4 B2-4 与全量回归汇总（退出码全部为 `0`）

详见 [regression-verification.txt](regression-verification.txt)：

1. `local/verify_archive.py`：`PASS`。
2. `bocit-bdap` 单元测试：`ApprovalStateTest`（7）+ `OwnershipShortTransactionTest`（6）+ `DuplicateFastStatusTest`（6）+ `RecoveryWorkerBoundedTest`（3）= **22 / 22 PASS**。
3. `boc-core-workflow` 单元测试：`WorkflowTest` **10 / 10 PASS**。
4. 常规模式回归（`#800..#827`，含 B2-4 待对账期间零催办检查 `#827`）：28 单（24 办结、4 关闭）/ 79 操作 / 135 通知，审计 `PASS`。
5. 故障模式回归（`#828..#833`，B2-4：`verify_recovery.py` 503/超时/本地提交失败/2-4-8s 退避/4 次转人工/管理员重排 + `verify_recovery.py --ui`）：6 单办结 / 14 操作 / 26 通知，审计 `PASS`。
6. B1 回归（`#834..#842`，`verify_b1.py --rounds 3`）：`dup_p95=30.55ms`、`mean_sql/dup=0.92`，9 单审计 `PASS`。
7. A 批回归（`#843..#872`，`verify_short_tx.py --rounds 3`）：A1 9/9 拿锁、A2–A5 及 A4 实例不符全通过，30 单审计 `PASS`。

## 3. 复测命令

均在仓库根目录执行（请勿使用 Python `-O`）。

### 3.1 单元测试与离线归档核对

```powershell
python -X utf8 local/verify_archive.py
mvn.cmd -B -ntp -pl bocit-bdap -am "-Dtest=ApprovalStateTest,OwnershipShortTransactionTest,DuplicateFastStatusTest,RecoveryWorkerBoundedTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-DfailIfNoTests=false" test
mvn.cmd -B -ntp -f boc-core-workflow/pom.xml test
```

### 3.2 串行基线 B2-1 对照（在独立 `278e01e` 副本中运行）

```powershell
git worktree add ../boc-it-baseline-278e01e 278e01e63d44dc564969b8d0116890751cd48c88
Copy-Item local/verify_b2.py ../boc-it-baseline-278e01e/local/verify_b2.py
Copy-Item local/run.py ../boc-it-baseline-278e01e/local/run.py
Push-Location ../boc-it-baseline-278e01e
python -X utf8 local/run.py --build --b2-test
python -X utf8 local/verify_b2.py --baseline-b2-1
python -X utf8 local/run.py --stop
Pop-Location
```

### 3.3 新版本 B2-1、B2-3 与 B2-2（含真实停启）复测

```powershell
# B2-1 与 B2-3
python -X utf8 local/run.py --build --b2-test
python -X utf8 local/verify_b2.py --b2-1 --out docs/approval/round2/b2/after-b2-1.json
python -X utf8 local/verify_b2.py --b2-3 --out docs/approval/round2/b2/after-b2-3.json
# B2-2 第一阶段（100 单饱和并暂停）
python -X utf8 local/verify_b2.py --b2-2-pause .local/b2_2_state.json --out docs/approval/round2/b2/after-b2-2-pause.json
python -X utf8 local/run.py --stop

# 真实重启并完成 B2-2 第二阶段
python -X utf8 local/run.py --b2-test
python -X utf8 local/verify_b2.py --b2-2-resume .local/b2_2_state.json --out docs/approval/round2/b2/after-b2-2-resume.json
python -X utf8 local/run.py --stop
```

### 3.4 B2-4 及全量回归

```powershell
python -X utf8 local/run.py
python -X utf8 local/verify_state.py
python -X utf8 local/verify_workflow.py
python -X utf8 local/verify_approval.py
python -X utf8 local/verify_notifications.py
python -X utf8 local/run.py --stop

$env:NODE_PATH = (Resolve-Path .local/node_modules).Path
python -X utf8 local/run.py --recovery-test
python -X utf8 local/verify_recovery.py
python -X utf8 local/verify_recovery.py --ui
python -X utf8 local/run.py --stop
```

## 4. 失败样本、已知边界与回退步骤

1. **自测过程中的发现与处理**：
   - 初次编写 `verify_b2.py` 时误写了 MySQL `TIMESTAMPADD(MILLISECOND, ...)`（MySQL 仅支持 `MICROSECOND`），已修正为 `MICROSECOND` 并清理残留行重测。
   - 初次跑 B2-2 时 120ms 模拟延迟过小，4 线程消费过快导致 1 秒采样间隔内未抓到 `inFlight >= 16`；调整为 500ms 后稳定观测到 `active=4/4, queue=12/16, inFlight=16/20` 与 `burned_retry=0`。
   - B2-3 的 `START/A_FIRST` 与 `START/SIMULTANEOUS` 中，过期处理者 A 写 `bdap_app` 后被 `attempts` 拦截回滚，留下正常的 MySQL 自增主键空洞（`#592`、`#595`），属于事务回滚的直接证据。
2. **已知边界与未覆盖项**：
   - 当前为单进程有界线程池 + MySQL 租约防重；多实例集群部署下若并发扫描同一批到期行，会产生更多 `acquireConflict` 争抢，后续多实例部署可演进为 MySQL 8 `FOR UPDATE SKIP LOCKED` 或分片调度。
   - 本批未实施 C（查询索引与延迟关联对照）与 D（补充材料复审规则）。
3. **回退步骤**：本批零 DDL 改动。停止本地服务后执行：
   ```powershell
   python -X utf8 local/run.py --stop
   git checkout codex/approval-fast-duplicate-status
   # 或在当前分支执行 git revert <本批提交SHA>
   ```
   无需数据库回滚脚本，不影响历史数据及 Phase 1–7、Batch A、Batch B1 归档。
