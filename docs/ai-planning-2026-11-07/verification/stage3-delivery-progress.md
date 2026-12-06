# 第三阶段 Java 交付只读进展

2026-11-08。本次增加独立默认关闭的 E0–E5 只读切片，保留用户既有 dirty 文件，无提交/推送、无 MES/数据库启动和业务写入。实际接口与未覆盖能力见 `backend/assistant/contracts/stage3-delivery.md`；不宣称规划07的完整质量/库存分配链已经完成。

新增 Java：

- `assistant/v2/api/AiDeliveryToolController.java`
- `assistant/v2/config/DeliveryToolConfiguration.java`
- `assistant/v2/security/DeliveryToolAccess.java`
- `assistant/v2/mapper/delivery/AiDeliveryReadMapper.java`
- `assistant/v2/tools/delivery/{AiDeliveryQueryService,DeliveryQuantityCalculator,MaterialReadinessCalculator,DeliveryProductionCalculator,DeliveryEvidenceRegistry}.java`

认证只接受现有 MES 会话，当前数据库状态有效的 ADMIN；没有冒充 Dify scopeRef 跨服务授权。两个开关共同约束 Controller/Service/Mapper 注册。Mapper 只允许固定带订单条件的 SELECT，未调用旧 workflow、snapshot、sync 或重算 service。

TDD 记录：先新增数量/证据/授权/服务/Controller/开关及生产/BOM测试，分别观察实现类缺失的编译红灯，再实现；首轮12项、补生产能力后15项全部通过。随后增加 Mapper解析和双开关开启的扫描隔离验证，最终结果以最新定向Maven日志/下方结果为准。缺类编译红灯与业务断言失败不同，此处如实记录，不宣称每项都曾有独立断言红灯。

验证范围：履约状态过滤、delivery_id去重、取消行歧义、超发/缺失覆盖、物料未知、库存ledger不重复分配、整工单目标/未知退料、scope跨用户/订单/工具拒绝、集合指纹插入/变更、服务引用失效409、HTTP401且不读取事实、模型角色字段400、用户停用/角色变更、默认/部分开关关闭、双开关开启时仅专用Mapper、固定SQL解析、唯一当前BOM/重叠版本、工序瓶颈/多派工未知。

执行命令：`mvn.cmd -o -f backend/pom.xml '-Dtest=Delivery*Test,AiDelivery*Test' test`。无数据库或MES连接；Mapper测试仅在内存解析SQL，开启扫描测试使用不连接的mock DataSource。整个quality套件由主代理在定向测试结束后串行运行，避免共享target并发。

最终定向结果（2026-11-08 11:57:46 +08:00）：**17 tests，0 failures，0 errors，0 skipped，BUILD SUCCESS**。包含单位投影和发货主链plan_id一致性小修。Surefire报告位于 `backend/target/surefire-reports`，8个测试类；该组单测没有真实SQL执行。编译输出有仓库既有deprecated/unchecked提示和Mockito JVM共享提示，没有测试失败。

后续真实数据库只读核验：在主代理明确确认第三阶段包含只读核验授权后，使用现成 PyMySQL，从本地application配置在进程内读取连接信息，连接已运行的MySQL；执行 SET SESSION TRANSACTION READ ONLY、START TRANSACTION READ ONLY，在一个已有订单范围执行14条Mapper投影SQL，全部成功，最后rollback并关闭连接。无DDL/DML、未启动MES/数据库、不输出凭据/业务记录。输出仅方法、成功状态、行数/列数；详见 `stage3-delivery-readonly-db.json`。resolve验证的是主键分支，动态语句解析另有MyBatis单测。

该真实检查证明当前运行库投影字段和基本关联SQL可执行，不证明全业务数据语义。Java只读事务代理、真实权限/Redis会话、实际多级BOM和质量/入库关系、执行计划/性能及Dify调用链尚未验证。E2/3已提供明确的可计算子场景；无法证明的完整数量保持UNKNOWN，所有成功envelope保留PARTIAL。E5只对所读来源判定变化，未变化不代表全业务证据齐备。
