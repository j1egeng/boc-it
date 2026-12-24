# C 批次独立验收返工报告（C-R1 / C-R2 / C-R3）

- **返工起点（独立验收基线）**：`d815ae2f649665efe0fd7dbe2ea902f981c8e2ef`
- **分支**：`codex/approval-query-experiments`
- **本返工范围**：仅修复 C-R1（空库启动失败）、C-R2（索引回滚无法跨重启保持）、C-R3（压测真实 B2 基线规范化）；未改动业务 SQL、索引列结构、压测造数脚本，亦未修改 A / B2 已通过实现或 Phase 1–6 历史归档。

---

## 1. 问题根因分析

1. **C-R1（全新数据库首次启动失败）**：
   - `d815ae2` 的 `local/run.py:start()` 在 `database()` 后立即调用 `ensure_query_indexes_c('bocit_local')`，尝试创建依赖 `owner_id` 列的 `ix_app_processing_c`。
   - 但 `owner_id` 与 `task_id` 是在后续 `migrate_approvals() -> ensure_approval_columns('bocit_local')` 才补齐的，因此全新空库和未补列的旧库首次启动均报 `ERROR 1072 (42000): Key column 'owner_id' doesn't exist in table`。
2. **C-R2（索引回滚无法跨重启保持 & 重复建删旧索引）**：
   - `d815ae2` 每次启动固定先执行 `ensure_task_indexes()`（创建 `ix_app_pending`）再执行 `ensure_query_indexes_c()`（创建新索引并删除 `ix_app_pending`），无持久化索引策略。
   - 执行 `rollback-indexes.sql` 恢复 `ix_app_pending` 后，只要重启 `local/run.py`，新索引便会被强制重装，旧索引被再次删除；此外 `docs/approval/round2/c/README.md` 将修改启动参数误述为“运行期秒级关闭”，实际需重启应用进程。
3. **C-R3（压测基线来源规范化）**：
   - `d815ae2` 的 `local/bench_c.py` 仅构建当前源码一份 WAR，通过 `--bocit.query.deferred-join=false` 模拟 C0/C1，与直接运行真实 B2 基线 `9b2c0b1` 存在口径差异（如新版映射增加了 `commentId`）。

---

## 2. 修改文件与具体职责

| 文件 | 职责 |
| --- | --- |
| `local/run.py` | 1）调整 `start()` 初始化顺序：`database() -> mappers() -> workflow() -> migrate_approvals() -> reconcile_task_indexes()`，确保补列先于建索引；2）新增持久化索引策略表 `bdap_index_policy` 与 `reconcile_task_indexes()`，支持 `--index-policy=c3\|baseline`（或环境变量 `BOCIT_INDEX_POLICY`）及独立 SQL 开关 `--deferred-join=true\|false`，先建目标索引再删旧索引，避免每次启动先建再删；3）支持可选环境变量 `BOCIT_DATA_DIR` 供隔离测试目录使用（默认 `.local` 行为不变）；保留 `ensure_task_indexes()` 供 `local/bench.py` 使用 |
| `docs/approval/round2/c/rollback-indexes.sql` | 调整为先幂等恢复 `ix_app_pending`、再删除 `ix_app_pending_c` 与 `ix_app_processing_c`，并向 `bdap_index_policy` 写入 `mode='baseline'`，保证后续普通重启保持回滚；保留 `ix_comment_review` 与全部业务数据 |
| `docs/approval/round2/c/README.md` | 更正 `--bocit.query.deferred-join=false` 需重启应用生效的表述，同步 SQL 开关与持久化索引开关的解耦回退说明（保留原 C 批所有测试数据） |
| `local/bench_c.py` | 新增 `--mode real\|simulated`（默认 `real`）、`--baseline-ref`（默认 `9b2c0b1df878dd64a50fb71dbb60c4f5716c74fa`）与 `--out-dir`；`real` 模式通过 `git archive` 独立构建 B2 基线 WAR+mapper 与候选版 WAR+mapper 并输出 `build-manifest.json` 及各 JSON 产物 `provenance`（含 commit SHA、WAR SHA256、mapper 路径）；对无 `commentId` 的真实 `9b2c0b1` 已办列表用可比字段 `(appId, checker, actionType, createdTime)` + 多记录条数断言校验，对候选版保持精确 `commentId` 断言 |
| `local/verify_c_rework.py` | 自动化验证脚本：两个全新隔离 ASCII 目录首次启动（常规与 `--b1-test`）、重复启动幂等、旧库无损升级、执行 `rollback-indexes.sql` 后连续两次重启保活、独立 SQL 开关切换及重新启用 `--index-policy=c3` |

