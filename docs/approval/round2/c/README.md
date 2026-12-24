# C 批次实施与验收证据（查询与索引可否决对照实验）

## 1. 代码定位与配置说明

- **分支**：`codex/approval-query-experiments`
- **基线提交（B2 已验收）**：`9b2c0b1df878dd64a50fb71dbb60c4f5716c74fa`
- **对照结果与合入决策**：**采纳 C3（候选索引 + 默认排序延迟关联）**；`C1`（仅改索引）因未达标且混合读 P95 退化 `+20.3%` 被**否决**；`C2`（仅延迟关联）单独达标但多角色与在办查询仍存在全表/大范围扫描；`C3` 全面达标（详见第 6 节 Go/No-Go 判定）。
- **历史基线与归档保护**：未改动 `local/bench.py`、`local/bench_sustained.py`、`local/bench_data.sql`、`local/check_pages.py`、`local/task_indexes.sql`、`docs/performance/*`、`docs/approval/archive.md`，`local/verify_archive.py` 原样通过。

### 涉及文件与职责

| 文件 | 职责 |
| --- | --- |
| `bocit-bdap/src/main/java/com/bocit/bdap/mapper/BdapAppMapper.java` | 新增延迟关联显式计数与分页查询方法（`countAppByAssignee` / `listAppByAssigneeDeferred`、`countAppByOwner` / `listAppByOwnerDeferred`、`countProcessedApp` / `listProcessedAppDeferred`），原方法保留用于非默认排序与开关回退 |
| `bocit-bdap/src/main/resources/mapper/bdap/BdapAppMapper.xml` | 映射 `m.id as comment_id -> params.commentId` 便于精确核对重复审批记录；新增内层筛选+稳定排序+`LIMIT`、外层关联展示表并重排的 3 组延迟关联 SQL；保持原 `listAppByAssignee` / `listAppByOwner` / `listProcessedApp` 不变 |
| `bocit-bdap/src/main/java/com/bocit/bdap/service/impl/BdapAppServiceImpl.java` | 引入开关 `bocit.query.deferred-join`（代码级默认 `false` 保护生产 SQL Server 方言），仅在默认 `submittedTime` 排序启用延迟关联并包装 `Page<BdapApp>` 避免 PageHelper 二次分页；越界页码按 `pagehelper.reasonable=true` 语义钳位至末页；`refNo` / `params.bizName` 等排序及开关关闭时回退原实现 |
| `bocit-admin/src/main/resources/application-local.yml` | 在 MySQL 8 本地配置中开启 `bocit.query.deferred-join: true`（可通过启动参数 `--bocit.query.deferred-join=false` 或 `local/run.py --deferred-join=false` 在重启应用后关闭，与索引策略互相独立） |
| `local/query_indexes_c.sql` | 独立的 C 批 MySQL 8 索引脚本：`ix_app_pending_c` 与 `ix_app_processing_c` |
| `local/run.py` | 保留 `ensure_task_indexes()` 供历史 `local/bench.py` 使用；新增 `ensure_query_indexes_c('bocit_local')` 在常规本地启动时安装 C 批索引并移除已被替代的旧 `ix_app_pending` |
| `bocit-bdap/src/test/java/com/bocit/bdap/service/impl/DeferredJoinQueryTest.java` | 5 个单元测试覆盖默认排序判定、越界页码钳位、空结果跳过明细查询、在办操作权限标记保留及非默认排序回退 |
| `local/bench_c_data.sql` | 确定性 C 批造数脚本（`@size=10000 / 100000`，对应 16,000 / 160,000 条 `bdap_comment`） |
| `local/bench_c.py` | 独立的 C0–C3 实验框架（10k 全量等价校验、100k 独立清表 SQL/EXPLAIN 探针、3 轮交替 30s 稳态压测、交替预热写入回归） |

- **对现有请求响应、在途任务与数据迁移的影响**：
  - 接口 URL、参数、返回结构及排序语义保持不变（`Processed` 多出非破坏性 `params.commentId` 映射以区分同申请多次审批）。
  - 不修改任何在途流程状态或存量业务数据；仅变更 `bdap_app` 二级索引（保留 `ix_comment_review`）。
  - 生产 SQL Server（未启用 `local` profile）默认保持 `bocit.query.deferred-join=false`，不会执行 MySQL `LIMIT` 语法。

