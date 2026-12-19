# 中行审批流转平台

## 本次更新 · 本地运行与 Activiti 审批流程

本分支新增独立的 Activiti 6 工作流服务，在本机运行普通审批、运维审批和多级运维审批。服务直接加载仓库中的三份 BPMN 模型，不依赖原有远程工作流服务。

- **审批流转**。主管驳回后由申请人修改，经理驳回后由主管复审。运维执行人退回补充材料后，重提回到执行节点。
- **进度与历史**。进度图高亮当前任务，关闭申请时清除处理人和任务归属。可按申请 ID 对照业务操作与引擎任务历史。
- **本地验证**。新增引擎测试、四角色集成验证脚本和停止后续办的复现步骤。详见[工作流服务说明](boc-core-workflow/README.md)。

### Windows 快速启动

1. 准备 JDK 8、Maven 3.9、Python 3.12、MySQL 8.0。确保 `java`、`mvn`、`python`、`mysql`、`mysqld` 可从命令行运行。
2. 在本分支双击 `start-local.cmd`，首次启动会构建应用并初始化独立数据库。打开[本地登录页](http://127.0.0.1:8082/it/login)，按[演示步骤](boc-core-workflow/README.md#三分钟演示)切换账号。
3. 用完双击 `stop-local.cmd`。修改 Java 或流程模型后，先停止服务，再执行 `.\start-local.cmd --build`。

本地应用、工作流和数据库分别使用回环端口 8082、18083、13306。仅用于本机虚构数据演示，请勿接入真实环境或公开端口。运行数据与随机密钥保存在 `.local`，不随代码提交。

## 原项目说明

以下为原有部署记录，本地演示请使用上方的脚本和账号说明。

1. pull代码到本地，并将branch switch到development
2. Import代码到IDE，import成功后会有9个modules，可以选择用package视图查看项目
3. 选择boit-admin项目，右键选择src/main/java/下的com.bocit.BocITApplication,选择Run As SpringBoot Application
4. 运行成功后，在浏览器输入 http://localhost:8082/it/，显示登录页面。
5. 用户名：admin，密码：password
6. 左侧菜单栏里的Server Room Access模块是机房管理系统，其它新模块的创建可以参考该模块的页面设计。
7. 系统管理：主要是系统用户、角色和参数设置等管理。
8. 系统监控：主要是对在线用户和日志的监控查看。 9 系统工具：负责代码生成、表单构建和接口文档。
9. 业务申请：IT部门业务申请电子化流程
10. 业务流程管理：流程部署和业务管理
