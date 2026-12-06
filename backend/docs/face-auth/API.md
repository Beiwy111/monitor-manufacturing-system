# Face Auth API

所有路径相对现有后端（默认 localhost:8088），前端经 `/api` 代理访问。保持统一 `Result {code,message,data}` 约定：业务错误使用 HTTP 200 + code 400/401/403/404/409/422/429/503；过大请求在读取前/读取时返回 HTTP 413。响应均 `Cache-Control: no-store`。错误不返回上游原始响应或异常堆栈。

| Method / path | 权限 | 输入与输出 |
|---|---|---|
| GET /auth/face/capabilities | 匿名 | enabled、configured、loginAllowed、demoOnly=true、livenessAvailable（真实健康状态）、livenessRequired=true、livenessMethod=RGB_PASSIVE、consentVersion、notice、maxImageBytes |
| POST /auth/face/preview | 匿名、当前授权、独立来源限流 | `{imageBase64,consent:true,consentVersion}` -> `{ready,message,box?}`；只检测当前画面，无用户查询、绑定变更或登录会话 |
| POST /auth/face/challenge | 匿名、限流 | `{username}` -> `{challengeId}`；默认 120 秒，仅可使用一次，绑定账号及服务器看到的来源地址 |
| POST /auth/face/login | 匿名、限流 | `{username,challengeId,imageBase64,consent:true,consentVersion}` -> `{token,demoOnly:true}` |
| GET /auth/face/me | 当前有效账号 | `{enrolled,state,bindingRevision,updatedAt,consentAt,pendingCleanup,demoOnly}` |
| PUT /auth/face/me | 当前有效账号 + 当前密码 | `{imageBase64,password,consent:true,consentVersion}` -> 状态；只操作当前用户，忽略客户端自报的 userId |
| POST /auth/face/me/test | 当前有效账号 + 当前密码 + 参与者授权 | 同录入请求字段 -> `{similarity,threshold,matched,bindingRevision,demoOnly:true}`；仅比较当前账号绑定，不修改样本、不签发 token；不同人被拒绝也返回 code=200、matched=false |
| DELETE /auth/face/me | 当前有效账号 + 当前密码 | JSON `{password}` -> 与 GET /me 相同的完整状态（含版本、更新时间和待清理数量） |
| GET /auth/face/users/{userId} | 当前有效 ADMIN | 指定用户状态，不返回图片、特征、Subject 或 image_id |
| GET /auth/face/users | 当前有效 ADMIN | `page=1,pageSize=20,keyword,name,username,department,state,sort=updatedAtDesc` -> `{items,total,page,pageSize,summary,departments}` |
| PUT /auth/face/users/{userId} | 当前有效 ADMIN + 管理员自己的密码 | `{imageBase64,password,consent:true,consentVersion,targetUserId,subjectConsent:true}` -> 目标用户状态 |
| DELETE /auth/face/users/{userId} | 当前有效 ADMIN + 管理员自己的密码 | JSON `{password}` -> 撤销状态；不能用目标用户密码替代当前管理员的再次验证 |
| GET /auth/face/me/audit | 当前有效账号 | `page=1,pageSize=20` -> 当前用户的目标操作历史 |
| GET /auth/face/users/{userId}/audit | 当前有效 ADMIN | `page=1,pageSize=20` -> 指定目标用户的操作历史 |
| GET /auth/face/service-status | 当前有效账号 | `{state,checkedAt,message}`；只读实时上游探测，不缓存成功状态 |
| POST /auth/logout | 现有登录会话 | 原接口，沿用现有 Redis 会话删除 |

状态查询和删除不依赖人脸识别服务启用或配置完整，但仍要求有效登录会话、相应管理权限，删除还需当前操作者密码。删除清空样本引用和授权时间/版本；操作审计保留。远端暂不可用时，撤销本地绑定并记录待清理任务，不能将 `pendingCleanup > 0` 视为样本已完全删除。

登录和管理请求的 consentVersion 必须来自 capabilities 的当前版本。imageBase64 允许纯 Base64，或 `data:image/jpeg;base64,...` / PNG Data URL。拒绝其他媒体类型、无效图像、大于 3MB、尺寸小于 240x240 或总像素超过 400 万的输入。摄像头前端输出 JPEG；后端去元数据重编码，远端请求采用 multipart，不使用浏览器直接调用 CompreFace。

