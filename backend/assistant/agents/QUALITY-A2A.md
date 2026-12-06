# 质量初查 → A2A 设备协查 → 质量复核

本次实现复用现有 SUP、QUALITY 和 EQUIPMENT 工作流，其余四个专家的调度方式不变。流程只读业务数据，不维修设备、不改变质检判定。默认关闭 A2A，旧配置仍可启动。

## 展示时怎么讲

“质量专家先查看具体检验单。如果发现异常，需要进一步核对关联设备，就提交一张设备协查申请。总协调校验权限和范围，通过 A2A 把任务交给设备专家。设备专家返回有关联依据的记录，质量专家把新证据和初查结果放在一起复核，最后由总协调汇总。每一步都有独立任务和证据引用，可以追溯。”

```mermaid
sequenceDiagram
    participant S as SUP 工作流
    participant Q as 质量工作流
    participant R as 业务运行服务
    participant A as A2A 适配层
    participant E as 设备工作流
    S->>Q: 原有质量初查
    Q->>R: 登记初查与协查请求
    S->>R: quality-followup/start
    R->>A: EQUIPMENT_ASSIST（服务端 taskRef）
    A->>E: 调用已发布设备工作流
    E->>R: 按 taskRef 取证、登记结果
    A-->>R: A2A Task + 设备结果 Artifact
    R->>A: QUALITY_REVIEW（新的 taskRef）
    A->>Q: 调用已发布质量工作流
    Q->>R: 读取初查+设备证据、登记复核
    A-->>R: A2A Task + 质量复核 Artifact
    S->>R: observe（有界轮询）→ finalize
    R-->>S: 校验后的结果、初查记录和协作状态
```

## 具体改动

| 位置 | 行为 |
|---|---|
| QUALITY 初查 | 保留原有五字段分析；可输出 `schemaVersion: "2"` 和最多一条设备协查请求；省略 `collaborationRequests` 按空列表处理，显式提供时仍严格校验类型与引用 |
| 请求校验 | 仅接受 `targetRole=EQUIPMENT`、`purpose=CHECK_RELATED_EQUIPMENT`，必须引用本次检验单业务证据 |
| SUP | 原有三批专家执行后，新增启动协作、查询状态、循环等待和超时分支，再进入汇总 |
| EQUIPMENT | `stage=EQUIPMENT_ASSIST` 时，只分析当前检验单关联的设备、报警、报工和派工证据 |
| QUALITY 复核 | `stage=QUALITY_REVIEW` 时，读取初查、设备分析和新增证据；不再发起协查 |
| 两个专家输入 | 新增可选 `task_ref`；缺省时保持原有调用方式，填写时由后端验证角色、运行和任务的归属 |
| 最终输出 | 保留初查原回执，复核结果使用新回执；新增 `qualityCollaboration`，成功复核时附带 `qualityInitialAnalysis` |
| 执行记录 | 设备协查、质量复核各有独立 taskId，复用现有前端执行明细 |

触发范围限于：一张明确的检验单、已取得质量异常、已找到设备关联、当前账号拥有质量/生产/设备查询权限。无直接逐件关系时仍明确标注同工单背景关系；不会扩展到全厂设备。报警读取范围沿现有检验追溯，不能把“检验前的报警”说成“该产品生产时的故障”。

## A2A 接口

适配层是运行服务同进程的 loopback HTTP 服务，默认端口 `18083`。使用 A2A **1.0 HTTP+JSON** 的任务/Artifact 交互方式，当前实现限定于本项目两个专家和新任务提交；不支持流式推送，也不实现通用多轮任务继续。

- Agent Card：`GET /agents/{quality|equipment}/.well-known/agent-card.json`
- 提交：`POST /agents/{quality|equipment}/message:send`
- 任务：`GET /agents/{quality|equipment}/tasks/{id}`
- 取消：`POST /agents/{quality|equipment}/tasks/{id}:cancel`
- 列表：`GET /agents/{quality|equipment}/tasks`

除 Agent Card 外，需要 `Authorization: Bearer <内部 A2A token>` 和 `A2A-Version: 1.0`。不向公网开放。与 Dify 的连接由适配器内部完成，Dify 专家应用密钥不进入消息或证据包。

消息只允许下面三个业务字段，不允许模型自行提供设备清单、用户身份、SQL 或查询 URL：

```json
{
  "message": {
    "messageId": "客户端生成的唯一消息标识",
    "role": "ROLE_USER",
    "parts": [{"data": {
      "runRef": "后端签发的运行 UUID",
      "taskRef": "后端签发的协作任务 UUID",
      "taskGoal": "核对当前检验单关联设备"
    }}]
  },
  "configuration": {"returnImmediately": true}
}
```

A2A task id 与业务 taskRef 是不同标识。收到 Artifact 后还须核对后端已登记的 resultRef，模型文本不能冒充有效回执。同一运行重复启动不会重复派单；同一 A2A messageId 的相同提交复用任务，不同内容拒绝。

## 本机启用

