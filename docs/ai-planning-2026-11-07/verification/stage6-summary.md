# 七Agent真实业务补齐验收

2026-11-09（Asia/Shanghai）。本次范围为现有订单下的完整只读分析链，保留原助手和MES业务流程。

**验收完成：八种场景均在真实Dify运行成功。** 七份发布图与本地DSL一致；最终综合运行ID为`1fe2c0f2-28b6-4a26-9a7b-c816dab67325`，六专家均返回真实业务证据与登记回执。

## 实现内容

1. 新增14条固定、按订单范围隔离的业务SELECT，质量Q1、设备D1、售后A1均有真实查询，不再以“数据源未接入”代替实现。
2. 质量返回检验、检验项、不合格记录和逐次样本率；设备返回真实台账、派工/报工关联、报警、维修；售后返回案件/任务/处置，并在没有案件时仍展示可核验的生产追溯路径。关系均带来源记录和确认/候选/冲突标记。
3. 交付计算增加严格校验批次、全量库存键流水、质检与入库后的候选库存分配；材料按开放工单逐个计算当前BOM需求、领料和公共库存情景。同一库存不能重复分给多行，工单超领不能抵另一个工单需求。
4. 同一总协调支持八场景：DELIVERY、ORDER、SUPPLY、PRODUCTION、QUALITY、EQUIPMENT、AFTERSALES、FULL_ASSESSMENT。独立领域无需强制跑交付三专家，综合场景调用六专家。
5. 所有领域来源纳入服务端指纹和最终复核；模型解释与事实分离，数据变化时两种解释输出字段均清空。现有公开RAG/GraphRAG仍由专家按需调用。

## 验证

- 后端完整quality：220项通过，0失败/错误；[日志](stage6-quality.log)。两个无外部依赖的领域指纹/权限测试已按质量测试命名规则纳入默认回归，避免被IntegrationTest排除规则跳过。
- Python/RAG/编排：53项通过，2项既有依赖警告；[日志](stage6-python.log)。
- 原助手前端流式回归：5项通过。
- 新增14条SQL在8个范围逐条只读运行并回滚；[记录](stage6-domain-sql.json)。
- 独立审阅4项重要问题全部有失败复现测试并修复：跨开放工单抵扣、经检验单关联的不合格品、范围外物料错误库存键流水、DATA_CHANGED兼容字段旧解释。无未处理审阅意见。
- 检查579个阶段开始时的旧后端Java/前端源文件，内容未变；私有配置被Git忽略，运行角色密钥未出现在可见交付文件。[保护检查](stage6-preservation.json)。
- 八场景的最终Dify逐项结果见[真实运行清单](stage6-live-profiles.json)。所有运行使用已有订单，不插入演示订单、检验或售后数据。
- 最终综合运行的8个总工作流节点和6个专家工具成功；QUALITY实际调用public_display_knowledge，工具输出含graph_assisted与MATCHES，见[脱敏调用轨迹](stage6-live-dify-trace.json)。

最终综合联调返回订单100的1条质检记录、8台关联设备、0条售后案件和17条实际追溯路径，耗时73.73秒。质量、设备、售后独立场景分别只调用对应专家，均为EVIDENCE_READY；交付/综合场景为INSUFFICIENT_EVIDENCE，未承诺交期。无案件是数据结果，不是接口未实现。另已实际查询订单101的质量源并得到EMPTY_RECORDED、记录数0，见[空记录检查](stage6-empty-source.json)。

## 用户使用

原有数据库、DeepSeek和知识服务配置均继续复用，目前无新增API需要填写。独立Java服务监听本机18082；只重启此服务，未重启MES。当前白名单包含已核对的订单100/101。

在项目根目录运行：

```powershell
& .\backend\assistant\deploy\New-AgentPreviewRun.ps1 -OrderPk 100 -Profile FULL_ASSESSMENT
```

把新生成的十分钟run_ref填入[总协调Dify工作流](http://127.0.0.1:18080/app/82cda4ca-f087-48c6-9f1b-f8004e55fd4d/workflow)，query填写需要分析的问题。也可将Profile改成QUALITY、EQUIPMENT、AFTERSALES等。已用于验收的旧run_ref会过期，不应重复当作实时查询。

## 数据边界和仍然保留的未知

完整查询实现不等于数据库拥有所有生产证据。当前库没有订单预留明细、冻结工单BOM/明确退料语义、可关联质检单的历史YOLO原始结果，不能用公开论文补齐这些字段。候选可用量和材料情景缺口已经计算，但不冒充已确认可发货量或精确采购缺口。未执行采购、放行、库存预留或发货。

售后业务路径来自实时SQL外键核验；公开研究关系来自Neo4j GraphRAG，来源分开。未将业务数据灌入公开论文知识库。MES正式前端/真实登录用户入口仍保留原状，本次不把本机维护凭据用于普通用户授权。

完整字段与计算公式见[业务证据契约](../../../backend/assistant/contracts/stage6-business-evidence.md)，文件落点与审阅修复见[执行计划](../planning/19-business-agent-completion.md)。
