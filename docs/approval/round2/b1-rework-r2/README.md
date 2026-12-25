# B1 批次二次独立复验返工报告（B1-R3 / B1-R4）

- **返工起点（二次复验基线）**：`d52688717f026324919ccae062f0b7a7ef47c018`
- **分支**：`codex/approval-query-experiments`
- **范围约束**：仅修改 `approval.js` 前端状态跟踪与 B1 返工自动化测试脚本；未修改审批权限、幂等、重试、A 批短事务、B2 调度、C 批查询与索引，亦未覆盖此前任何失败或成功证据目录。

---

## 1. 问题根因分析

1. **B1-R3（查询响应乱序：迟到的旧响应将已确认 `DONE` 的操作重新写入待查列表）**：
   - `d526887` 中 `approval.js` 的自动轮询（`startBatchPolling` / `follow`）与手动查询（`queryBatchItem` / `checkTracked`）分别独立发出 `GET /bdap/bdapApp/recovery/{requestId}`，回调内无请求序保护也无终态 `DONE` 守卫。
   - 当自动轮询较早发出的 `RETRY` 响应因网络延迟晚于手动查询得到的 `DONE` 响应到达时，旧回调仍执行 `remember({state: "PENDING"})` 并将任务重新塞回 `sessionStorage` 与 `#approval-tracked-panel`，同时可能继续调度后续轮询定时器。
2. **B1-R4（存储降级期间读取了过期的 `sessionStorage`，复活已办结记录）**：
   - `d526887` 的 `loadTracked()` 在 `storageError` 置位后仍先读取 `sessionStorage` 中的旧快照（如写满前写入的 `#8001 PENDING`），再把 `memoryTracked` 中缺失项追加上去，导致在存储受限期间被标记为 `DONE` 并从内存移除的 `#8001` 从过期 `sessionStorage` 重新复活；存储恢复后再次写入又会把复活的 `#8001` 持久化回去。

---

## 2. 修改文件与具体职责

| 文件 | 职责 |
| --- | --- |
| `bocit-bdap/src/main/resources/static/js/approval.js` | 1）**B1-R3**：新增按 `(actorScope, requestId)` 隔离的单调查询序号 `querySeq`、有界 LRU 终态缓存 `settledDoneMap`（上限 500，避免无界增长）与活跃轮询定时器表 `pollTimers`；`DONE` 终态单调生效并立即清理该操作号的待执行定时器；任何晚于新查询（`mySeq < querySeq`）或晚于 `DONE` 到达的 `RETRY`/`RUNNING`/`PENDING`/失败回调一律判定 `stale: true` 丢弃，既不写回待查清单，也不降级批量行或重启轮询；不同 `requestId` 彼此完全独立，且不阻塞手动刷新；2）**B1-R4**：以按用户键隔离的 `degradedByKey[storageKey]` 替代原全局 `memoryTracked`/`storageError`；某用户触发存储写失败期间，`loadTracked()` 直接以该用户最新内存清单为唯一权威源，绝不合并过期 `sessionStorage`；更新/删除/清空均直接作用于内存权威源；待存储恢复且下一次 `saveTracked()` 成功写回（或空清单 `removeItem` 成功）后清除降级态与告警 |
| `local/verify_b1_rework_ui.js` | 新增 `real-late-get` 真实链路复现模式（暂缓首次真实 `RETRY` 响应 → 等待服务端 `DONE` → 点击手动查询 → 放行延迟响应 → 等待 >1 个轮询周期确认无额外轮询 → 刷新验证零复活），并在 `edge-suite` 补充 B1-R4 完整降级生命周期（有旧记录时触发 `QuotaExceededError` → 新增/更新/`DONE` 删除/恢复同步/刷新/降级下清空最后一条）及 B1-R3 乱序守卫（`DONE` 后迟到网络中断、`MANUAL` 后迟到 `RETRY`、同批多 `requestId` 独立性） |
| `local/verify_b1_rework.py` | 新增 `run_late_get_race(rounds=2)`，连续对 2 笔真实申请执行 `503(once)` + 真实延迟响应复验并核对数据库 `bdap_recovery` 与 `bdap_comment` |

---

## 3. 修复前后行为对比（含时间线）

### B1-R3 时间线对比（真实请求）

