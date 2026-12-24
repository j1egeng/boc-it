# 二次优化 A 批 · 消除归属变更持锁远程调用（交接与复验自测证据）

本批次仅实施 A 批改造，消除 `CLAIM / RELEASE / REASSIGN`（含批量领取 `claimAll`）在持有业务表行锁与数据库连接期间调用工作流远程接口 `searchInstanceStatus` 的问题，并针对首次独立验收（`bceae0b`）退回的 **A4 流程实例 ID 一致性校验阻断项**完成闭环修复与复测。未实施 B1、B2、C、D 批次，未改写历史归档，未合并 `main`，未推送 GitHub。

## 1. 代码定位与影响范围

| 项目 | 说明 |
| --- | --- |
| 分支 | `codex/approval-short-transactions` |
| 基线提交 | `codex/phase7-archive` (`9ac6a7fbf7ee5e7351ac3b08901bc9373cf4539b`) |
| 首次交接提交 | `bceae0b23c34df66bf8f70d469d0075eb790477b`（A1/A2/A3/A5 通过，A4 实例 ID 校验退回） |
| 源码差异 | [code-changes.diff](code-changes.diff)（亦可通过 `git diff 9ac6a7fbf7ee5e7351ac3b08901bc9373cf4539b..HEAD -- bocit-bdap local/run.py` 审查） |
| 数据库 DDL 变更 | 无（零新增表、列、索引） |
| 外部接口/契约变更 | 无（`claim/{id}`、`release/{id}`、`reassign`、`claimAll` 请求路径、参数、返回结构与业务语义保持不变） |
| 在途任务/历史数据迁移 | 无影响，无需数据迁移 |
| 配置默认值 | 新增仅测试用属性 `bocit.approval.test-barrier-port`，默认不配置；默认及生产环境下 `LocalOwnershipBarrier` Bean 不会实例化，正式 HTTP 接口不暴露任何测试开关 |

### 涉及文件与职责