---

## 2. 实验设计与独立数据集

- **独立实验库**：`benchc_2cc5dd3a0f_10000`（10,000 申请 / 16,000 意见）与 `benchc_2cc5dd3a0f_100000`（100,000 申请 / 160,000 意见），与演示库 `bocit_local` 及旧 Phase 2 库完全隔离。
- **确定性覆盖维度（`local/bench_c_data.sql`）**：
  - 状态分布：`p`、`c`、`r`、`rt`、`x` 全覆盖，含非 `p` 且 `owner IS NULL` 干扰行；
  - 领取人字段：`owner` 与 `owner_id` 成对填充（`reviewer(2)`、`reviewer2(43)`、`dispatcher(46)`）；
  - 相同提交时间：`FLOOR(n/4)*4` 秒，每 4 条连续 ID 共享同一 `submitted_time`，强制校验稳定次级排序；
  - 权限与边界：本人提交排除（`n % 50 = 0` 由 `reviewer(2)` 创建）、多角色用户（`dispatcher(46)` 兼具 `checker` + `developer`）、跨部门隔离（`dept_id=102` 为 `OTHER`，用户 `outside(44)`）、重复审批（`n % 10 = 4` 每条申请产生 2 条 `ITD/checker/check` 意见）、空结果用户（`emptyuser(47)`）。
- **四组对照矩阵**：
  - **C0**：B2 基线（`ix_app_pending` + `ix_comment_review` 可见，PageHelper 原 SQL，`deferred-join=false`）
  - **C1**：仅切换候选索引（`ix_app_pending_c` + `ix_app_processing_c` + `ix_comment_review` 可见，`ix_app_pending` 不可见，原 SQL）
  - **C2**：仅启用延迟关联（现有索引可见，候选索引不可见，`deferred-join=true`）
  - **C3**：候选索引 + 延迟关联组合（`deferred-join=true`）

---

## 3. 10k 全量结果等价性验证（`equivalence-10k.json`）

对 `C0`、`C1`、`C2`、`C3` 四组分别针对独立 SQL Oracle 全量比对：
- `reviewer`：`Pending`(800)、`Processing`(500)、`Processed`(2,000) 按 `pageSize = 20, 37, 50` 全页遍历（含末页），校验 `total`、`appId`、`commentId`、精确顺序、`owner`、`applicant`、`checker` 与本人排除；另测 `submittedTime`、`refNo`、`params.bizName` 升/降序；
- 多角色 `dispatcher`（`Pending=1250`、`Processing=250`、`Processed=2000`）、跨部门 `outside`（`Pending=1000`、`Processing=0`、`Processed=1000`）、空结果 `emptyuser`（`0/0/0`）全页遍历。

| 组别 | 分页核对次数 | 差异数 | 结论 |
| --- | ---: | ---: | --- |
| C0 | 454 | **0** | PASS |
| C1 | 454 | **0** | PASS |
| C2 | 454 | **0** | PASS |
| C3 | 454 | **0** | PASS |

---

## 4. 100k SQL 探针与执行计划（`sql-probes-100k.json`，`pageSize=50`）

每次探针前执行 `TRUNCATE TABLE performance_schema.events_statements_summary_by_digest` 消除跨组与跨用户的 digest 采样串扰（`pageSize=20` 与 `50` 完整计划均保留在 `sql-probes-100k.json`）。每页请求固定 2 条 SQL（1 次 `count` + 1 次 `detail`）。