当前授权版本 `face-demo-2026-11-v5`，旧版本不能授权新采集或代录入。管理中心手动拍摄并验证将提交的原始帧，展示照片及目标账号，经用户确认后才调用本人或管理员录入接口；确认使用的 Base64 与展示画面完全相同，不在确认时另拍一帧。确认是避免误操作的交互步骤，服务端仍以有效会话、当前密码、授权及图像质量校验作为录入条件。管理员代操作还需 subjectConsent 与匹配的 targetUserId。

人脸登录另有必需的本地 PAD：后端对同一重编码 JPEG 先 Detection/质量检查，再将服务端整数像素框 `{x,y,width,height}` 和纯 Base64 图像发送给本地 `/check`，成功后才执行 identity verify。`modelVersion` 必须为 `sfaf-b6d5f04ad787-v1`，`modelScores` 必须恰好两个有限的 [0,1] 数值，各自达到阈值（默认 0.90），`liveScore` 必须与两者均值一致（容差 1e-6），且 `label=live`。拒绝浏览器自报活体通过或检测框。未配置、健康异常、鉴权失败、超时或异常响应返回 code=503；活体不通过返回 code=401，均不产生 token、不进入身份比对。匹配测试仍仅比较相似度。健康检查成功最多缓存三秒，失败缓存一秒；网络响应限 8KiB，检查并发限 2，健康探测并发限 1 且不排队。参见 [活体服务配置](../../deploy/compreface/FACE-LIVENESS.md)。

质量条件：Detection/verify 的完整画面结果恰好一张人脸，检测概率默认 >=0.95，人脸框边长 >=100px，脸框区域亮度/清晰度通过启发式检查。1:1 相似度默认 >=0.85。阈值是演示初始配置，未声称适用于所有摄像头或人群；需要授权样本实测误接受/误拒绝后校准。

默认保护：账号最多 5 次失败尝试/5 分钟；来源最多 30 次登录尝试/5 分钟；challenge 也限流；管理操作每账号最多 10 次/5 分钟。账号/来源以散列值作为 Redis key，成功验证清除账号失败计数，来源计数不清除。只使用服务器 remoteAddr，不相信客户端自填 X-Forwarded-For。部署可信反向代理时需单独正确配置客户端地址转发，否则可能把共享代理视为同一来源。

自动检测 `preview` 每来源最多 120 次/默认 5 分钟（窗口沿用 attemptWindowSeconds），使用独立 Redis 计数，不消耗登录或管理次数；每个后端进程最多同时处理 2 个预检测请求，超出立即返回 503。画面不合格返回 `code=200, data.ready=false` 和固定调整提示；服务故障/限流返回 503/429，前端停止采集。合格时 `box` 包含归一化到 0–1 的 `x,y,width,height`，仅用于当前画面的框选及连续两帧位置稳定判断，不含身份、特征或 Key。预检测不会添加/修改 CompreFace 样本，也不写入每帧数据库审计。最后的 enroll/login 仍重新检查图像质量、密码/权限或账号匹配，不能将客户端 ready 标志当成认证依据。

## CompreFace 1.2.0 适配

- Detection: `POST /api/v1/detection/detect?limit=0&det_prob_threshold=...`，Detection API Key。
- Enrollment: `POST /api/v1/recognition/faces?subject=...&det_prob_threshold=...`，Recognition API Key。
- 1:1 verification: `POST /api/v1/recognition/faces/{image_id}/verify?limit=0&det_prob_threshold=...`，Recognition API Key。
- Scoped deletion: `DELETE /api/v1/recognition/subjects/{subject}`，删除对应 Subject 及样本，404 视为已经不存在。绝不调用删除全部 Subjects/全部 faces 的接口。

不请求年龄、性别或特征向量插件；不需要识别人群中其他用户。独立 Detection Key 用于录入前检查人数，避免样本添加接口可能挑选人脸而漏掉多人场景。

更新/删除的不确定结果有持久化清理记录。更新失败的临时 Subject 延迟至少 120 秒后清理，允许远端在途调用结束；中断超过 5 分钟的 ENROLLING 会被恢复。30 秒周期任务重试，每次最多 20 条，失败至少等待 60 秒。管理请求最多同步处理一条清理任务，余项继续显示 pendingCleanup。