| 文件 | 变更类型 | 职责 |
| --- | --- | --- |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalService.java` | 修改 | 协调归属变更三段流程：非事务解析操作者与指纹 -> 只读事务预检/快速重放 -> 事务外 `workflow.verify` -> 独立代理短写事务 `commitOwnership`；预检或远程校验失败时复查已提交的同号匹配结果 |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalTransactions.java` | 修改 | 拆分 `findCommittedOperation`、`precheckOwnership`（`@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)`）和 `commitOwnership`（`@Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)`）；`commitOwnership` 延续 `bdap_operation` -> `bdap_app` -> `blocked_app` 锁顺序，重读活体操作人/申请/转派目标并比对预检不可变快照，同事务提交归属、版本、意见、操作结果与通知；`prepare` 禁止再走旧归属路径 |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalWorkflow.java` | 修改 | `verify(OwnershipSnapshot)` 在发起 `searchInstanceStatus` 前强校验无活动事务、无线程绑定 `ConnectionHolder` 与 `SqlSessionHolder`，输出脱敏核验日志；收到引擎响应后**强失败闭环校验** `live != null`、`!live.isCompleted()`、**主实例 ID `executionId` 与本地契约 `processInstanceId` 均非空且与预检快照完全一致**，以及 `taskId`、`task`、`assignee`、`assignGroup` 完全一致（任一缺失、不符或互相矛盾均以 `任务已变更，请刷新后重试` 拒绝） |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/OwnershipSnapshot.java` | 新增 | 服务端只读预检阶段构造的不可变快照（含 `appId`、`version`、`executionId`、`taskId`、`task`、`status`、`assignGroup`、`assignee`、`ownerId`、`owner`、`appCreatedBy`、`actorId`、`targetId`）及短事务全字段比对方法 |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/OperationRecord.java` | 新增 | 非锁定只读查询 `bdap_operation` 的投影对象（`actorId`、`fingerprint`、`appId`） |
| `bocit-bdap/src/main/java/com/bocit/bdap/mapper/BdapAppMapper.java` & `BdapAppMapper.xml` | 修改 | 新增非锁定只读查询 `findOperation(requestId)`，保留原有锁定读与条件更新 SQL |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/RecoveryStore.java` | 修改 | 新增非锁定只读可用性预检 `checkAvailableReadOnly(appId)`，保留写事务内 `lockAvailable(appId)` |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/OwnershipTestHook.java` & `LocalOwnershipBarrier.java` | 新增 | 仅在 `@Profile("local")` 且显式配置 `-Dbocit.approval.test-barrier-port` 时激活的回环屏障（位于 `verify` 之后、`commitOwnership` 之前），默认为 `NOOP` |
| `bocit-bdap/src/test/java/com/bocit/bdap/service/OwnershipShortTransactionTest.java` | 新增 | 6 项单测：覆盖活动事务/绑定连接/绑定 `SqlSession` 快速失败、已完成重放跳过引擎、并发同号提交复查、引擎失败不落库、严格执行顺序，以及**实例 ID 双错/单错/矛盾/缺失与关键任务字段缺失**的异常响应反例 |
| `local/run.py` | 修改 | 新增 `--short-tx-test` 启动模式（回环转发端口 `18085`、读超时 `2500ms`、回环测试屏障端口 `18086`），常规模式与 `--recovery-test` 模式保持不变 |
| `local/verify_short_tx.py` | 新增 | A 批独立回归脚本：支持 `--baseline-a1` 基线锁冲突复现及完整 A1 至 A5（含 A4-4b 实例 ID 冲突/矛盾/缺失及 A4-5b 批量实例冲突隔离）验收用例 |

## 2. A1 至 A5 与独立反例复测汇总

所有测试均在本机 Windows、JDK 8、Maven 3.9、Python 3 + requests、MySQL 8.0.39、独立 Activiti 6（`local` 配置、回环地址、虚构数据）下完成。

| 编号 | 验证场景 | 基线 (`9ac6a7f`) | 修复后候选版 | 原始证据 |
| --- | --- | --- | --- | --- |
| **A1** | 挂起 `CLAIM` / `REASSIGN` / `RELEASE` 的 `searchInstanceStatus`（各 10 轮共 30 次），独立 MySQL 连接执行 `FOR UPDATE NOWAIT` 探针 | 申请 `#155..#164`：**0 / 30 拿锁，30 / 30 锁冲突**（全部返回 `ERROR 3572 (HY000)`，30/30 观测到 `active_locking_trx=1`） | 申请 `#315..#324`：**30 / 30 拿锁成功，0 / 30 锁冲突**（均读到目标 `id` 且立刻 `ROLLBACK`，`active_locking_trx=0`）；日志 **30 / 30** 证实 `txActive=false boundConnections=0 boundSqlSessions=0` | [baseline-a1.json](baseline-a1.json) · [baseline-a1.txt](baseline-a1.txt) · [after-a1-a5.json](after-a1-a5.json) · [after-a1-a5.txt](after-a1-a5.txt) |
| **A2** | 通过仅测试用 `after-verify` 屏障在预检与远程校验成功后、短写事务开始前暂停 A，注入 6 类状态变化 | — | `#325` B 先领、`#326` 释放重领版本 2→4、`#327` 转派目标禁用、`#328` 领取角色撤销、`#329` 转派 `developer` 角色禁用、`#330` 审批超时进入 `blocked_app` 对账态均拒绝且零脏写、零孤立操作记录 | [after-a1-a5.json](after-a1-a5.json) |
| **A3** | 同号四路并发（领取/转派/释放）、引擎 503 不可用时重放已完成请求与冒用/改目标、10 轮不同号双人抢单 | — | `#331` 三类动作四路同号并发均 4/4 成功且仅生效 1 次；引擎 503 下重放成功且**引擎调用增量 = 0**；换人或改 `targetId` 均拒绝且不泄露结果；`#332..#341` 10 轮双人抢单每轮严格 1 胜 1 败 | [after-a1-a5.json](after-a1-a5.json) |
| **A4** | 超时、503、已办结、任务/角色不符、**实例 ID 双错/单错/缺失（A4-4b）**、混合批量 `claimAll`（503 隔离 A4-5 与实例不符隔离 A4-5b） | — | `#342..#344` 超时/503/已结束/任务与角色不符均零脏写；`#346`（参考实例 `#345`）在 `CLAIM`/`REASSIGN`/`RELEASE` 下验证双错、仅 `executionId` 错、仅 `processInstanceId` 错、缺 `executionId`、缺 `processInstanceId` 共 9 组反例全部拒绝且业务快照零变化、无操作号残留，恢复后同号重试仅生效一次且快速重放零引擎调用；`#347,#348`（503）与 `#349,#350`（实例不符）混合批量分别返回 `UNKNOWN`/`DONE` 与 `REJECTED`/`DONE`，修复后同号重试均成功且原成功单零额外引擎调用 | [after-a1-a5.json](after-a1-a5.json) |
| **A5** | 转派时通过限定触发器注入 `bdap_inbox` 写入异常，解除故障后同号重试并二次重放 | — | `#351` 首次失败后归属、版本（2）、意见（1）、操作表（无记录）与通知全部原子回滚；解除触发器后重试与重放仅提交一次（版本 3、归属 `reviewer`、意见 2、有效通知 1） | [after-a1-a5.json](after-a1-a5.json) |
| **独立验收脚本** | 运行 `../boc-it-A批次独立验收-bceae0b/independent_cases.py` | — | **退出码 `0`**，`A4 inconsistent instance accepted for: []`：`#352` 批量领取 NOWAIT 拿锁、`#353` 预检后原办理人先审批完成拒绝旧转派、`#354` 原请求超时前同号先提交仅生效一次、`#355` 领取 / `#357` 释放 / `#358` 转派实例不符全部返回 `code=500`、`op rows=0` 且拒绝前后数据库快照完全一致（`#356` 为对照实例） | [independent-cases-output.txt](independent-cases-output.txt) |

### 回归与只读审计汇总（退出码全部为 `0`）

详见 [regression-verification.txt](regression-verification.txt)：

