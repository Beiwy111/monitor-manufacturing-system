# 独立查询服务

业务主程序仍负责生产计划、派工、报工、质检和入库的最终确认。独立服务只提供库存参考和工单追溯，数据库账号只有查询权限。

库存使用 Java RMI：`InventoryQueryRemote.query(InventoryQueryRequest)`。工单追溯使用 SOAP 1.1：`GetWorkOrderTrace`，WSDL 位于服务的 `/soap?wsdl`。两者共用 `backend/services/integration-contracts`，身份由 MES 的有效登录会话生成，并用服务密钥签名，绑定查询类型、参数、时间和请求编号。不能通过前端传角色来扩大权限。

计划向导展示库存参考；工单详情在启用 `VITE_TRAINING_INTEGRATION=true` 的实训页面提供追溯按钮。操作员只能追溯已分配给自己的工单。库存参考仅向管理员、计划员、主管、仓储开放。

RMI 连接上限 1 秒，读取上限 1.5 秒；SOAP 连接上限 1 秒、整体请求 1.8 秒。服务中断返回可重试的不可用提示。计划向导保留本地主库核验，最终确认始终重新检查主库。

目前实测地址：MES `28088`，独立 SOAP `28095`，RMI 注册/业务端口 `2199/2200`。全部使用独立实训库 `mes_training`，原开发库及原助手服务不切换。后续容器部署通过内部服务名连接。

可复核脚本：`tools/training/integration-query-audit.py` 和 `integration-outage-audit.py`。证据保存在外部实训目录 `checks/task5-*`，不包含登录令牌和服务密钥。
