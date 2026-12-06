# 自然语言总协调实现计划

用户已明确要求继续实现：取消手动订单/场景选择，支持查库存、生产进度、质量分析，保留原业务。当前分支已有大量用户改动，沿用隔离 assistant/v2 目录，不重排业务结构、不提交现有改动。

## 契约

前端提交 `{text,sessionId,requestId,previousRunId?}`。旧 `{orderPk,profile}` 入口保持兼容。新运行由 Java 创建、带登录所有者；Dify 在读取上下文后用规划 LLM 产生严格 JSON，服务端校验后供总协调 Agent 调用原六个业务 Agent。模型不生成 SQL/URL/权限。

计划 JSON：`{action:QUERY|CLARIFY|UNSUPPORTED,intents:[INVENTORY|PRODUCTION|QUALITY|DELIVERY|ORDER|EQUIPMENT|AFTERSALES],orderPk:null|string,orderNo:null|string,keyword:null|string,period:CURRENT|TODAY|LAST_7_DAYS|THIS_MONTH,question:string}`。

日期以 Asia/Shanghai 计算；范围/主键从问题或服务器记录的前次运行确定，不以模型猜测为授权。ADMIN 保持真实登录和实时角色校验；自然语言入口可查所有授权现有订单，不再受维护预览100/101名单限制，原预览接口仍保留名单。不存在/不明确订单返回澄清，不退化全库。

自然语言运行使用现有 `/stage5/runs/{ref}` context/observe/tasks/finalize/cancel 路径；新增 BOOTSTRAP `POST /stage5/natural/runs`，新增 SUP `POST .../plan`。sourceMode仍LOCAL_READONLY_PREVIEW，workflowProfile=AUTO，context.queryMode=NATURAL。新运行用独立处理器，与旧运行互不干扰。

所有专家继续有真实 Dify Agent 节点。Java 固定只读 SELECT/参数过滤/总数与限量明细；精确订单交付复用已有计算、依赖和复核。公开RAG/GraphRAG仍通过知识工具，不能代替实时业务事实。

## 任务与验收

- [x] Java 自然语言运行处理器、概览读接口、SQL口径和测试。订单解析、空结果、过滤、限量与截断、时间、权限、只读事务、复核。
- [x] 前端删除选择框和固定订单校验，传服务器previousRunId进行连续澄清；保留简洁布局、实际Agent事件、引用、取消与恢复。
- [x] 网关兼容自然语言输入/所有者校验，Dify规划节点、严格计划校验、工具上下文和回答生成；现有密钥复用。
- [x] 在独立编译目录运行测试，避免修改8088正在使用的target/classes；仅重启18082/18083独立进程。发布本机Dify更新前备份原DSL/配置，不输出密钥。
- [x] 真实验证查库存、生产概览、质量问题、订单非100/101、缺少订单追问及继续回答、拒绝写操作；回归旧订单流程与业务接口。

## 责任边界

总协调解析/派发；SUPPLY库存采购，PRODUCTION生产工单工序，QUALITY检验缺陷，ORDER订单交付，EQUIPMENT设备，AFTERSALES售后。后端负责鉴权和事实，前端不猜选专家。任务粒度不增加Agent数量。

## 2026-11-09 实施记录

新增 Java `NaturalLanguageRuntime`、`NaturalBusinessReadMapper`、`ReadOnlyNaturalAccess`。网关新增自然输入与前次运行所有者/会话校验；旧显式预览仍保留原白名单。精确交付复用 E0–E4，精确质量/设备/售后复用 Q1/D1/A1，保留候选关系矛盾、缺失证据和复核。仅继承已确认范围；裸数字需前次已完成的订单追问。

Dify SUP发布12节点工作流：输入→上下文读取→规划输入→规划LLM→JSON校验→服务端计划校验→协调上下文→SUP Agent调用六工具→复核→回答→结束。六专家各保留9节点和真实Agent；运行引用由工作流固定绑定，密钥不进入模型。模型只选择查询计划，服务端校验来源并执行固定SELECT。复杂条件无法表达时先澄清。

构建脚本 `Build-AssistantRuntime.ps1` 将输出隔离到 `assistant/rag/data/runtime-build`；两个启动脚本使用该目录。原后端仍可按原方式 `mvn spring-boot:run` 启动，前端仍为 `npm run dev`。本次仅重启两个独立助手进程；用户自行重启了原MES以恢复登录响应。

### 已执行验证

- Java助手测试179项：174通过、5项需要外部配置的集成测试跳过；Dify节点/DSL测试16通过；前端36项通过，最终Vite构建成功。
- 已发布七应用，配置沿用本机密钥；原DSL备份在忽略目录 `rag/data/natural-before-20261109`。
- 真实Dify+数据库：查库存→SUPPLY（20条）；生产概览→PRODUCTION（4工单）；质量概览→QUALITY（11检验记录）；订单列表→ORDER（7订单）；设备与售后→EQUIPMENT+AFTERSALES（26设备、0售后案件）。数量为测试时数据库记录，不能用作后续实时数值。
- 订单ID 1（非100/101）交付查询成功，派发ORDER→SUPPLY→PRODUCTION；证据不足时不作确定交期承诺。
- 缺订单先CLARIFY；维护API连续回复100后正常调用交付三专家。删除请求UNSUPPORTED且未启动业务专家。
- 精确订单100质量查询读取1检验单、165检验项、1不合格记录；原显式DELIVERY预览兼容测试成功。
- 浏览器真实管理员登录、自然查库存成功，显示总协调及供应库存两个真实Agent；同会话再问“这张订单能交付吗”→追问→回复“1”，显示总协调及三个交付专家，5组业务查询证据。原 `/mes/snapshot` 返回HTTP200、业务code200。
- 概览展示全部已取回明细；精确质量、设备、售后新增11类默认折叠明细，显示关系状态、关联订单、追溯链、警告与截断范围。真实质量记录165条检验项的显示已纳入组件测试。

详细运行结果、截图与日志保存在已忽略的 `backend/assistant/rag/data` / `logs`，不包含需要用户重新填写的配置。

### 当前范围

自然入口沿用ADMIN权限，不授予其它角色额外查询范围。全局查询是有限量的当前业务记录概览；精确订单使用现有详细证据。日期支持今天、最近7天、本月和当前记录，不代表历史库存快照；复杂仓库/状态/客户条件尚需专门接口，当前先澄清。多轮上下文有效期10分钟，重启独立服务后失效。没有新增写业务工具、训练模型、部署RAGFlow或修改业务表。