| 组别 | 角色 | 列表 | 总检查行 | Count 检查行（类型 / 索引） | Detail 检查行（内层或主表计划） |
| --- | --- | --- | ---: | --- | --- |
| C0 | `reviewer`（单角色） | Pending | 48,053 | 8,000 (`ref` / `ix_app_pending`) | 40,053 (`ref` / `ix_app_pending`, `Using temporary; Using filesort`) |
| C0 | `reviewer` | Processing | 85,053 | 45,000 (`ref` / `ix_app_pending`) | 40,053 (`ref` / `ix_app_pending`, `Using temporary; Using filesort`) |
| C0 | `reviewer` | Processed | 180,053 | 40,000 (`ref` / `ix_comment_review`) | 140,053 (`ref` / `ix_comment_review`, `Using temporary; Using filesort`) |
| C0 | `dispatcher`（多角色） | Pending | 250,053 | 100,000 (`ALL` / `NULL`) | 150,053 (`ALL` / `NULL`, `Using temporary; Using filesort`) |
| C0 | `dispatcher` | Processing | 222,553 | 112,500 (`ALL` / `NULL`) | 110,053 (`ALL` / `NULL`, `Using temporary; Using filesort`) |
| C1 | `reviewer` | Pending | 50,053 | 10,000 (`ref` / `ix_app_pending_c`) | 40,053 (`ref` / `ix_app_pending_c`, `Using temporary; Using filesort`) |
| C1 | `reviewer` | Processing | 55,053 | 30,000 (`ref` / `ix_app_processing_c`) | 25,053 (`ref` / `ix_app_processing_c`, `Using temporary; Using filesort`) |
| C2 | `reviewer` | Pending | 8,353 | 8,000 (`ref` / `ix_app_pending`) | **353** (`ref` / `ix_app_pending`, `Backward index scan`) |
| C2 | `reviewer` | Processing | 20,353 | 20,000 (`ref` / `ix_app_pending`) | **353** (`ref` / `ix_app_pending`, `Using filesort`) |
| C2 | `reviewer` | Processed | 40,453 | 40,000 (`ref` / `ix_comment_review`) | **453** (`ref` / `ix_comment_review`, `Using index; filesort`) |
| C2 | `dispatcher` | Pending | 100,353 | 100,000 (`ALL` / `NULL`) | 353（内层仍为 `ALL` 全表扫描 + `filesort`） |
| C2 | `dispatcher` | Processing | 100,353 | 100,000 (`ALL` / `NULL`) | 353（内层仍为 `ALL` 全表扫描 + `filesort`） |
| **C3** | `reviewer` | Pending | **10,353** | 10,000 (`ref` / `ix_app_pending_c`, `Using index`) | **353** (`ref` / `ix_app_pending_c`, **`Backward index scan; Using index`**) |
| **C3** | `reviewer` | Processing | **5,353** | **5,000** (`ref` / `ix_app_processing_c`, `Using index`) | **353** (`ref` / `ix_app_processing_c`, **`Backward index scan; Using index`**) |
| **C3** | `reviewer` | Processed | **40,453** | 40,000 (`ref` / `ix_comment_review`, `Using index`) | **453** (`ref` / `ix_comment_review`, `Using index; filesort`) |
| **C3** | `dispatcher` | Pending | **12,853** | **12,500** (`range` / `ix_app_pending_c`, `Using index`) | **353** (`range` / `ix_app_pending_c`, `Using index; filesort`) |
| **C3** | `dispatcher` | Processing | **2,853** | **2,500** (`ref` / `ix_app_processing_c`, `Using index`) | **353** (`ref` / `ix_app_processing_c`, **`Backward index scan; Using index`**) |

> 注：`C3 reviewer Pending` 的 `count` 检查行为 10,000（纯覆盖索引 `Using index` 零回表，扫描全量 `ITD/p/NULL/checker` 10k 项并在索引内过滤 `app_created_by <> 2`），因此虽数字略高于 `C0/C2` 因 ICP 下推回表过滤后上报的 8,000，但无需随机回表，在并发压测下延迟大幅低于 `C0/C2`。

---

## 5. 100k 三轮交替稳态性能对照（`perf-aggregate-100k.json`）

- **压测条件**：100k 申请 / 160k 意见，16 个独立登录会话，每会话预热 8 次，每组测量 30 秒并等待在途请求结束，固定访问页码 `1, 2, 10, 50`（`pageSize=50`）。
- **三轮交替顺序**：Round 1 `C0→C1→C2→C3`、Round 2 `C3→C2→C1→C0`、Round 3 `C1→C3→C0→C2`。
- **所有轮次总计错误数与分页校验错误数均为 `0 / 0`**。

