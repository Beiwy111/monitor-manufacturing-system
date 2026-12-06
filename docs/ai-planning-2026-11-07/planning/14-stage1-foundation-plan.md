# 新助手第一阶段基础结构 Implementation Plan

> For agentic workers: use superpowers:executing-plans. 本轮用户已授权立即执行第一阶段；不再次请求批准。

**Goal:** 建立 backend 内集中助手目录、默认关闭的 Java 配置与七角色登记，保留原业务和助手路由。

**Architecture:** 原项目原位保留；assistant/v2 仅增加独立配置注册与启用时的本地配置校验。非 Java 资产集中 backend/assistant，明确未实现的服务和工作流。此阶段不增加接口、客户端、数据库访问或运行时调度。

**Tech Stack:** 项目现有 Java 17 / Spring Boot / Lombok / JUnit / ApplicationContextRunner；不增加依赖。

**Spec:** [13 后端集中目录设计](13-backend-assistant-v2-design.md)。仅实现基础结构切片，不宣称完成模型、RAG、API 或七工作流。

## Global Constraints

- 原助手、原配置和 Controller 不变；assistant.v2.enabled 默认 false。
- 不连接数据库、Redis、模型、Dify、Qdrant 或 Neo4j，不启用后台任务。
- 不创建空 Controller/Service/Mapper；第一条真实 Mapper 加入时再配置专用扫描。
- 测试使用隔离 Spring 配置上下文；不启动 ComputerApplication 或 IntegrationTest。
- 不修改既有未提交代码、不提交 Git；只在新分支添加本轮文件。

## Review Focus

- 缺少所有新服务与密钥时默认配置可加载：任务 1。
- 启用但配置缺失或超时/保留期非法时应清楚失败且不泄露密钥：任务 1。
- profile 加载仍默认关闭，环境变量覆盖可生效：任务 1。
- 新包被组件扫描后不增加业务接口和外部调用依赖：任务 1。
- 七角色资产不得伪装成已验证的 Dify 导出，旧调用保持原样：任务 2/3。

## Task 1: Java 配置与安全默认值

**Files:** 新建 assistant/v2/config/AssistantV2Properties.java、AssistantV2Configuration.java、application-assistant-v2.yml，以及对应 AssistantV2ConfigurationTest.java。

**Interfaces:** prefix assistant.v2；enabled=false；assetsRoot；Dify baseUrl/apiKey，Knowledge baseUrl/apiKey；connectTimeout=5s、readTimeout=120s；runtime.runTimeout=10m、retention=24h。只绑定和本地校验，不创建客户端。

- [x] 写配置上下文测试：默认/显式关闭无外部依赖、启用缺字段失败、完整配置绑定、非法 URL/时间失败、profile 默认关闭和环境变量覆盖。
- [x] 运行测试确认新类缺失导致失败。
- [x] 实现最小配置；启用才校验必填路径、HTTP(S) URL 与凭据、正数超时及保留期。错误仅报告字段名。
- [x] 运行新测试及旧助手回归，确认通过。

## Task 2: 集中目录与资产登记

**Files:** backend/assistant/{README.md,.gitignore,rag/,agents/,contracts/,evaluation/,models/,deploy/}；Java v2 各包 package-info.java。

**Interfaces:** agents/catalog.yaml 登记 SUP、SUPPLY、ORDER、PRODUCTION、QUALITY、EQUIPMENT、AFTERSALES；status=planned，tools=[]，不开放权限；后续真实工具登记须评审。

- [x] 创建职责说明与七角色登记；工作流目录只放说明，不能放虚假可导入包。
- [x] 创建无密钥环境模板，明确 Spring 不自动读取 .env，profile 不启用新路由。
- [x] 检查目录、YAML 解析、七个唯一角色、忽略规则与文档相对链接。

## Task 3: 验证与交付

- [x] 运行任务 1 的测试和既有助手回归；必要时运行 quality 单元测试配置。
- [x] 对比本轮基线，原跟踪文件应保持一致；git diff --check。
- [x] 独立审阅本轮新增内容并处理重要问题。
- [x] 记录改动清单、测试结果与未实现边界；不提交、不推送。
