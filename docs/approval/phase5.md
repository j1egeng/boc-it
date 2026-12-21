# 第五阶段 · 审批跨服务对账与补偿

以申请号、流程实例 ID、当前任务 ID 和操作号关联业务库与 Activiti。目标是在超时或进程退出后，能判断原操作是否生效，安全恢复同一笔审批。

## 本地验收

本轮使用本地 MySQL 8.0.39 和 Activiti 6，验收范围为连续创建的 87 至 115 号模拟申请。29 张申请对应 29 个不同的流程实例，25 张办结、4 张关闭。80 次任务操作均匹配到同一操作号、请求指纹、流程实例和任务 ID 的完成回执，并在引擎历史中找到结束时间。80 个任务 ID 互不重复，其中 4 次操作根据历史回执补写业务结果。审批意见条数不符的申请、未清理的请求快照和活动任务均为 0。

| 场景 | 实测结果 |
| --- | --- |
| 109 号启动与审批分别丢失响应 | 启动超时后找回原实例。审批超时后凭完成回执补写业务结果。两个动作各执行一次 |
| 110、111 号混合批次 | 110 号首次收到 503，返回 PENDING，111 号返回 DONE。确认原任务还在后，110 号第二次尝试成功 |
| 112 号业务库提交失败 | 引擎已转交经理，业务库仍显示主管。第二次尝试查到完成回执，恢复业务单、意见和表单答案，未再次推进任务 |
| 113 号持续收到 503 | 第 4 次失败转入人工队列。普通用户不能重新排队，管理员处理后第 5 次尝试成功 |
| 114 号浏览器回调 | 模拟审批响应丢失，浏览器发出 1 次提交和 2 次状态查询，收到恢复成功回调 |
| 115 号关闭后重启 | 引擎已关闭流程，业务库仍显示驳回。重启应用、工作流服务和数据库后，后台从原回执恢复关闭状态，没有创建新任务 |

7 项审批规则测试和 10 项引擎测试全部通过。回归覆盖转派、批量隔离、退回补充和多级驳回。10 轮双人抢单每轮仅 1 人成功，随后对这 10 张申请各并发提交 4 次，合计只产生 10 条审批意见。

引擎回滚测试曾暴露一个问题。直接使用 JDBC 插入回执后主动抛出异常，任务回滚了，回执却仍然存在。这会让下一次对账误判审批已完成。将插入改为通过 Activiti 当前 MyBatis 会话执行后，同一测试验证任务推进和回执写入均回滚。

[实测记录与跨库核对结果](phase5-verification.txt) · [只读核对脚本](../../local/audit_recovery.py)

## 提交和恢复

1. [业务事务](../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalTransactions.java)核对登录用户、角色、表单、版本和具体任务。先在业务库提交操作号、请求指纹和已校验的请求快照。快照包括表单答案、必要的操作人信息以及附件内容。未处理完成的申请由 blocked_app 唯一键保护，禁止其他写入抢先推进。领取、释放、转派只改变业务归属，保留原单库事务。
2. [恢复队列](../../bocit-bdap/src/main/java/com/bocit/bdap/service/RecoveryStore.java)以条件更新领取任务。正常请求立即发起一次处理。后台每秒扫描到期操作，每轮最多 20 条。处理租期为 75 秒，服务中断后可以接管。每次领取都有递增的尝试编号，过期处理者无法覆盖新结果。
3. [引擎回执](../../boc-core-workflow/src/main/java/local/workflow/WorkflowJournal.java)按请求号和阶段区分 START、COMPLETE。回执插入与引擎变更使用同一 Activiti 命令和 MyBatis 事务。引擎核对申请实例、任务、指纹、操作者、部门、模型和动作。新申请在启动前尚无实例和任务 ID，通过操作号找回它们。
4. [工作流适配](../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalWorkflow.java)每次先向引擎查询回执及历史，再决定执行下表中的哪一步。引擎结果返回后，业务库在同一事务内保存申请、版本、意见、答案、幂等结果，释放写入限制并清除请求快照。
5. 同步等待期间如果结果仍不确定，页面显示正在对账，使用原操作号查询状态，最多轮询 16 次。批量响应增加 items，逐单返回申请号、操作号与结果。DONE 表示成功，PENDING 表示已受理，MANUAL 表示人工核对，REJECTED 表示业务拒绝，UNKNOWN 表示暂时无法确认。保留旧版 data 失败映射。

