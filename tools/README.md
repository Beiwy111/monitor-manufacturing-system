# 项目工具

| 目录 | 用途 |
| --- | --- |
| codegen | Java CRUD 生成器及 schema.tsv；生成器读取同目录 schema，输出到原 backend |
| maintenance | 一次性 Redis 等维护工具；核对目标环境后手动运行 |
| verification | 历史业务验证工具；tfinal.ps1 会创建采购测试数据 |
| performance/jmeter | 可复用 HTTP/JDBC 压测计划、运行器、配置模板 |

JMeter 从脚本所在目录解析输入与输出位置，不依赖旧根目录 performance。
本机账号、数据库配置和结果目录保持 Git 忽略。

生成器只有显式运行脚本时才生成文件；执行会覆盖对应 Java CRUD 文件，正常业务开发不需要运行它。
