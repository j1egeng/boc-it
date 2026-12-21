# 第六阶段 · 审批通知与超时催办

登录本地应用后，点击右上角「审批通知」查看未读数、申请编号和办理期限。点击一条通知将其标为已读并打开申请详情。查看详情不自动领取。未领取时仍从「待办审批」领取，已领取人可以在详情办理。页面打开时、展开列表时和页面可见且列表收起时每分钟刷新，按未读优先排序，每页 10 条。

## 接收人和时限

| 业务变化 | 通知处理 |
| --- | --- |
| 审批、执行节点到达 | 按当前部门和角色通知有效候选人，排除申请人 |
| 领取、释放、转派 | 领取后只保留领取人的通知，释放后恢复候选人通知，转派后只保留接收人通知。同一任务沿用原期限 |
| 驳回、退回补充 | 流程回到申请人时通知申请人，回到上级或下级复审时通知实际下一节点的候选人 |
| 重提或重复经过同一节点 | 根据 Activiti 具体任务 ID 创建新通知，停止旧任务催办 |
| 办结、关闭 | 办结只给申请人保留一条结果通知，无办理期限。申请人主动关闭则撤销待办 |
| 结果待对账 | 暂时隐藏该单通知并暂停催办。业务恢复提交后按最新任务刷新 |

默认办理时限为 1,440 分钟，使用数据库自然时间，从首次生成任务通知开始计算。可通过 [application-local.yml](../../bocit-admin/src/main/resources/application-local.yml) 的 `bocit.approval.reminder-minutes` 修改，重启后对新任务生效。没有配置节假日或工作日历。

## 去重与一致性

[审批事务](../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalTransactions.java)在保存业务结果时同步刷新[站内通知](../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalInbox.java)。通知写入失败会回滚本次业务事务。若 Activiti 已处理，沿用[第五阶段](phase5.md)的回执补偿。提醒扫描不调用引擎，不改变任务、办理人或审批意见。

[收件表](../../local/notifications.sql)用申请 ID、具体任务 ID、接收人构成唯一键。领取和转派更新同一任务的通知，不重置原有催办时间戳。办结通知使用独立的 END 标记。查询列表、标为已读和催办都重新核对任务、业务版本、归属、账号状态、部门及权限。

[Quartz 催办](../../bocit-bdap/src/main/java/com/bocit/bdap/service/ApprovalReminder.java)复用系统现有调度器。启动脚本幂等注册 `approvalReminder.scan`，每分钟整分扫描，禁止同一作业并行执行。每轮按到期时间选取最多 100 条符合条件的通知。写入时再检查任务状态、是否正在对账以及是否已经催办。首次命中时原通知显示「超时催办」并恢复未读，同一任务的同一接收人最多触发一次。超时只提醒，不代替用户审批。

单条写入失败后记录异常类型与失败次数，依次延后 1、2、4 分钟再试，第 4 次失败停止自动重试，进入管理员待处理列表。排除故障后管理员可重新排队。调度日志记录的是整轮扫描结果，单条异常另查收件表。当前单一站内渠道无需维护额外的消息队列。尚未验证大规模积压或多实例部署。

## 接口

本地登录后使用以下路径，前缀为 `/it/bdap/bdapApp/inbox`。管理员的异常处理功能通过接口提供。

| 方法和路径 | 用途 |
| --- | --- |
| GET ?page=1 | 当前用户的通知、未读数与是否有下一页 |
| POST /{id}/read | 只允许本人标记仍有效的通知 |
| GET /failed | 管理员查询仍有效的失败通知，最多 100 条 |
| POST /{id}/retry | 管理员重新排队一条仍有效且已达失败上限的催办 |

## 本地验证

本轮在本机 Windows、MySQL 8.0.39、Activiti 6、Quartz 2.3.0 与 Chrome 上使用虚构数据。仅统计 126 至 154 号申请。测试脚本将指定通知的时间调到已过期，重试测试检查数据库中的下一次计划时间并提前触发。未等待真实的 24 小时，也未测量生产时延。

| 验收场景 | 实测结果 |
| --- | --- |
| 126 号重启续办 | 重启后保留已读状态，Quartz 只注册一次。将期限改到 22:22:15.640，未手动触发作业，22:23:00.028 收到催办 |
| 127 至 148 号回归 | 转派、混合批量、权限、三套流程通过。10 轮双人领取各 1 人成功，40 次同号并发请求仅产生 10 条审批意见 |
| 149 号通知归属与浏览器验收 | 3 名候选人各获 1 条，禁止越权标读。领取、释放、转派不改期限，重复扫描仅催办当前接收人一次。浏览器点击超时通知打开正确申请，未读数减 1 |
| 150 至 152 号生命周期 | 申请人没有收到自审待办。办结、关闭后各 0 次催办。执行人退回补充后只有重新提交产生的新任务被催办 |
| 153 号催办写入失败 | 注入 4 次失败，前 3 次分别安排 1、2、4 分钟后重试，第 4 次进入人工处理。普通用户重试被拒，管理员重新排队后成功 |
| 154 号跨服务补偿 | 让通知失效操作写入失败，业务事务回滚。待对账时 0 次错误催办，恢复后只生成 1 条办结通知 |

7 项审批规则和 10 项引擎测试全部通过。29 张模拟申请中 25 张办结、4 张关闭，81 次任务操作均匹配引擎回执和历史任务。139 条通知对应 139 个不同的申请、任务和接收人组合，含 25 条办结通知。4 次催办均发生在到期后且通知仍有效时。未残留可办理通知、失败待处理项或活动任务。

[本轮记录](phase6-verification.txt) · [通知测试](../../local/verify_notifications.py) · [浏览器测试](../../local/verify_notifications_ui.js) · [跨库及通知核对](../../local/audit_notifications.py)

## 复现

请只使用本地演示库，保持 Python 断言开启。先停止已运行的本地服务。浏览器步骤需安装 Chrome、Node.js 且 Node.js 能加载 playwright-core。省略 `--ui` 时由脚本调用标读接口。运行期间避免其他写操作，保持模拟申请编号连续。

```powershell
mvn.cmd -B -ntp -pl bocit-bdap -am "-Dtest=ApprovalStateTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-DfailIfNoTests=false" test
python -X utf8 local/run.py --build
python -X utf8 local/verify_notifications.py --pause
python -X utf8 local/run.py --stop
python -X utf8 local/run.py
# 用刚才 PAUSE 的申请编号替换 126。此步骤将提前该申请的期限并在催办后审批通过
python -X utf8 local/verify_notifications.py --resume 126
python -X utf8 local/verify_state.py
python -X utf8 local/verify_approval.py
python -X utf8 local/verify_workflow.py
python -X utf8 local/verify_notifications.py --ui
# 用本轮连续模拟申请的首尾编号替换两个数字
python -X utf8 local/audit_notifications.py 126 154
python -X utf8 local/run.py --stop
```

测试使用按通知 ID 限定的临时 MySQL 触发器模拟写入异常，结束时移除。除重启用例外，脚本通过现有调度管理接口触发真实 Quartz 作业，会扫描整个本地演示库的到期通知。通知适用于升级后新建或发生流转的申请，未批量补发旧单。调整权限后不符合条件的通知立即从查询中排除，新增候选人会在下一次归属变更或任务流转时接收通知。当前仅支持本地 MySQL 演示环境。