| 查询结果 | 后续操作 |
| --- | --- |
| NOT_STARTED | 没有启动记录，按原操作号创建流程 |
| STARTED | 实例已启动，继续处理初始申请任务 |
| NOT_APPLIED | 仅当原实例、具体任务、角色和部门一致时，重新提交原动作 |
| APPLIED | 已有匹配的完成回执，且该任务在 Activiti 历史中已结束。仅补写业务结果 |
| 回执不匹配或原任务已变化且无回执 | 停止自动推进，交由管理员核对 |

## 超限与人工处理

瞬时故障首次失败后按 2、4、8 秒延迟重试。连续 4 次失败进入 MANUAL。业务冲突或引擎返回 4xx 时直接进入人工核对。人工重新排队仍使用原操作号，先查回执，不允许指定新任务或改写原意见。

在已登录的本地应用中使用以下接口。前缀为 `/it/bdap/bdapApp/recovery`。状态接口不返回原表单或附件。

| 接口 | 权限与用途 |
| --- | --- |
| GET /{requestId} | 原操作人或管理员查看状态、尝试次数、错误阶段和处理结果 |
| GET /manual | 管理员查看待人工处理项，每次最多 100 条 |
| POST /{requestId}/retry | 管理员核实故障已排除后，将 MANUAL 重新排队。重复操作不会重复创建任务 |

建议先核对 bdap_operation、bdap_recovery、bdap_recovery_event 与引擎库的 wf_operation、ACT_HI_TASKINST，再检查网络、表单或数据库错误。回执和历史不能相互印证时保留人工处理状态，避免直接修改业务版本、删除锁记录或对新节点重新审批。

## 故障注入及复现

使用本机 Windows、MySQL 8.0.39、Activiti 6 和虚构数据。仅在本地演示库执行。故障模式下，业务服务向回环端口 18085 发请求，测试脚本将指定请求转发到 18083，并按操作号模拟 503 或超时。测试期间暂时关闭其他页面的写操作。正常启动时业务服务直接访问 18083，读超时为 15 秒，测试模式为 1.8 秒。

```powershell
mvn.cmd -B -ntp -pl bocit-bdap -am "-Dtest=ApprovalStateTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-DfailIfNoTests=false" test
# 如演示服务正在运行，请先停止
python -X utf8 local/run.py --stop
python -X utf8 local/run.py --build --recovery-test
python -X utf8 local/verify_recovery.py
# 可选，需要 Node.js、Chrome 和 playwright-core
python -X utf8 local/verify_recovery.py --ui
python -X utf8 local/verify_recovery.py --pause
python -X utf8 local/run.py --stop
python -X utf8 local/run.py
# 把 115 换成上方 PAUSE 输出的申请 ID
python -X utf8 local/verify_recovery.py --resume 115
python -X utf8 local/verify_state.py
python -X utf8 local/verify_workflow.py
python -X utf8 local/verify_approval.py
# 替换为本轮模拟申请的首尾 ID，区间内应全部为已结束的测试单
python -X utf8 local/audit_recovery.py 87 115
python -X utf8 local/run.py --stop
```

故障模式下只有测试脚本运行期间才会启动转发服务。日常使用及常规回归请按上面的步骤切回正常模式。浏览器检查需要 Node.js 能找到 playwright-core。

[故障脚本](../../local/verify_recovery.py)仅对本轮新建的虚构申请注入故障。业务落库失败通过随机命名的 MySQL 触发器拒绝指定操作号的提交，并在 finally 中移除该触发器。重启场景把指定操作的到期时间推迟 10 分钟以留出重启窗口，恢复脚本将其设为到期，由后台工作线程执行实际对账。请在窗口内完成重启及恢复。

## 适用范围

当前实现针对本机演示的工作流服务和 MySQL。两个服务各自提交本地事务，故障期间可能短暂显示旧状态。跨库恢复依赖可用的引擎历史与回执。文件系统不参与数据库事务，附件按操作号与字段编号使用固定路径，最终失败时可能需要清理孤立文件。未完成操作的快照保存在演示数据库，完成后清空，操作历史继续保留。对接其他工作流引擎前需实现同等回执契约。没有测量生产恢复时延或吞吐量。
