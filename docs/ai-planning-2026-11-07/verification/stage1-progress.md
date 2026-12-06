# SDD ledger — plan: planning/14-stage1-foundation-plan.md

Ruling: 用户已批准目录并明确要求开始搭建，直接执行当前阶段，不再重复请求计划批准。

Ruling: 当前工作区有大量用户未提交代码，用户要求基于现有项目且保留原功能；在当前文件树创建 codex/assistant-v2-foundation 分支并仅新增文件，不创建基于旧 HEAD、缺少当前修改的第二套工作树。以已有文件哈希对照保护原状态；不提交用户改动。运行隔离上下文测试，不启动实际业务服务。

Ruling: 第一阶段仅基础结构，不实现启用后的问答。开启配置只验证基础设置，原路由始终保留；文档明确此边界，未来第二阶段再接新门面。

Ruling: 没有真实 Mapper/客户端前不创建扫描器或空接口；专用 Mapper 条件注册在首个只读工具阶段实现。

Pre-flight: 配置字段/环境模板共享 Task 1 字段名，Task 2 按同一字段生成；catalog 为规划登记，不作为当前运行时授权来源。

Task 1: complete — 原助手基线 8 项通过；先新增配置测试，运行因 AssistantV2Configuration/Properties 尚不存在而失败（stage1-red.log）；补实现后配置 27 项 + 原助手 8 项共 35 项通过（stage1-green.log）。

Task 2: complete — 新增后端集中资产、七角色禁用登记和 Java 包职责文件；无客户端、路由或 Mapper 接口。YAML/JSON、目录链接、七角色唯一性与忽略规则检查通过（stage1-file-checks.json）。

Task 3: complete — mvn -o -f backend/pom.xml -Pquality test：114 tests / 0 failures / 0 errors / 0 skipped，BUILD SUCCESS；隔离配置与单元测试，不含真实服务集成测试。原 708 个 Git 跟踪条目哈希/存在状态一致。

Review: 独立只读审阅无重要缺陷。非阻塞建议为增加 Spring Boot ConfigData profile 激活测试；当前测试通过直接加载 YAML 验证模板和变量绑定，不宣称已验证完整应用启动/profile 切换。当前阶段无启动入口变更，记录此验证边界，正式接入部署时补。

Ruling: 全仓 git diff --check 命中原有 backend/app.log 尾空格，不修改用户日志；本轮新增文件独立空白检查通过。原文件哈希未变化，不能将历史日志问题记作本轮回归。

Ruling: 用户授权的是第一阶段实现，未要求提交、合并或推送；保留 codex/assistant-v2-foundation 分支与未提交新增文件，不提出无关发布/合并确认流程。
