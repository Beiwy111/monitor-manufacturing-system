# 第一阶段：基础结构与配置交付

实施时间：2026-11-07 至 2026-11-08。分支：codex/assistant-v2-foundation。未提交、未推送。

## 每一步的改动

1. 记录原 708 个跟踪条目校验值，原助手 8 项针对性测试通过。
2. 新增 Java assistant/v2/config 下 AssistantV2Properties、AssistantV2Configuration 及可选 application-assistant-v2.yml。默认关闭；开启只做本地必填、HTTP(S) 地址、绝对路径和时间配置校验，不创建连接或新端点。原 application.yaml 和 Controller 未修改。
3. 新增 v2 各包职责说明；backend/assistant 下 RAG 包骨架、corpus、七角色 catalog、提示词/工作流位置说明、绑定示例、契约/评测/模型/部署目录说明与 .env.example。角色全禁用、无工具授权，不伪造 Dify 导出。局部 .gitignore 排除凭据、Python 环境、缓存、权重和训练产物。
4. 新增 AssistantV2ConfigurationTest：27 项配置行为测试；加原助手 8 项回归共 35 项通过。后端 quality 全部 114 项通过。
5. 独立审阅未发现重要缺陷。核对新增文件格式、YAML/JSON、文档链接与忽略规则；原 708 个跟踪条目均未改变。

本轮实现新增文件共 29 个，准确路径列表见 stage1-file-checks.json。规划/验证记录另存当前资料包。

## 验证命令与边界

- 原助手基线：mvn -o -f backend/pom.xml -Dtest=AssistantControllerAgentBridgeTest,AssistantFactoryContextServiceTest,AssistantNluClientPayloadTest,AssistantTextFormatterTest test — 8 通过。
- 新配置与原助手回归：同上增加 AssistantV2ConfigurationTest — 35 通过。
- 项目单元测试：mvn -o -f backend/pom.xml -Pquality test — 114 通过，无失败或错误。
- quality profile 排除 IntegrationTest 与 ComputerApplicationTests，未启动实际业务系统或访问运行数据库。
- YAML 测试验证模板绑定和变量解析，未测试完整 Boot ConfigData profile 激活。后续实际接入部署前补充。
- 配置校验只验证资产路径格式，不检查目录存在、文件哈希或上游服务连通性。
- 全仓 diff 空白检查存在旧 backend/app.log 的尾空格；本轮没有修改该文件，新增文件无空白问题。

## 当前使用方式

原系统继续按原方式启动，不需要填写新密钥、启用新 profile 或租用 GPU。新配置默认关闭。

新助手问答、RAG 检索、GraphRAG、只读业务接口与 Dify 工作流尚未实现；即使将 enabled 设为 true，也不会切换旧聊天路由。后续按已确认阶段接入实际门面、工具、权限与知识服务。