1. 历史归档离线校验 `local/verify_archive.py`：`PASS`（8,156 条压测样本、30 行汇总、历史归档链接与记录完整）。
2. `bocit-bdap` 单元测试：`ApprovalStateTest`（7/7）+ `OwnershipShortTransactionTest`（6/6）= **13 / 13 PASS**。
3. `boc-core-workflow` 单元测试：`WorkflowTest` **10 / 10 PASS**。
4. A1–A5 样本只读审计（`audit_notifications.py 315 351`）：37 张申请全部办结，74 次任务操作与回执/历史全匹配，148 条通知零异常。
5. 独立脚本样本只读审计（`audit_notifications.py 352 358`）：7 张申请全部办结，14 次任务操作与回执/历史全匹配，28 条通知零异常。
6. 常规模式全量回归（`verify_state.py`、`verify_workflow.py`、`verify_approval.py`、`verify_notifications.py` + `audit_notifications.py 359 386`）：28 张申请（24 办结、4 关闭），79 次任务操作、135 条通知全部匹配。
7. 故障模式恢复回归（`verify_recovery.py` + `audit_notifications.py 387 391`）：5 张申请全部办结，12 次任务操作、22 条通知全部匹配。

## 3. 复测命令

均在仓库根目录执行（请勿使用 Python `-O`）。

### 3.1 单元测试与离线归档核对

```powershell
python -X utf8 local/verify_archive.py
mvn.cmd -B -ntp -pl bocit-bdap -am "-Dtest=ApprovalStateTest,OwnershipShortTransactionTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-DfailIfNoTests=false" test
mvn.cmd -B -ntp -f boc-core-workflow/pom.xml test
```

### 3.2 基线锁冲突复现（在独立 `9ac6a7f` 副本中运行）

基线提交 `9ac6a7f` 不包含本批新增的 `local/verify_short_tx.py`，需先在独立目录检出基线副本并复制探针脚本：

```powershell
# 示例：使用独立 git worktree 检出基线，并将当前分支的 verify_short_tx.py 复制到基线副本
git worktree add ../boc-it-baseline-9ac6a7f 9ac6a7fbf7ee5e7351ac3b08901bc9373cf4539b
Copy-Item local/verify_short_tx.py ../boc-it-baseline-9ac6a7f/local/verify_short_tx.py
Push-Location ../boc-it-baseline-9ac6a7f
python -X utf8 local/run.py --build --recovery-test
python -X utf8 local/verify_short_tx.py --baseline-a1 --rounds 10
python -X utf8 local/run.py --stop
Pop-Location
```

### 3.3 修复后 A1–A5 与独立反例复测

```powershell
python -X utf8 local/run.py --build --short-tx-test
python -X utf8 local/verify_short_tx.py --rounds 10 --out docs/approval/round2/a/after-a1-a5.json
python -X utf8 -u ../boc-it-A批次独立验收-bceae0b/independent_cases.py
python -X utf8 local/run.py --stop
```

### 3.4 常规与故障全量回归

```powershell
# 常规模式
python -X utf8 local/run.py
python -X utf8 local/verify_state.py
python -X utf8 local/verify_workflow.py
python -X utf8 local/verify_approval.py
python -X utf8 local/verify_notifications.py
# 按本轮实际首尾申请 ID 运行：python -X utf8 local/audit_notifications.py <first> <last>
python -X utf8 local/run.py --stop

# 故障模式
python -X utf8 local/run.py --recovery-test
python -X utf8 local/verify_recovery.py
# 按本轮实际首尾申请 ID 运行：python -X utf8 local/audit_notifications.py <first> <last>
python -X utf8 local/run.py --stop
```

## 4. 失败样本、残余边界与回退步骤

1. **首次验收退回的阻断样本（已修复）**：在 `bceae0b` 中，`ApprovalWorkflow.verify` 仅比对完成标记、任务 ID、节点、角色与部门，未核对引擎返回的 `executionId` 与 `processInstanceId`，导致独立反例 `#278/#280/#281` 在响应伪造为另一实例时仍错误提交。本次改为对主实例 ID `executionId` 与 `processInstanceId` 双字段强失败闭环校验，并在单测、`verify_short_tx.py` 和 `independent_cases.py` 中全部验证拒绝且零业务变更。
2. **已知一致性边界与非阻断项**：
   - 本批消除业务行锁与远程只读校验的重叠，但不承诺业务库与引擎库之间的跨库原子性；所有真实推进仍由引擎端强校验具体 `taskId`。
   - `GlobalExceptionHandler` 将异常消息返回给客户端（超时暴露本机回环 URL、注入数据库触发器暴露 SQL）属全局既有行为，验收报告列为非阻断项，留待单独安全整改，不在本批跨模块修改 `bocit-framework`。
   - 本批未覆盖 B1、B2、C、D，以及 SQL Server 与多实例集群部署验证。
3. **回退步骤**：本批无任何 DDL 改动。停止本地服务后执行 `git checkout codex/phase7-archive` 或 `git revert 9ac6a7fbf7ee5e7351ac3b08901bc9373cf4539b..HEAD` 即可完整回退，无需数据库回滚脚本，不影响历史演示数据与 Phase 1–7 归档。
