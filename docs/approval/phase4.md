# 第四阶段 · 审批动作与状态校验

## 七类业务动作

沿用 AppActionType 的历史编码。状态和当前任务共同决定允许的动作，身份、部门、申请人、领取人、任务 ID 和版本仍由服务端校验。

| 编码 | 动作 | 合法前置条件 | 行为 |
| --- | --- | --- | --- |
| 0 | 提交 | 新申请，申请人属于本地流程的 ITD 部门 | 校验申请表，启动实例并提交首个任务 |
| 1 | 驳回 | 审批中 p，当前为审批节点，本人已领取 | 必填意见，后续任务由 BPMN 决定 |
| 2 | 通过 | 审批中 p，当前为审批节点，本人已领取 | 单笔与批量均校验当前审批表，必填项缺失时拒绝 |
| 3 | 重提 | 驳回 r 或退回 rt，申请人节点，原申请人同部门 | r 走普通重提，rt 走补充重提，历史均记 3 |
| 4 | 转派 | 审批中 p，当前为审批或执行节点，领取人有原转派权限 | 校验目标部门和角色，保留当前任务，更新领取人和版本 |
| 5 | 完成 | 审批中 p，当前为执行节点，本人已领取 | 向引擎提交完成信号，历史记 5 |
| 6 | 退回补充 | 审批中 p，当前为执行节点，本人已领取 | 必填原因，申请人补充后可重提 |

领取、释放和关闭单独记在操作表，不新增意见编码。领取要求待处理且无人领取，释放要求本人持有。关闭只允许原申请人在 r 或 rt 的申请人节点执行。已完成 c、已关闭 x、无法识别或不匹配的状态与节点组合均不接受新动作。已成功的同号重试仍返回原结果。

## 业务与引擎的分工

- [ApprovalState](../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalState.java) 将业务状态与任务节点归为新建、审批、执行、驳回待重提、退回待补充、完成、关闭、无效八类。审批节点是 usertask2 和 usertask3，执行节点是 opwttask，申请人节点是 usertask1。新模型添加节点时需明确它支持的动作。
- [ApprovalService](../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalService.java) 负责单张申请的事务、权限、幂等、版本和记录保存。[ApprovalForms](../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalForms.java) 同时为表单渲染和提交提供可访问区段。批量通过不接受补录内容，遇到必填项时应进入单笔详情办理。
- [ApprovalBatchService](../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalBatchService.java) 先拒绝批内重复的申请或操作号，再通过 Spring 代理逐笔调用同一事务方法。单项业务校验失败时记录申请 ID，其他合法项可继续提交。未捕获的基础设施异常仍会中断批次。
- [ApprovalWorkflow](../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalWorkflow.java) 只负责向引擎传递动作信号、核对任务、按引擎结果更新业务展示状态。普通重提的引擎参数是 2，补充重提是 3。完成的引擎参数是 2，关闭是 1。业务侧保留七类原始意见编码。
- 页面根据服务端返回的可操作性显示按钮。执行任务不能勾选批量通过。即使绕开页面，服务端仍会拒绝不合法动作。

### 为什么两次驳回的结果不同

65 号多级运维申请中，主管驳回后引擎返回申请人任务，业务状态为 r。经理驳回后引擎返回主管任务，业务状态仍为 p。两次意见编码均为 1。流程去向由原 BPMN 的网关决定，代码没有另写一份按角色跳转的流程图。

## 本地验收

[测试输出、两张申请的任务历史和数据库核对结果](phase4-verification.txt)来自本地 MySQL 8.0.39、Activiti 6 和模拟用户。本次 58 至 80 号共 23 张模拟申请，20 张完成、3 张关闭。所有申请均有结束时间，未残留活动任务或领取人。编号因机器而异。

| 检查 | 实测结果 |
| --- | --- |
| 规则单测 | 7 项通过，其中 1 项逐一核对 7 个动作与 8 类状态的 56 个组合。另用模拟必填审批字段验证单笔和批量均不能跳过校验 |
| 引擎回归 | 6 项通过，覆盖主管复审、重提和旧任务重放等情形 |
| 转派 | 58 号从 dispatcher 转给 reviewer。任务 ID 15014 保持不变，转派后版本从 2 变为 3。相同请求发送两次，意见仅有提交、转派、通过各一次 |
| 混合批次 | 59、60 号属于不同领取人。合法项成功，无权项保持原状。整批重试未重复通过，另一领取人单独办理后两单记录一致 |
| 执行退回 | 61 号拒绝直接通过、批量通过和空白退回原因。填写原因后可退回，申请人可关闭 |
| 既有并发与幂等 | 10 轮双人竞争每轮只有 1 人领取，40 次同号审批请求只新增 10 条审批意见 |
| 浏览器 | Chrome 中核对审批及执行页的按钮、空白原因禁用和批量勾选限制。创建、领取、提交通过接口执行 |

## 复测

在项目根目录执行。旧分支服务如仍在运行，先执行 `python -X utf8 local/run.py --stop`。本地启动脚本将创建专用演示账号 dispatcher，具有 checker 与 developer 角色，密码沿用本地演示配置。已有演示账号权限不变。

```powershell
mvn.cmd -B -ntp -pl bocit-bdap -am "-Dtest=ApprovalStateTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-DfailIfNoTests=false" test
python -X utf8 local/run.py --build
python -X utf8 local/verify_state.py
python -X utf8 local/verify_workflow.py
python -X utf8 local/verify_approval.py
# 可选，需要 Node.js、Chrome 和可加载的 playwright-core，本次使用 1.51.1
node local/verify_state_ui.js
python -X utf8 local/run.py --stop
```

三套 HTTP 测试分别创建 4、4、14 张模拟申请，浏览器检查另创建 1 张。脚本保留测试记录，运行时不要关闭 Python 断言。本阶段未改变原 BPMN，未测量吞吐量。引擎成功但本地事务未提交时的处理见[第五阶段跨服务对账与恢复](phase5.md)。
