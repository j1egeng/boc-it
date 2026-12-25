# B1 批次最终定向返工报告（自动办结刷新回归 & `querySeq` 回收）

- **返工起点（二次复验基线）**：`6c484ae495c695dc4d6aba98e48c6f45dc1e2e5a`
- **分支**：`codex/approval-query-experiments`
- **范围约束**：仅修改 `approval.js` 前端状态处理与 B1 自动化回归测试脚本；未修改审批权限、幂等、重试、B2、C、后端接口或数据库，未覆盖历史证据目录。

---

## 1. 问题根因分析

1. **自动办结后在办列表不刷新**：
   - `6c484ae` 的 `queryStatus()` 在调用回调 `onResult()` 前先执行了 `markSettledDone(id)`，随后 `startBatchPolling()` 回调以 `if (res.stale || isSettledDone(task.requestId))` 短路返回，导致**首次有效自动完成**也被误判为“已完成/过期”分支，跳过了 `$.table.refresh()`。
2. **`querySeq` 无界累积已完成操作号**：
   - `settledDoneMap` 有 500 条 LRU 上限，但独立的 `querySeq` 仅写入不清理；单页长期打开持续完成操作时，`querySeq` 键数会随累计完成数线性增长（500 / 1,000 / 1,500）。

---

## 2. 修改文件与具体职责

| 文件 | 职责 |
| --- | --- |
| `bocit-bdap/src/main/resources/static/js/approval.js` | 1）在 `queryStatus()` 中先记录 `wasAlreadySettled = isSettledDone(id)` 再调用 `markSettledDone(id)`，向回调明确返回 `stale: st === "DONE" && wasAlreadySettled` 与 `newlySettled: st === "DONE" && !wasAlreadySettled`；2）在 `startBatchPolling()` 中仅对 `res.stale` 走静默短路，对首次有效 `DONE`（`res.newlySettled`）以及手动 `queryBatchItem` / `checkTracked` 确认 `DONE` 调用防抖合并刷新 `scheduleTableRefresh()`（120 ms 防抖，合并集中完成并保证最后一笔完成必触发一次刷新；过期/重复回调 0 刷新）；3）新增 `inFlightQueryCount[sk]` 引用计数与 `finishQuery()`：每次 `GET` 发起递增、回调结束递减；当且仅当该 `(actor, requestId)` 无在途 `GET` 且无待执行 `pollTimers[sk]` 时回收 `querySeq[sk]`（有重叠旧请求在途时保留序号直至全部旧回调返回并判定 `stale` 后再一并释放） |
| `local/verify_b1_rework_ui.js` | 新增 `real-auto-refresh`（真实自动办结无手动点击验证在办表自动移除）、`query-seq-bounds`（500/1,000/1,500 累计完成 + 重叠在途序号保活与回收 + 同账号多号独立性白盒验证）及 `edge-suite` 集中完成合并刷新与过期回调零刷新断言 |
| `local/verify_b1_rework.py` | 纳入 `query_seq_bounds` 与 2 轮真实 `run_auto_done_refresh(rounds=2)` |

---

## 3. 修复前后对比（含列表快照与白盒计数）

### 3.1 自动办结后在办列表刷新（`auto.py` × 2 & `verify_b1_rework.py` × 2）

| 阶段 / 样本 | `before`（提交前） | `afterAutoDone`（自动 `DONE` 后，无手动点击） | `listProcessing` 读取次数 | 服务端 `apiContains` | DB 状态 / 意见 |
| --- | --- | --- | ---: | --- | --- |
| 修复前 `6c484ae`（原复验 #4/#5） | `inList=true, processVisible=true` | **`inList=true, processVisible=true`**（未刷新） | 1 → 1 | `false` | `DONE 2` / 1 |
| 修复后 `auto.py` #1（`#1`） | `inList=true, canApprove=true, processVisible=true` | **`inList=false, canApprove=false, processVisible=false, tracked=[], batchState="DONE"`** | **1 → 2** | `false` | `DONE 2` / 1 |
| 修复后 `auto.py` #2（`#2`） | `inList=true, canApprove=true, processVisible=true` | **`inList=false, canApprove=false, processVisible=false, tracked=[], batchState="DONE"`** | **1 → 2** | `false` | `DONE 2` / 1 |
| 修复后 `verify_b1_rework`（`#5`, `#6`） | `inList=true, processVisible=true` | **`inList=false, processVisible=false, tracked=[], batchState="DONE"`** | **1 → 2** | `false` | `DONE 2` / 1 |

集中完成防抖验证（`edge-suite`）：3 笔同窗快速完成合并为 `1` 次 `$.table.refresh()`；随后重复已办回调触发 `0` 次额外刷新。

### 3.2 `querySeq` 内存回收（`query-map.js` & `query-seq-bounds`）

| 累计完成不同操作数 | 修复前 `querySeq` 键数 | 修复后 `querySeq` 键数 | `inFlight` | `doneCache` | `timers` | `tracked` |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 500 | 500 | **0** | 0 | 500 | 0 | 0 |
| 1,000 | 1,000 | **0** | 0 | 500 | 0 | 0 |
| 1,500 | 1,500 | **0** | 0 | 500 | 0 | 0 |