### 三轮中位数汇总（`pageSize=50`）

| 场景 | 指标 | C0（基线） | C1（仅索引） | C2（仅延迟关联） | C3（索引+延迟关联） |
| --- | --- | ---: | ---: | ---: | ---: |
| **Pending（目标）** | P95 中位数 (ms) | 158.72 | 153.28 (-3.4%) | 62.07 (**-60.9%**) | **26.88 (-83.1%)** |
| | 各轮 P95 (ms) | 136.81 / 172.30 / 158.72 | 110.24 / 163.75 / 153.28 | 55.47 / 62.07 / 70.98 | 25.16 / 26.88 / 30.44 |
| | P50 / P99 中位数 (ms) | 117.44 / 184.27 | 104.82 / 191.78 | 41.58 / 78.16 | **17.63 / 32.27** |
| | RPS 中位数 | 22.88 | 25.96 (+13.5%) | 46.62 (+103.8%) | **99.52 (+335.0%)** |
| **Processing（目标）** | P95 中位数 (ms) | 305.46 | 148.22 (-51.5%) | 230.09 (**-24.7%**) | **24.09 (-92.1%)** |
| | 各轮 P95 (ms) | 259.33 / 336.06 / 305.46 | 112.39 / 168.10 / 148.22 | 188.32 / 230.09 / 262.92 | 21.72 / 24.09 / 26.04 |
| | P50 / P99 中位数 (ms) | 228.14 / 352.02 | 103.16 / 185.74 | 163.54 / 294.81 | **14.57 / 29.51** |
| | RPS 中位数 | 22.88 | 26.12 (+14.2%) | 46.76 (+104.4%) | **99.62 (+335.4%)** |
| **Processed** | P95 中位数 (ms) | 457.33 | 500.11 (+9.4%) | 166.68 (**-63.6%**) | **162.07 (-64.6%)** |
| | 各轮 P95 (ms) | 356.02 / 463.06 / 457.33 | 371.03 / 569.27 / 500.11 | 144.78 / 166.68 / 196.28 | 162.07 / 159.12 / 222.50 |
| | RPS 中位数 | 22.88 | 26.22 (+14.6%) | 46.59 (+103.6%) | **99.79 (+336.1%)** |
| **Mixed（混合读）** | P95 中位数 (ms) | 381.22 | 458.66 (**+20.3%**) | 199.68 (**-47.6%**) | **139.33 (-63.5%)** |
| | 各轮 P95 (ms) | 339.10 / 411.92 / 381.22 | 341.25 / 515.65 / 458.66 | 173.19 / 199.68 / 238.43 | 138.78 / 139.33 / 185.96 |
| | RPS 中位数 | 68.63 | 78.30 (+14.1%) | 139.97 (+103.9%) | **298.94 (+335.6%)** |

---

## 6. 100k 写入回归与索引空间（`write-regression-100k.json`）

因 MySQL 8 对 `INVISIBLE` 索引仍会在写入时维护，写入回归测试在 100k 表上物理切换仅保留现有索引（`existing_indexes`）与仅保留候选索引（`candidate_indexes`），按交替顺序 `E → C → C → E → E → C` 并在每次 DDL 切换后预热，随后执行 4 并发 × 150 对（1,200 笔真实 `reserveTask + saveTask` 领取/释放事务）共 3 轮：

