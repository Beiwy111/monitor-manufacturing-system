# 第五阶段七Agent订单交付 Implementation Plan

**Goal:** 在独立Dify应用部署1总协调+6业务专家，接入当前公开RAG/GraphRAG，先验证订单交付的ORDER→SUPPLY→PRODUCTION及证据复核，不切原MES入口。
**Spec:** 08-seven-agent-dify-orchestration.md、13-backend-assistant-v2-design.md；实际E0–E5接口以backend/assistant/contracts/stage3-delivery.md为准。用户已批准第五阶段执行。
**Architecture:** 七个Workflow应用各含真实Agent节点；子Workflow发布为工具，SUP只调用六专家。共享知识Workflow工具不算额外业务Agent。独立Java只读runtime复用既有Mapper/计算；只执行业务查询、任务范围/依赖/结果登记及确定性复核，不推理/选择专家。

## 约束与裁定

- Ruling: 在当前codex/assistant-v2-foundation原位新增，保留未提交的前四阶段依赖，不创建缺少这些依赖的空worktree，不提交/推送。663个既有源文件hash已记录。
- Ruling: 不打开assistant.v2.enabled、不重启MES。Java新runtime使用独立入口/端口18082且不扫描原应用组件、调度器和写服务；固定SELECT在只读事务执行。
- Ruling: 当前只做可信本机维护预览，不冒充MES终端用户权限。仅私有启动凭据可创建明确白名单订单的短期run；Dify专家各独立凭据，不能传角色/SQL/任意订单扩大范围。将来接MES登录需要另行绑定真实用户权限，不重用管理员身份。
- Ruling: 用户选定七角色不变；首版订单交付核心三专家有真实E1–E4，QUALITY/EQUIPMENT/AFTERSALES有独立Agent与公开知识工具，但未实现Q/D/A业务读接口时明确UNSUPPORTED，不编造业务事实。
- Ruling: 当前E接口均PARTIAL；最终交付判断默认INSUFFICIENT_EVIDENCE，不能承诺可发货/准时到货。事实变化返回DATA_CHANGED；缺必需专家返回INCOMPLETE。不存在的库存分配与质检入库证据不能用论文补齐。
- Ruling: Dify Agent策略、Workflow-as-tool、静态run参数与secret环境变量以本机1.19实测为准；旧三个Dify应用保持不变。安装必要官方Agent策略已包含在本次部署授权。
- Ruling: Java独立模块按dispatching-parallel-agents技能委派，主任务实现Dify/部署/知识工具；最后一次整体审阅。阶段记录保留而非提交后删除。

## 任务与接口

### T1 Java只读运行服务
- [x] 新增assistant/v2/runtime（无Spring自动扫描注解），复用AiDeliveryQueryService及DeliveryEvidenceRegistry；JDK HTTP独立入口。
- [x] 私有env配置启动key、SUP及六角色key、订单白名单和数据库连接；/stage5/runs创建绑定scope与runRef。最多64运行、10分钟到期。
- [x] SUP读取context；六角色begin/complete仅自身路径；ORDER获取E1/E4，SUPPLY依赖ORDER结果获取E2，PRODUCTION依赖SUPPLY获取E3。结果引用由服务生成，客户端不能提交数字事实。
- [x] finalize固定调用E5复核，只输出可信事实/缺口/实际调用清单；不采信模型的交付判定。取消/重复/过期/并发/越权/变化场景测试先失败再实现。

### T2 Dify七角色与共享知识工具
- [x] 新增prompts/stage5、workflows/stage5与生成/校验脚本；7角色真正Agent节点，SUP六Workflow工具，专家仅知识工具。
- [x] 专家固定HTTP取任务包→Agent解释/按需知识检索→固定HTTP登记结果；runRef由工具静态变量绑定，角色密钥不进入模型上下文。
- [x] SUP固定context→Agent动态调用专家→固定finalize→确定性展示；缺失、失败、未授权不得显示成功或凭模型补数字。
- [x] 先测Code节点非法返回、角色/范围混用、未知数字保持null、业务与公开证据分离；再生成DSL/本机部署。

### T3 联调与交付
- [x] 单独启动只读Java服务，验证数据库只读与精确订单白名单，不启动MES；真实Dify订单调用链及公开GraphRAG路径。
- [x] 复核超范围、依赖乱序、重复/失效run、必需专家缺失、工具失败和知识服务降级行为（在线9项边界检查；超时、到期和失败降级由隔离测试覆盖，未中断正在使用的知识服务）。
- [x] 后端quality、Python及编排测试、原前端回归；一次独立审阅，修复后验证。
- [x] 实际部署映射catalog/bindings、私有配置模板、启动/测试脚本、第五阶段修改与边界记录；不把七应用部署等同六领域全部业务上线。

## Pre-flight

T1→T2：模型只传taskGoal，不传业务事实/角色授权；固定HTTP节点带runRef和该应用secret，后端映射角色并验证依赖。
T2→T3：不需要新的DeepSeek key；本机生成运行角色凭据并私有保存/绑定。若工具参数无法固定，使用包装Workflow固定绑定而不暴露模型可写身份。
T1→T3：只读预览身份与真实MES用户授权明确分开；只同步当前记录，不写图业务数据或业务数据库。

## Review focus

跨角色凭据/跨订单run重放；依赖被自然语言替代；部分失败仍输出肯定交付；失效/变化证据继续使用；真实Agent工具绑定与本地DSL/secret一致性。

## 本轮执行记录

T1：独立Java runtime完成，16项新增测试通过，完整quality共186项通过。显式空数据库密码允许绑定但本机MySQL拒绝当前空密码，已向用户请求只在私有文件填写有效密码。未启动MES或独立runtime，未选取/读取真实订单。

T2：7个Agent应用+1共享知识工具已发布；每角色真实FunctionCalling节点，角色密钥分别加密绑定。共享知识真实运行返回graph_assisted、3条图关系；QUALITY单节点真实调用知识工具一次成功，明确无业务数据。该验证不等于订单链通过。

T3：Python/RAG/编排共50项通过，原前端5项通过；独立审阅两项P2均测试先失败后修复（补充说明丢失、端口不一致）。当前固定18082，不支持自定义端口。638个已有前后端源码hash保持不变，既有RAG实现未改。完整订单E0→三专家→E5实际联调仍待密码，其他3角色真实业务数据源仍未实现。没有提交或推送，保留全部阶段记录。

Ruling: 本机Dify浏览器自动化部分操作超时，改用已安装Dify的管理服务完成仅第五阶段应用的配置和发布；不生成或替换登录凭据，不修改账户或其他应用。角色密钥通过stdin，源码DSL为空值。

## 2026-11-09 续验收

用户补齐密码并授权自选订单后，连接成功、事务只读标志为true。选单辅助脚本修正通用id为项目真实主键列，选择订单101并加入白名单；独立18082服务启动，Dify容器可达，原MES未重启。

真实三专家链31.04秒完成，六专家扩展链62.81秒完成；各工作流节点和工具调用均成功，分别收到3与6份完成回执。QUALITY实际调用共享知识工具返回graph_assisted/MATCHES。E5结果均为INSUFFICIENT_EVIDENCE：剩余交付记录口径200台，可发货量/精确缺口未知。公开文献没有升级为该订单事实。在线9项边界检查通过，详细记录见verification/stage5-summary.md。

第五阶段独立只读预览验收完成，后续仍需补齐业务证据和真实用户权限后才能接正式MES入口。此前“待密码”的执行记录保留为历史，不代表当前状态。