2026-11-28 已按用户要求发布到本机 Dify、配置并启用 A2A，并使用真实检验单 `QI202611001` 完成全流程验证。本机 A2A 端口为 **18085**（18083 已被工作台使用）。详见[本机发布验收记录](../verification/quality-a2a-live-2026-11-28.md)。下面保留新环境的部署步骤。

1. 通过现有部署方式构建/启动新版运行服务，先保持 A2A 关闭。参考 `backend/assistant/deploy/Build-AssistantRuntime.ps1`、`Start-AgentRuntimeLocal.ps1` 和现有 Stage5 部署文档。
2. 更新并发布 `workflows/stage5/QUALITY.yml`、`EQUIPMENT.yml`、`SUP.yml`。保留当前 provider/tool 绑定及每个应用的 `ROLE_API_KEY`。先发布两位专家，再发布 SUP。其他四份 DSL 也由同一生成器更新了共享代码，可以一并更新。
3. 在本机私有 `backend/assistant/deploy/.env.agents.local` 填入以下配置。应用 key 来自对应已发布 Dify 工作流；与 `MES_AGENT_QUALITY_KEY` 等运行服务角色密钥不同。

```dotenv
MES_QUALITY_A2A_ENABLED=true
MES_QUALITY_A2A_PORT=18083
MES_QUALITY_A2A_TOKEN=<32至256位随机字母数字或下划线短横线>
MES_QUALITY_A2A_DIFY_URL=http://127.0.0.1:18080/v1
MES_QUALITY_A2A_QUALITY_KEY=<质量工作流应用API key>
MES_QUALITY_A2A_EQUIPMENT_KEY=<设备工作流应用API key>
```

4. 按实际 Dify 服务端口调整 `DIFY_URL`，保留 `/v1`，重新启动运行服务。不要把私有 key 写入 YAML、提示词、浏览器代码或提交到仓库。
5. 用有相关权限的账号查询一张**真实存在、有异常且有关联设备**的检验单，例如“分析检验单 `<实际编号>` 的质量异常，必要时请设备专家协查”。是否协查仍取决于初查请求和后端校验，不能仅凭用户写了“协查”绕过校验。
6. 验收运行记录中依次出现质量初查、A2A 设备协查、质量复核；最终 `qualityCollaboration.state=COMPLETED`，初查回执不变，新增设备和复核的 resultRef。旧的库存、订单及单专家查询应仍能运行。

关闭方式：`MES_QUALITY_A2A_ENABLED=false` 后重启。新工作流遇到确需协查但未配置时，明确返回 `NOT_CONFIGURED` 并保留初查，而不伪称已完成复核。

## 时限、失败和边界

- 一个运行最多一轮设备协查和一次质量复核，无递归任务。
- 后端协作总预算 240 秒，每位专家 Dify 请求上限 105 秒，A2A 客户端任务上限 115 秒。SUP 最多查询 60 次，每次后端最多等待 5 秒；到期进入明确超时分支。
- A2A、Dify、权限、证据或复核失败，保留初查和已经登记的设备事实，结果标记证据不足，记录具体协作状态。
- 用户取消后不再开启下一阶段；已在运行的 Dify 模型请求可能仍在外部结束，但迟到回执不能恢复被取消/超时的业务任务。
- 汇总前重新读取证据。发生变化时返回 `DATA_CHANGED` 并清空过期事实、引用和分析，要求重新查询。
- 状态沿用当前运行服务的内存存储，进程重启后不恢复在途协作；没有新增持久队列。
- 自动化集成测试使用真实本机 HTTP 协议、真实权限/任务校验和 A2A 适配器，数据库和外部模型回答采用受控测试数据。真实模型效果和已发布 Dify 应用仍需按上述步骤验收。

## 测试入口

从仓库根目录执行：

```powershell
mvn -q '-Dtest=com.upc.computer.assistant.v2.runtime.*Test' -f backend/pom.xml test
python -m pytest backend/assistant/agents/tests -q
node --test frontend/src/utils/agentInspector.test.js frontend/src/utils/collaborationTimeline.test.js frontend/src/utils/workbenchGraph.test.js frontend/src/utils/taskEventStream.test.js
```

重点测试包括版本兼容、真实 HTTP 完整链路、外来引用、角色越权、取消与迟到结果、重复启动、未配置、失败降级及设备证据变化。生成的 loop、assigner、HTTP、条件和代码节点还用本机 Dify 安装的原生模型校验。

2026-11-28 自动化验证：后端 runtime 包 312 项（309 通过、3 项现场数据库测试按条件跳过），Dify 工作流/节点 86 项通过，相关前端执行记录与事件流 31 项通过。本机 Dify 原生模型校验 68 个节点，并实际执行、校验全部 7 个角色输入 Code 节点的返回字段。独立代码复核提出的两处证据失效问题已修复并复核通过。随后完成已发布 Dify 应用与真实模型的现场验收：质量协作约 69 秒完成，原有库存查询约 31 秒完成，详见上述验收记录。