审计接口返回 `{items,total,page,pageSize}`，每条仅含 `id,actorUserId,actorName,actorUsername,targetUserId,targetName,targetUsername,eventType,resultCode,createdAt`。普通用户只可查看以自己为目标的历史，客户端添加 userId 参数不会改变范围；ADMIN 可查看指定目标历史，无全量日志接口。姓名与账号来自当前用户表，已删除账号或后台维护操作者可为 null。历史按时间和审计编号倒序，在 SQL 中分页。录入检查失败、操作失败及远端清理结果均记录；管理员同步操作保留管理员 actor 与目标 target，后台重试 actor 为 null。

操作类型区分本人 `ENROLL/UPDATE/DELETE` 与管理接口 `ADMIN_ENROLL/ADMIN_UPDATE/ADMIN_DELETE`，即使管理员经管理接口操作本人账号也保留 ADMIN 前缀；是否更新依据操作开始时是否存在原样本。录入/更新分别记录 STARTED、ACTIVE 或固定失败原因。密码认证拒绝保留独立的 `ENROLL_AUTH/ADMIN_ENROLL_AUTH/DELETE_AUTH/ADMIN_DELETE_AUTH` 事件；远端清理为 REMOTE_DELETE。

识别排错：新增 `LOGIN_SCORE` / `TEST_SCORE` 事件，result_code 记录 `S=0.97000;T=0.85000;R4` 格式的比对分数、当前有效阈值和绑定版本。它不是人脸向量或识别准确率。历史只有 VERIFIED 的事件无法补算当时的分数；不得据此推断错误放行的具体原因。服务返回缺失、字符串、布尔值、非有限数或范围外的 similarity 时拒绝操作，不再把字符串/布尔值隐式转成数值。

官方接口依据：https://github.com/exadel-inc/CompreFace/blob/v1.2.0/docs/Rest-API-description.md

状态响应另含 `serviceMismatch`，表示当前服务配置与绑定记录不一致。此时禁止验证/更新，仍可撤销本地绑定，但远端清理必须恢复原服务配置后重试。存在 pendingCleanup 时暂停新录入，避免未完成的数据清理被后续更新掩盖。

## 管理中心目录与状态

状态响应另含安全账号摘要 `account:{userId,username,realName,department,roleName,accountStatus}`，不返回密码、联系方式、员工编号、头像、图片、特征或远端样本标识。不存在的目标返回 code=404。`managementState` 与目录筛选采用相同 SQL 判定：`ENROLLING` 为 `UPDATING`；存在待清理、服务配置不一致、ACTIVE 缺少样本引用或未知绑定状态为 `ERROR`；有效 ACTIVE 为 `BOUND`；无绑定或 NONE 为 `UNBOUND`。ERROR 仍可能保留原有效绑定，具体看 `enrolled`，不得把替换失败解释为原绑定丢失。

目录的 keyword 为姓名或账号的联合 OR 搜索；可选的 name/username 仍分别筛选对应字段，多个条件按 AND 组合。搜索均为字面子串筛选（转义 SQL 通配符），department 为精确匹配，state 仅接受 `BOUND/UNBOUND/UPDATING/ERROR`，sort 仅接受 `updatedAtDesc/updatedAtAsc`。每页 1–100 条；页码从 1 开始。无绑定时间的账号排在末尾，同时间以 userId 稳定排序。`total` 是筛选后的数量；`summary:{total,bound,unbound,abnormal}` 是全部账号的数据库统计，abnormal 仅包含 ERROR，正常进行中的 UPDATING 不计入异常；departments 是全部账号中非空部门列表。目录查询覆盖系统内全部用户，权限与现有全局 ADMIN 用户管理一致。

代录入必须有与路径完全相同的显式 targetUserId，当前版本的 consent，并明确确认 subjectConsent。subjectConsent 是操作者声明目标本人已知情同意，不是活体或在场证明。普通用户无权调用代录接口；服务端只以当前管理员密码再次认证。停用账号、缺少或停用角色拒绝录入；上传完成后再次检查目标有效性，失败保留原绑定并持久化临时样本清理任务。

service-status 的 state 为 `AVAILABLE/UNAVAILABLE/DISABLED/NOT_CONFIGURED`。AVAILABLE 必须成功调用 Recognition Key 的只读 `GET /api/v1/recognition/subjects` 并验证返回 subjects 数组；不返回数组内容、Key 或地址。message 明确该检查只证明识别管理接口及鉴权可达，未测试 Detection Key、检测模型、活体、图像比对或准确率。上游失败、超时、鉴权失败或无效响应为 UNAVAILABLE；未启用或缺少配置时不访问上游。