重叠在途验证（`query-seq-bounds`）：A 发出 `seq=1`（挂起）、同账号 B 发出 `seq=1`（挂起）、A 发出 `seq=2` 并返回 `MANUAL` 时，`sequences=2, inFlight=2`（A 序号未被提前删除）；随后 A 的旧 `seq=1` 返回 `RETRY` 被正确判定 `stale=true` 丢弃且 A 回收（`sequences=1, inFlight=1`）；最后 B 完成 `DONE` 后全部归零（`sequences=0, inFlight=0`）。

---

## 4. 全套隔离复验与数据库全量审计（`b1-rework-r3-output.txt`）

全部命令运行于全新隔离 ASCII 目录（`BOCIT_DATA_DIR`），结束后停服并清理临时目录，退出码全部为 **`0`**：

| 序号 | 测试项 | 覆盖范围 / 关键结果 | 退出码 |
| --- | --- | --- | ---: |
| 1 | `local/verify_archive.py` | 8,156 历史样本、30 行汇总与归档链接 | `0` |
| 2 | 独立脚本 `query-map.js` | 500 / 1,000 / 1,500 均 `sequences=0, doneCache=500, timers=0` | `0` |
| 3 | `bocit-bdap` & `boc-core-workflow` 单测 | 27/27 + 10/10 PASS | `0` |
| 4 | 独立脚本 `auto.py` × 2（`#1`, `#2`） | 均 `posts=1, readsAfter=2, inList=false, processVisible=false, DONE 2, comments=1` | `0` |
| 5 | 独立脚本 `late-get.py` × 2（`#3`, `#4`） | 均 `afterDelayedGet.tracked=[], afterReload.tracked=[], DONE 2, comments=1` | `0` |
| 6 | 独立脚本 `quota.js` | `afterDone=[[8002,"MANUAL"]]`, `exported=["#8002"]`, `restored` 无警告无复活 | `0` |
| 7 | `local/verify_b1_rework.py`（`#5..#32`） | `query_seq_bounds` + 2 轮自动刷新 + 21 条真实 `PENDING`（0 丢失 + `DONE` 清理） + 2 轮真实乱序 + 全量边界/断网/隔离/降级/合并刷新 + 3 轮精确 `1.0/req` SQL 追踪 | `0` |
| 8 | `local/verify_b1.py`（`#33..#48`） | 10×4 重复请求 P50 `8.80 ms`、**P95 `10.08 ms`**（≤ 500 ms）、轮均 SQL `1.0/req`、权限/指纹冲突/混合批量全 PASS | `0` |
| 9 | `local/verify_b1.py --ui`（`#49..#52`） | 4 态混合批量浏览器 UI PASS | `0` |
| 10 | `local/audit_notifications.py 1 52` | **全部 52 笔申请（含最后 4 张浏览器混合批量单 `#49..#52`）**：52 办结 / 0 无效终态 / 104 回执与历史任务全匹配 / 0 意见不一致 / 208 唯一通知全一致 / 0 异常提醒 | `0` |

---

## 5. 复测命令与回滚步骤

```powershell
# 1. 历史归档与单元测试 -> 退出码 0
python -X utf8 local/verify_archive.py
mvn.cmd -B -ntp -pl bocit-bdap -am "-Dtest=ApprovalStateTest,OwnershipShortTransactionTest,DuplicateFastStatusTest,RecoveryWorkerBoundedTest,DeferredJoinQueryTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-DfailIfNoTests=false" test
mvn.cmd -B -ntp -f boc-core-workflow/pom.xml test

# 2. 隔离目录执行全部 B1 回归与全量审计（配置 BOCIT_DATA_DIR 与 NODE_PATH） -> 退出码 0
python -X utf8 local/run.py --build --b1-test
python -X utf8 local/verify_b1_rework.py --out docs/approval/round2/b1-rework-r3/b1-rework-results.json
python -X utf8 local/verify_b1.py --out docs/approval/round2/b1-rework-r3/b1-benchmark.json
python -X utf8 local/verify_b1.py --ui --out docs/approval/round2/b1-rework-r3/b1-batch-ui.json
python -X utf8 local/audit_notifications.py 1 <last_id>
python -X utf8 local/run.py --stop
```

- **回滚步骤**：本次仅改动 `approval.js` 与测试脚本，无后端或数据库变更，`git revert <B1_R3_COMMIT_SHA>` 即可完整回退。

---

## 6. 证据文件清单

- `docs/approval/round2/b1-rework-r3/b1-rework-r3-output.txt`
- `docs/approval/round2/b1-rework-r3/b1-rework-results.json`
- `docs/approval/round2/b1-rework-r3/b1-benchmark.json`
- `docs/approval/round2/b1-rework-r3/b1-batch-ui.json`
- `docs/approval/round2/b1-rework-r3/code-changes.diff`
