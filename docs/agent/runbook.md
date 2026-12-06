# 运行与部署

本机已应用本轮助手更新，刷新 http://localhost:5173/assistant 即可，无需提供新模型Key或重启原MES。

原系统启动方式保持：backend执行mvn spring-boot:run；frontend执行npm run dev。
独立助手沿用backend/assistant/deploy/Start-AssistantLocal.ps1，一键检查已有服务，已运行则跳过。

源码变更后的维护部署（不是每次开机都做）：
1. Build-AssistantRuntime.ps1 -OutputName runtime-build 与 -OutputName workbench-build，隔离输出，不能对原MES target执行clean。
2. 确认没有正在运行的助手任务后，只重启明确身份的18082/18083助手进程；原8088不动。
3. Python依赖见rag/requirements.txt和requirements.lock.txt，新增pypdf==7.1.0已在当前.venv安装；知识服务重启18081，Qdrant/Neo4j无需重建。
4. build_stage5.py --role SUP/QUALITY生成DSL；Manage-Stage5Dify.py deploy --roles SUP QUALITY发布映射的已有应用，复用已有私有配置。
5. pytest、Node测试、隔离Maven及frontend/tests/workbench-expansion.browser.py验证；浏览器脚本为只读联调，使用项目本地测试登录配置，不输出token。

现有.env.*.local继续只在本机保存。不要把这些文件、服务密钥或测试会话token上传到文档或版本库。

可试问题：查询所有库存；其中哪些库存不足；查询未完成生产工单；查询设备维修记录和报警记录；查询库存变动流水；LCD面板常见缺陷有哪些；查询订单100质量异常并结合知识库建议；检查订单100能否按时交付。

库存不足当前只筛记录可用量≤0，不是按需求的精确缺料判定。精确订单交付仍需指定已有订单。上传解析不会自动入库；尚未开放财务/设备控制/派工写入。

## 2026-11-15 流式检查
不能只统计delta数量：使用frontend/tests/workbench-live-stream.browser.py检查不同片段到达时间，以及最终result之前浏览器正文是否多次变化。短库存回答只有一句话可能很快结束，使用较长的知识问答验证连续输出。查询结果表格作为已复核事实完整显示，不将真实记录人为逐条延迟播放。