| 指标 | 现有索引（`ix_app_pending`） | 候选索引（`ix_app_pending_c` + `ix_app_processing_c`） | 变化 |
| --- | ---: | ---: | ---: |
| `bdap_app` `INDEX_LENGTH` | 10.55 MB (11,059,200 B) | 15.06 MB (15,794,176 B) | +4.51 MB (+42.8%) |
| `bdap_comment` `INDEX_LENGTH` | 6.52 MB (6,832,128 B) | 6.52 MB (6,832,128 B) | 0.00 MB (0.0%) |
| 领取/释放 P50 中位数 (ms) | 4.705 | 4.736 | +0.7% |
| **领取/释放 P95 中位数 (ms)** | **7.404** (5.592 / 7.404 / 9.033) | **7.999** (7.048 / 9.059 / 7.999) | **+8.04%**（≤ 10% 阈值） |
| 领取/释放 P99 中位数 (ms) | 9.512 | 16.679 | +7.17 ms |
| 写入吞吐中位数 (ops/s) | 784.90 | 707.70 | -9.8% |
| `Innodb_row_lock_waits` 增量 | 0 / 0 / 0 | 0 / 0 / 0 | 无新增锁等待 |

---

## 7. Go/No-Go 合入判定

预设门禁：目标查询（`Pending` 与 `Processing`，`pageSize=50`）三轮 P95 中位数较 `C0` 至少降低 **≥ 15%**，其余关键读写场景 P95 退化 **≤ 10%**，0 新增错误、0 等价差异。

- **C1（仅候选索引）：NO-GO（否决）** — `Pending` P95 仅降 `3.4%`（未达 15%），且 `Mixed` P95 退化 `+20.3%`（超过 10%）；在未消除外层 6 表关联与 `filesort` 前，单换索引无法兑现收益。
- **C2（仅延迟关联）：独立达标，但非最优** — `Pending` `-60.9%`、`Processing` `-24.7%`、`Processed` `-63.6%`、`Mixed` `-47.6%`、写入 0 成本；但在办 P95 仍高达 `230.09 ms`，且多角色 `Pending`/`Processing` 仍退化为 `ALL` 全表扫描（100k 行）。
- **C3（候选索引 + 延迟关联）：GO（采纳合入）** — 两者协同彻底消除内层回表与排序（`Backward index scan; Using index`）：
  - 目标查询：`Pending` P95 **-83.1%**（`158.72 → 26.88 ms`），`Processing` P95 **-92.1%**（`305.46 → 24.09 ms`）；
  - 非目标读：`Processed` P95 **-64.6%**，`Mixed` P95 **-63.5%**，总吞吐由 `68.63 → 298.94 RPS`（**4.36x**）；
  - 写入回归：交替预热 3 轮 P95 **+8.04%**（≤ 10% 门禁）、P50 `+0.7%`、0 行锁等待；
  - 已知权衡与透明记录：写入 P99 尾部上升（`9.51 → 16.68 ms`，因领取/释放需同时维护 `owner` 与 `owner_id` 两条二级索引）且 100k 表索引体积增加 `+4.51 MB`；若业务写入比例极高，可通过下方回滚脚本单独撤回 C 批索引并保留 `C2`（延迟关联）获得 2.04x 读加速与 0 写成本。

---

## 8. 常规回归、归档核对与回滚演练（`regression-verification.txt`）

所有回归均在合入 C3 最终代码并启用默认 C3 配置后执行，退出码全部为 `0`：

- `python -X utf8 local/verify_archive.py`：PASS（8,156 历史样本、30 行汇总与 Phase 1–6 归档链接全部无损）
- `bocit-bdap` 单元测试：**27/27 PASS**（含新增 `DeferredJoinQueryTest` 5 项、`ApprovalStateTest` 7、`OwnershipShortTransactionTest` 6、`DuplicateFastStatusTest` 6、`RecoveryWorkerBoundedTest` 3）
- `boc-core-workflow` 单元测试：**10/10 PASS**
- 常规模式 `local/run.py --build` 启动后确认 `bocit_local.bdap_app` 索引为 `PRIMARY`, `execution_id`, `ref_no`, `ix_app_pending_c`, `ix_app_processing_c`
- **DDL 回滚实测**：在隔离库 `benchc_2cc5dd3a0f_10000` 执行 `docs/approval/round2/c/rollback-indexes.sql`，确认行数 `10000 → 10000` 无损、C 批两条索引已移除、`ix_app_pending` 已恢复
- 常规端到端脚本：`verify_state.py`、`verify_workflow.py`、`verify_approval.py`、`verify_notifications.py` 全通过
- 跨服务与通知一致性审计 `audit_notifications.py 873 900`（本次新建 28 笔申请）：0 无效终态、79/79 历史任务与回执匹配、0 意见不一致、135/135 通知投递一致、0 过期或不可追溯提醒，**PASS**

