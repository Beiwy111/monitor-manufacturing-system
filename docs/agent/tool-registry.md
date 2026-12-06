# 工具登记

实现：backend/src/main/java/com/upc/computer/assistant/v2/runtime/BusinessToolRegistry.java。

|工具|执行器|权限|读写|超时|参数|结果|
|---|---|---|---|---|---|---|
|mes.inventory.query|NaturalBusinessReadMapper|ADMIN|READ|SQL 15秒|domain/orderId/keyword/startInclusive/endExclusive|total+全部rows|
|mes.order.query|同上|ADMIN|READ|15秒|同上|同上|
|mes.production.query|同上|ADMIN|READ|15秒|同上|同上|
|mes.quality.query|同上|ADMIN|READ|15秒|同上|同上|
|mes.equipment.query|同上|ADMIN|READ|15秒|同上|同上|
|mes.aftersales.query|同上|ADMIN|READ|15秒|同上|同上|

|mes.maintenance.query|NaturalBusinessReadMapper→equipment_maintenance_record|ADMIN|READ|15秒|同上，但orderId必须null|维修、停机时长原始记录|
|mes.alarms.query|NaturalBusinessReadMapper→andon_alarm|ADMIN|READ|15秒|同上，但orderId必须null|报警原始记录|
|mes.stock_movement.query|NaturalBusinessReadMapper→inventory_transaction|ADMIN|READ|15秒|同上，但orderId必须null|库存变动流水，不等于当前库存|

catalog包含描述、JSON参数schema、requiredPermissions、readOrWrite、timeoutSeconds、executionHandler、resultSchema。execute执行真实固定Mapper，拒绝未知域及非法范围。身份检查由其外层ReadOnlyNaturalAccess每次执行，不接受LLM传入权限声明。参数名称不是SQL标识符。

现有E0-E5/Q1/D1/A1订单证据工具仍通过AiDeliveryQueryService，不重复开发计算逻辑；尚未全部搬入此登记。订单写入仍在原OrderDraftService/OrderBusinessWriter事务、版本及幂等流程；本轮未增删任何写权限。公共知识检索走KnowledgeEvidenceClient固定本地URL，密钥仅在服务端。