| 步骤 | 修复前（`d526887`） | 修复后（本轮实测 `#1`、`#2`、`#24`、`#25`） |
| --- | --- | --- |
| 1. `POST processAll`（首调 503） | 返回 `PENDING`，启动自动轮询 | 同左（`posts = 1`） |
| 2. 自动轮询 #1 收到 `RETRY`（暂缓放行） | 等待中 | 等待中（`mySeq = 1`） |
| 3. 后台补偿完成，用户点击“查原号进度” | 手动查询返回 `DONE`，批量行 `DONE`，待查清空 | 手动查询（`mySeq = 2`）返回 `DONE`，记入有界 `settledDone` 并取消定时器，批量行 `DONE`，待查清空 |
| 4. 放行第 2 步延迟的 `RETRY` 响应 | **待查列表重新写入 `PENDING`** | `mySeq < querySeq` 且 `isSettledDone` 命中，`stale` 丢弃：批量行保持 `DONE`，待查列表保持 `[]`，后续 2 秒内 `extraGetsAfterRelease = 0` |
| 5. 刷新页面并核对 DB | **刷新后仍残留 `PENDING`** | 刷新后 `tracked = []`，DB `DONE (attempts=2)`、`check comments = 1` |

### B1-R4 对比（存储写满降级）

| 步骤 | 修复前（`d526887`） | 修复后（`quota.js` 与 `edge-suite` 实测） |
| --- | --- | --- |
| 1. 正常写入 `#8001 PENDING` | `[[8001, "PENDING"]]` | `[[8001, "PENDING"]]`，无警告 |
| 2. 注入 `QuotaExceededError`，新增 `#8002 MANUAL` | `[[8002, "MANUAL"], [8001, "PENDING"]]`，告警可见 | 同左，导出含 `#8002`、`#8001` |
| 3. 降级期间将 `#8001` 置为 `DONE` | **仍含 `#8001`（过期存储复活）** | 仅剩 `[[8002, "MANUAL"]]`，导出仅含 `#8002`，告警保持 |
| 4. 恢复存储写入再更新 `#8002` 并刷新 | **`#8001` 重新落盘复活且警告消失** | 告警消失，仅剩 `[[8002, "MANUAL"]]`，刷新后仍仅剩 `[[8002, "MANUAL"]]` |
| 5. 降级期间将最后一条 `#8002` 也置为 `DONE` | 未覆盖 | `removeItem` 清空过期键，`tracked = []`，刷新后 `0` 条 |

---

## 4. 旧版 v1 → v2 升级前保存与找回说明

- 旧版 `bocit.approval.tracked.v1` 未区分登录用户，存在同浏览器标签页跨账号暴露操作号的风险；因此新版前端不会将无归属的共享 `v1` 列表直接导入当前账号，而是在首次加载时安全清除 `v1` 键。
- **升级前操作指引**：
  1. 在部署新版前端前，若操作员浏览器仍有未办结的待核对操作号，应先等待在途审批办结或提前复制留存页面上的原操作号（UUID）。
  2. 升级后若仍有已知原操作号需要核对，可直接通过已登录本人账号调用只读接口 `GET /it/bdap/bdapApp/recovery/{requestId}` 查询（后端强制校验归属，非本人或非管理员拒绝访问），或由管理员在补偿列表中按操作号/申请单号核对并重排。

---

## 5. 自动化验证结果与退出码（`b1-rework-r2-output.txt`）

全部在全新隔离 ASCII 目录（`BOCIT_DATA_DIR`）执行，不污染 `.local/` 日常演示库，全部退出码为 **`0`**：

- `local/verify_archive.py`：PASS（8,156 历史样本、30 行汇总）
- `bocit-bdap` 单元测试：**27/27 PASS**；`boc-core-workflow` 单元测试：**10/10 PASS**
- **独立复验原失败脚本原样复跑**：
  - `late-get.py` 第 1 次（`#1`）：`afterDelayedGet.tracked = []`、`afterReload.tracked = []`、`DB state DONE 2`、`check comments 1` — **PASS (exit 0)**
  - `late-get.py` 第 2 次（`#2`）：`afterDelayedGet.tracked = []`、`afterReload.tracked = []`、`DB state DONE 2`、`check comments 1` — **PASS (exit 0)**
  - `quota.js`：`afterDone.tracked = [[8002,"MANUAL"]]`、`exported = ["#8002"]`、`restored.tracked = [[8002,"MANUAL"]]`、`warning = false` — **PASS (exit 0)**