---

## 9. 复测命令与回退方案

### 一键复测命令

```powershell
# 1. 历史归档与全部单元测试
python -X utf8 local/verify_archive.py
mvn.cmd -B -ntp -pl bocit-bdap -am "-Dtest=ApprovalStateTest,OwnershipShortTransactionTest,DuplicateFastStatusTest,RecoveryWorkerBoundedTest,DeferredJoinQueryTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-DfailIfNoTests=false" test
mvn.cmd -B -ntp -f boc-core-workflow/pom.xml test

# 2. 独立 C 批全量实验（先确保无其他本地服务运行）
python -X utf8 local/bench_c.py all
python -X utf8 local/run.py --stop

# 3. 常规模式完整回归（按实际新增 ID 区间执行 audit_notifications.py）
python -X utf8 local/run.py --build
python -X utf8 local/verify_state.py
python -X utf8 local/verify_workflow.py
python -X utf8 local/verify_approval.py
python -X utf8 local/verify_notifications.py
python -X utf8 local/audit_notifications.py <first_id> <last_id>
python -X utf8 local/run.py --stop
```

### 回退步骤（零数据破坏，SQL 开关与索引开关解耦）

1. **仅关闭延迟关联 SQL（需重启应用生效；不影响索引策略）**：
   - 停服后使用 `python -X utf8 local/run.py --deferred-join=false` 启动（或向 JVM 传递 `--bocit.query.deferred-join=false` / 将 `application-local.yml` 中 `bocit.query.deferred-join` 改为 `false` 后重启应用）。
2. **仅撤销本批新增索引并跨重启保持（不触碰业务数据与 `ix_comment_review`，不影响 SQL 开关）**：
   - 方式 A：对目标 MySQL 库执行 `docs/approval/round2/c/rollback-indexes.sql`（先建 `ix_app_pending`，再幂等删除 `ix_app_pending_c`、`ix_app_processing_c`，并在 `bdap_index_policy` 持久化 `mode='baseline'`，后续普通 `local/run.py` 连续重启仍保持回滚状态）。
   - 方式 B：停服后直接以 `python -X utf8 local/run.py --index-policy=baseline` 启动（自动持久化 `baseline`）；如需重新启用 C 批索引，使用 `python -X utf8 local/run.py --index-policy=c3`。
3. **代码整批回退**：`git revert <C_COMMIT_SHA>` 或检出基线 `9b2c0b1df878dd64a50fb71dbb60c4f5716c74fa`。

---

## 10. 原始证据清单

- `docs/approval/round2/c/equivalence-10k.json`：10k 全量结果等价性核对结果（4 组 × 454 次检查）
- `docs/approval/round2/c/sql-probes-100k.json`：100k 独立清表 SQL 调用数、检查行数与 `EXPLAIN` 计划（`pageSize=20, 50`，单角色 + 多角色）
- `docs/approval/round2/c/perf-samples-100k.csv`：100k 三轮交替 30s 稳态压测逐请求原始样本（51,395 条）
- `docs/approval/round2/c/perf-summary-100k.csv`：逐轮分场景统计表
- `docs/approval/round2/c/perf-aggregate-100k.json`：三轮中位数汇总与交替顺序记录
- `docs/approval/round2/c/write-regression-100k.json`：100k 交替预热写入回归与索引体积记录
- `docs/approval/round2/c/experiment-output.txt` & `probe-and-write-output.txt`：实验完整控制台输出
- `docs/approval/round2/c/regression-verification.txt`：归档核对、单元测试、回滚演练与常规回归输出
- `docs/approval/round2/c/rollback-indexes.sql`：只撤销 C 批索引的幂等回滚 DDL
- `docs/approval/round2/c/code-changes.diff`：相对 B2 基线 `9b2c0b1` 的可审查代码差异