---

## 3. 修复前后行为对比

| 场景 | 修复前（`d815ae2`） | 修复后（C 返工） |
| --- | --- | --- |
| 全新空库常规首次启动 / `--b1-test` 首次启动 | 退出码 1，`ERROR 1072: Key column 'owner_id' doesn't exist` | 均一次启动成功（退出码 0），无需任何手工补列 |
| 未补列旧库升级（无 `owner_id`/`task_id`，含 `ix_app_pending`） | 建索引失败 | 自动补列、保留全部业务行并平滑升级至 `c3` 索引 |
| 重复启动 `local/run.py` | 每次先重建 `ix_app_pending` 再删除 | 读取持久化策略，目标索引已存在时 0 次无效建删 |
| 执行 `rollback-indexes.sql` 后连续重启 2 次 | 第 1 次重启即覆盖回 `ix_app_pending_c/processing_c` | 连续 2 次重启保持 `mode='baseline'` 与 `ix_app_pending`，`ix_comment_review` 与业务行完好 |
| SQL 开关与索引开关 | 仅 SQL 有开关，索引无法独立控制 | `--deferred-join=true\|false` 与 `--index-policy=c3\|baseline` 严格分离 |
| `bench_c.py` 基线来源 | 单 WAR 开关模拟 | 默认 `--mode real --baseline-ref 9b2c0b1`，分别构建并校验真实 B2 与候选 WAR+mapper，记录完整 `provenance` |

---

## 4. 自动化验证结果与数据库核对

### 4.1 C-R1 & C-R2 隔离环境验证（`c-r1-r2-verification.json` / `c-r1-r2-output.txt`）

在完全隔离的临时 ASCII 目录（`BOCIT_DATA_DIR`，不触碰 `.local/` 日常演示库）中全部通过，退出码 `0`：

| 阶段 | `bdap_index_policy` | `bdap_app` `ix_*` 索引（可见性 / 列序） | `bdap_comment` | 行数 |
| --- | --- | --- | --- | ---: |
| 全新库 #1（常规首次启动） | `c3` | `ix_app_pending_c` (`YES`), `ix_app_processing_c` (`YES`)；无 `ix_app_pending` | `ix_comment_review` (`YES`) | 1 / 1 |
| 全新库 #1（重复启动） | `c3` | 同上（幂等，无重删重建） | `ix_comment_review` (`YES`) | 1 / 1 |
| 全新库 #2（`--b1-test` 首次启动 + 写入在途单） | `c3` | `ix_app_pending_c` (`YES`), `ix_app_processing_c` (`YES`) | `ix_comment_review` (`YES`) | 2 / 1 |
| 执行 `rollback-indexes.sql` 后 | `baseline` | 仅 `ix_app_pending` (`YES`: `assign_group,assignee,owner,submitted_time,id,app_created_by`) | `ix_comment_review` (`YES`) | 2 / 1 |
| 回滚后连续重启 #1 | `baseline` | 仅 `ix_app_pending` (`YES`)，候选索引未重装 | `ix_comment_review` (`YES`) | 2 / 1 |
| 回滚后连续重启 #2 | `baseline` | 仅 `ix_app_pending` (`YES`)，候选索引未重装 | `ix_comment_review` (`YES`) | 2 / 1 |
| 独立关闭 SQL（`--deferred-join=false`） | `baseline` | 仅 `ix_app_pending` (`YES`)，列表接口 HTTP 200 | `ix_comment_review` (`YES`) | 2 / 1 |
| 重新启用（`--index-policy=c3`）+ 再重启 | `c3` | 恢复 `ix_app_pending_c` & `ix_app_processing_c`，在途单 `CR-INFLIGHT-001` 完好 | `ix_comment_review` (`YES`) | 2 / 1 |
| 旧库无损升级（初始无 `owner_id`/`task_id`、有 `ix_app_pending` 与旧记录 `LEG-001`） | `c3` | 自动补齐 `owner_id`,`task_id`，升级至 `c3` 索引，旧行 `LEG-001` 完好 | `ix_comment_review` (`YES`) | 2 / 1 |