- **`local/verify_b1_rework.py`**（`b1-rework-results.json`）：
  - 真实 21 条 `PENDING` 批量（`#3..#23`）：`postCount=1`、刷新前后均 `21/21`（丢失 `0`）、最终 `DONE=21`、`DONE` 清理后 `0/0`（0 写入 POST）；
  - 真实乱序 2 轮（`#24`、`#25`）：均 `afterReload=[]`、`extraGetsAfterRelease=0`、`DONE 2`、`comments=1`；
  - `ui_edge_suite`：20/21/50/100 边界、累计 120 条、4 类载荷响应中断、轮询上限、账号切换隔离、存储降级完整生命周期（含更新/删除/恢复/刷新/清空）、迟到错误及乱序 `RETRY/MANUAL` 守卫全部 PASS；
  - 3 轮 SQL 追踪（`#26..#28`）：每轮 4 并发重复精确 4 条 `bdap_recovery SELECT`（`1.0/req`）。
- **`local/verify_b1.py`**（`b1-benchmark.json`，`#29..#44`）：重复请求 P50 `8.66 ms`、**P95 `11.15 ms`**（≤ 500 ms）、最大 `33.11 ms`、轮均 SQL `1.0/req`、权限/指纹冲突/混合批量全部 PASS。
- **`local/verify_b1.py --ui`**（`b1-batch-ui.json`，`#45..#48`）：4 态混合批量 Chrome UI PASS。
- **跨服务与通知审计 `audit_notifications.py 1 44`**：44 申请全部办结、0 无效终态、88/88 历史任务与回执匹配、0 意见不一致、176/176 通知投递一致、0 异常提醒 — **PASS**。

---

## 6. 复测命令与回滚步骤

```powershell
# 1. 历史归档与单元测试 -> 退出码 0
python -X utf8 local/verify_archive.py
mvn.cmd -B -ntp -pl bocit-bdap -am "-Dtest=ApprovalStateTest,OwnershipShortTransactionTest,DuplicateFastStatusTest,RecoveryWorkerBoundedTest,DeferredJoinQueryTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-DfailIfNoTests=false" test
mvn.cmd -B -ntp -f boc-core-workflow/pom.xml test

# 2. 隔离目录执行 B1 返工及原 B1 全套验证（配置 BOCIT_DATA_DIR 与 NODE_PATH） -> 退出码 0
python -X utf8 local/run.py --build --b1-test
python -X utf8 local/verify_b1_rework.py --out docs/approval/round2/b1-rework-r2/b1-rework-results.json
python -X utf8 local/verify_b1.py --out docs/approval/round2/b1-rework-r2/b1-benchmark.json
python -X utf8 local/verify_b1.py --ui --out docs/approval/round2/b1-rework-r2/b1-batch-ui.json
python -X utf8 local/audit_notifications.py 1 <settled_last_id>
python -X utf8 local/run.py --stop
```

- **回滚步骤**：本次返工仅改动 `approval.js` 与测试脚本，无任何数据库或后端契约变更，`git revert <B1_R2_COMMIT_SHA>` 即可完整回退。
- **已知边界**：有界 `settledDone` 缓存保存在单页内存中（上限 500 条），页面刷新后清空；刷新后已办结项已从 `sessionStorage` 移除且不会重新进入自动轮询，若用户手动再次查询一个旧已办号，服务端仍会直接返回 `DONE`。

---

## 7. 证据文件清单

- `docs/approval/round2/b1-rework-r2/b1-rework-r2-output.txt`（含 `late-get.py` × 2、`quota.js`、`verify_b1_rework.py`、`verify_b1.py`、`verify_b1.py --ui` 及 `audit_notifications.py 1 44` 完整输出与退出码）
- `docs/approval/round2/b1-rework-r2/b1-rework-results.json`
- `docs/approval/round2/b1-rework-r2/b1-benchmark.json`
- `docs/approval/round2/b1-rework-r2/b1-batch-ui.json`
- `docs/approval/round2/b1-rework-r2/code-changes.diff`