### 4.2 C-R3 真实 `9b2c0b1` 基线 vs 候选版核对（`c-r3-real-baseline-output.txt`）

- **构建产物溯源**：
  - `C0` / `C1`（真实 B2 `9b2c0b1df878dd64a50fb71dbb60c4f5716c74fa`，`git-archive` 构建）：`war_sha256 = 15e082a10bb7f0c2...`，mapper 源 `.local/bench_c/baseline/mapper`
  - `C2` / `C3`（候选版，working-tree 构建）：`war_sha256 = d9db14eece2701e7...`，mapper 源 `.local/bench_c/candidate/mapper`
- **10k 全量结果等价性（`equivalence-10k.json`）**：
  - `C0`（real `9b2c0b1`, `comparable_fields_without_commentId` + 重复审批 2,000 条全量计数）：**0 差异**（454 次检查）
  - `C1`（real `9b2c0b1`, `comparable_fields_without_commentId` + 重复审批 2,000 条全量计数）：**0 差异**（454 次检查）
  - `C2`（candidate, `exact_commentId`）：**0 差异**（454 次检查）
  - `C3`（candidate, `exact_commentId`）：**0 差异**（454 次检查）
- **100k SQL 探针与执行计划（`sql-probes-100k.json`）**：真实 `9b2c0b1` 与候选版 48 组探针与先前交付及独立验收完全一致（单角色首屏 50 条：待办 `48,053 -> 10,353`、在办 `85,053 -> 5,353`、已办 `180,053 -> 40,453`）。
- **性能对照说明**：本返工未改动任何业务 SQL、索引列或造数规则，三轮性能与写入门槛已由原 `docs/approval/round2/c/`（`Pending -83.1%`、`Processing -92.1%`、写 P95 `+8.04%`）及独立验收真实 B2 对照（`Pending -77.82%`、`Processing -89.78%`、写 P95 `+0.96%`）双验证满足要求；历史归档 `python -X utf8 local/verify_archive.py` 退出码 `0`。

---

## 5. 实际测试命令与退出码

```powershell
# 1. C-R1 / C-R2 全套隔离库验证（自动创建并清理临时 ASCII 数据目录） -> 退出码 0
python -X utf8 local/verify_c_rework.py

# 2. C-R3 真实 B2 (9b2c0b1) 基线构建、10k 等价与 100k SQL 探针 -> 退出码 0
python -X utf8 local/bench_c.py build --mode real --baseline-ref 9b2c0b1df878dd64a50fb71dbb60c4f5716c74fa --out-dir docs/approval/round2/c-rework
python -X utf8 local/bench_c.py verify --mode real --baseline-ref 9b2c0b1df878dd64a50fb71dbb60c4f5716c74fa --out-dir docs/approval/round2/c-rework
python -X utf8 local/bench_c.py probe --mode real --baseline-ref 9b2c0b1df878dd64a50fb71dbb60c4f5716c74fa --out-dir docs/approval/round2/c-rework
python -X utf8 local/run.py --stop

# 3. 历史归档只读校验 -> 退出码 0
python -X utf8 local/verify_archive.py
```

---

## 6. 已知风险与回滚步骤

- **已知风险**：SQL 开关（`--deferred-join` / `bocit.query.deferred-join`）属于应用启动参数，变更后需重启 Java 应用进程生效，不支持热切换；`bdap_index_policy` 仅用于本地 MySQL 启动器持久化索引策略，生产 SQL Server 环境不读取该表。
- **回滚步骤**：
  1. 仅撤销 C 批索引并跨重启保持：执行 `docs/approval/round2/c/rollback-indexes.sql` 或使用 `python -X utf8 local/run.py --index-policy=baseline` 启动。
  2. 仅关闭延迟关联 SQL：停服后使用 `python -X utf8 local/run.py --deferred-join=false` 启动。
  3. 撤销本返工代码：`git revert <C_REWORK_SHA>`。

---

## 7. 证据文件清单

- `docs/approval/round2/c-rework/c-r1-r2-verification.json` & `c-r1-r2-output.txt`
- `docs/approval/round2/c-rework/equivalence-10k.json` & `sql-probes-100k.json`（含真实 `9b2c0b1` 构建 `provenance`）
- `docs/approval/round2/c-rework/c-r3-real-baseline-output.txt`
- `docs/approval/round2/c-rework/code-changes.diff`
