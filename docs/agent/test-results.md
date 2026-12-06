# 测试结果（2026-11-14）

## 自动化
- Java runtime及订单模块：130项，失败0，错误0。包含权限撤销、跨用户上下文、固定SQL绑定、精确订单依赖、纯知识不读业务表、筛选、引用、草稿幂等、传输限额。
- 前端：138项通过；涉及流式分块、取消、历史、输入框、订单确认、来源URL过滤、完整CSV及公式注入防护。
- Python RAG：79项通过，含内存Qdrant隔离测试、版本切换/撤回、GraphRAG、BM25/RRF、七格式解析、扫描PDF拒绝和API鉴权。
- Dify节点/工作流：36项通过，含去重来源编号、知识澄清保留、顺序和输入契约。
- 前端构建与隔离Java编译通过；原MES target/classes未改。

## 真实本地联调
- 已登录真实MES：查询库存→其中库存不足（同会话）→LCD知识问答→订单100质量+知识建议。
- CSV真实下载包含全部返回字段和记录；没有使用Mock数据替换页面结果。
- 订单100交付：实际执行ORDER/SUPPLY/PRODUCTION，返回E1/E2/E3/E4并保持INSUFFICIENT_EVIDENCE，不作交付承诺。
- 维修+报警+库存流水：实际执行EQUIPMENT/SUPPLY并返回三类真实表格。
- 未完成工单：只取真实未完成状态，包括DRAFT/QC_PENDING，排除COMPLETED。
- 本地hybrid接口200，4条真实文献命中，retrieval_method=bm25_vector_rrf。
- 本地parse接口200，返回DRAFT/persisted=false，不入库。
- 以上7条真实聊天场景无控制台错误/页面异常，宽度检查通过。截图在docs/ui-verification/agent-expansion。

## 限制与区别
- 本轮没有真实提交订单；订单写入仅隔离自动化/既有测试，不能宣称真实创建联调通过。
- 文档解析API已验证，不等于聊天上传→文件问答→审核入库整链完成。
- 财务、设备控制、派工、正式订单修改取消未执行。
- 对超大数据仍有明确限额；尚无独立服务端全量大文件导出。本轮修复了真实历史记录触发原0.5MiB限制的问题。
- 非ADMIN业务权限扩展尚未完成。未用测试替身通过替代真实服务验收。

详见verification-summary.json及各测试代码。初次历史联调失败及修复见development-progress.md。

最新历史明细已逐条核对DOM总行数与三类接口返回rows之和一致，未完成工单再次复验通过；最后表头字段改动后另运行27项展示测试和前端构建通过。

## 2026-11-15 流式回归验收
- Java：138项中135通过、0失败、0错误、3跳过。覆盖SQL执行期间HTTP observe不被阻塞、取消迟到结果、重复begin/提前complete拒绝、慢observe时文字先抵达、同范围日期复核及连续问题日期继承、无效日期拒绝、未知维修时长不填0。
- 前端：143通过，含明确只读问题跳过订单提取、写入/混合请求继续原流程、原订单权限/版本/确认行为、实际工具步骤白名单、消息流和会话恢复。Dify36通过。Vite构建通过（既有打包体积/插件耗时提示仍存在）。
- 实际浏览器：frontend/tests/workbench-live-stream.browser.py；库存、知识、日期筛选、维修空范围4场景通过；额外5条真实维修明细逐设备用Decimal核验合计通过，无业务写入。
- 流式证据：知识135个delta在不同时间抵达，final前正文17次可见变化；生产短句也有2次可见变化。短库存句仅1次可见采样，原始片段已分批抵达，不用人为延迟冒充逐字输出。
- 1440px截图及逐事件到达时间：docs/ui-verification/stream-live/；真实执行中截图：docs/ui-verification/stream-live-maintenance/agent-running-1440.png。页面/控制台错误均为0，无整页横向溢出。
- 此轮未对原订单写入路径宣称token级流式，原完整校验响应和人工确认保留。

## 2026-11-15 P0 范围组合 / P1 维修区间
- Java runtime/orders：150 项，147 通过、0 失败、0 错误、3 个原环境集成用例跳过。覆盖绑定 SQL、非法/跨域筛选拒绝、真实范围复核、客户名称字面量、连续关键词/状态继承和新主题隔离、区间重叠及无效时间。
- 前端 144 项通过；新增设备汇总列顺序和原始字段保留断言；Dify 36 项通过；Vite 构建通过，既有动态导入警告仍保留。
- 实际浏览器 7 个只读场景：全部库存21条→单仓库/库位可用库存1条→保留范围的缺库存追问；全部订单12条→客户+日期1条；5条维修记录的时间段并集与独立Python复算一致；多个仓库请求澄清，无业务子Agent假执行。
- 所有查询保留真实流式 delta 与实际角色记录；无浏览器控制台错误或页面异常，无整体横向溢出。
- 本轮没有提交正式订单、修改权限、修改业务库或重启原8088进程。只有独立助手18082和SUP/EQUIPMENT的已映射Dify应用更新，无需新密钥。
- 验收脚本 frontend/tests/workbench-scopes.browser.py，截图/结果 docs/ui-verification/p0-scopes；追加关键词连续追问使用同脚本 --keyword，报告位于 docs/ui-verification/p0-keyword。

## 本次继续：持久范围和边界审查
- Java最终158项（21个runtime/orders测试类）：155通过、3个原有环境集成测试跳过，0失败、0错误。汇总仅统计本次选定测试类，排除输出目录内历史遗留报告。日期覆盖补充断言后47项定向回归通过。
- 覆盖本地签名、过期、跨namespace复制、跨用户/会话、路径限制、权限撤销、恢复后数据重新读取、取消任务不恢复；中文“近/过去/最近七天”不会被前一次日期覆盖；不含仓库与顿号多个仓库不误查。
- Windows PowerShell 5读取实际配置成功，含等号的测试值解析保持完整；真实重启18082/18083成功，原8088/5173进程不变。
- frontend/tests/workbench-scopes.browser.py --restart 真实浏览器跨两服务重启续问通过，EVIDENCE_READY与SUPPLY真实执行均出现，签名文件无facts/reply，控制台错误为0。截图及报告见docs/ui-verification/p0-restart。
- 前端144测试、Dify36测试和Vite构建结果同上；本段新增的是独立Java运行时/网关及部署脚本，没有修改原业务提交入口或数据库。

## 2026-11-15 P0 查询集合/证据工具与 P1 质量趋势
- Java运行时20个测试类161项通过，0失败、0错误、0跳过；本次范围是runtime，不混算此前orders等目录报告。
- Dify工作流49项、前端172项通过；生产构建通过，原有动态导入/第三方打包提示仍存在。
- 新增测试覆盖：参数化多值IN/NOT IN、同范围count/rows、错误领域拒绝、客户名称字面量、最多8编码、未支持否定不反向执行、状态并集/排除/空集合、排除追问只收窄确认范围、原显式预览兼容、E0–E5/Q1/D1/A1角色/字段/前序依赖拒绝、质量样本加权/待检/负数/矛盾/重复/零分母/时区/分物料分单位、明细与原始精度保留。
- 真实浏览器脚本 frontend/tests/workbench-p0-p1.browser.py：12场景通过，业务写入0；每条SSE最终文本与真实增量拼接一致，界面无脚本错误、无整体横向溢出。报告与截图 docs/ui-verification/p0-p1-continuation/。
- 质量12条记录完整保留，按日按物料单位11组；有效组比例使用独立Decimal复核。模型质量分析引用状态为VALIDATED_REFERENCES。
- 单张订单交付仍严格ORDER→SUPPLY→PRODUCTION，保留原INSUFFICIENT_EVIDENCE判断；库存+工单+设备真实角色执行区间重叠。
- 最后一次只读代码复核发现四项问题，全部补红绿回归修复；旧显式预览身份未为新注册器放宽，原权限、业务接口及数据库不变。
- 新服务真实停止回归4项通过：三个专家并发时停止、回答中停止、切换会话、传输断开，均为CANCELLED且动画与文字停止；报告 docs/ui-verification/p0-p1-continuation/stop-verification.json。
- 最后视觉检查仅调整趋势表列优先级，将抽检比例放到首屏可见区域，所有其他字段仍可横向查看；相关展示测试与生产构建再次通过。截图 docs/ui-verification/parallel-agents/p0-p1-visual-final-qualitytrend.png。

## 2026-11-15 P0 审计、多客户与 P1 报警趋势
- Java运行时22个测试类175项通过，0失败/错误/跳过；日志 backend/assistant/rag/data/p0-audit-p1-final-all.log。测试中的audit persistence unavailable来自专门构造的临时目录故障，不是实际服务日志。
- 前端173项通过、生产构建通过；Dify50项通过。隔离runtime-build/workbench-build编译，不操作原MES target/classes。
- 新覆盖：审计签名篡改/密钥变更/过期/内存TTL/跨owner/256事件界限/中断重启未知状态/128次磁盘故障后的恢复；HTTP审计重启可读、原结果接口仍过期、当前非ADMIN拒绝；多客户文字字面量/参数化IN/同范围count与rows/追问/含糊否定与不完整列表；报警上海日期/按设备类别等级状态分组/重复与缺失/返回不完整；大结果decision只回执而不复制或截断事实。
- 红绿证据保留：p0-audit-first.log、p0-audit-review-red.log、p0-customer-edge-red.log、p1-alarm-front-red.log、p0-large-receipt-red.log；后续完整绿色回归见上。
- 真实浏览器 frontend/tests/workbench-audit-customers.browser.py 六场景全部通过：订单基线、多客户并集、同范围待审、客户否定澄清、按日报警、库存/生产/设备并行。完整1185条报警→774组，Counter独立核对分组数量。
- 每次真实SSE增量拼接等于最终reply；18个报警任务审计元数据事件逐项匹配原始eventId。独立助手实际重启前后审计events完全相同，状态COMPLETED且PERSISTED。不是重放执行，也没有恢复过期业务结果。
- 报告/截图 docs/ui-verification/audit-customers-alarms/verification.json；原MES和前端PID不变，无业务写入，界面布局、逐字输出、三批并行结构未改动。
- 最新部署停止回归4项通过：parallel-stop、stop、switch、disconnect均为CANCELLED，停止后文字和动画稳定；报告同目录stop-verification.json。


## 2026-11-15 权限与工单识别本轮
- 隔离 Java runtime：188 项全部通过（包含权限矩阵、客户 SQL 交集、操作员范围、撤权、工单编号/尾号/指代、歧义拒绝、风险状态与发货归属）。ReadOnlyNaturalAccess 测试从旧 ADMIN 检查升级为新有效身份/菜单检查，保留回滚与只读事务断言。
- 前端：176 项通过；新测服务端能力驱动非管理员查询、权限指纹变更清除历史证据、完整派工与风险行保留。npm run build 成功；既有打包告警不影响构建。
- Dify：50 项通过；SUP 56 节点已部署最新规划提示词/能力上下文，不改变原并行依赖和模型配置。
- 真实只读接口：23 项通过；两名客户各自订单集合与 SQL 对照，跨客户精确查询拒绝，库存越权拒绝；操作员关联集合与本人派工逐行核对；QC/DEVICE/WAREHOUSE/ORDER/PLANNER 允许与拒绝领域核对。
- 管理员浏览器/Dify：五场景通过：7001、WO202607001、连续指代、订单交付风险、库存+生产+设备并行。真实 message_delta 拼接与最终正文一致；三专家启动先于任一专家完成；无页面错误与整页横向溢出。
- 截图与本地报告：docs/ui-verification/p0-access-browser/，接口报告 docs/ui-verification/p0-access/integration.json。当前工单 WO202607001 派工记录 0 条，风险结果 12 行，均为实库只读读取，不使用展示 Mock。
- 未创建/提交订单、修改派工、修改角色或客户绑定；真实登录仅产生原系统正常会话/登录审计。

- 非管理员真实登录追加验证通过：2 名 CUSTOMER + QC/OPERATOR/ORDER/DEVICE/WAREHOUSE 共 7 个原有账号，经原 MES /auth/login 与 /auth/userInfo 获取身份；所有账号均拒绝旧显式管理员预览（403），状态接口不返回预览订单号。两名客户通过真实聊天/Dify 获得各自企业的完整订单集合，message_delta 多次输出，控制台无错误；报告及截图见 docs/ui-verification/p0-access-roles/。
- 最终部署后 23 项只读集成复验仍通过；8088 PID 12884、5173 PID 33012 未变化。独立服务已更新为 18082 PID 45792、18083 PID 46492。无需填写新密钥或重启原 MES。


## 2026-11-16 跨订单资源风险
- Java isolated runtime：199 项，0 失败/错误/跳过；同池库存不重复占用、冻结/预留库存处理、领料不盲目抵扣、多交期优先、BOM/库存异常、人员/设备正反重叠、缺窗口/缺计划行、客户拒绝资源读、来源变化使结果失效均覆盖。审计持久化故障注入测试会输出预期告警。
- 前端：178 项通过，npm run build 成功（保留已有动态导入打包告警）；新增表格保留全部服务器行、资源证据安全投影，未暴露任意原始字段。
- Dify：52 项通过，包含大证据有界专家阅读、不变更原始事实、截断显式标记及风险限定词。SUP/SUPPLY/PRODUCTION 已生成并更新，SUP 56 节点结构不变。
- 真实只读 runtime/SQL：5 场景通过：管理员全范围、两客户分别隔离、管理员显式客户筛选、计划员权限不足。公共库存逐物料与独立 SQL 汇总核对，设备重叠与独立区间 JOIN 核对；全程事务只读并回滚。
- 现库：48 行供料情景、48 行 BOM 计算依据，均为共享池竞争但当前分配情景无缺口；当前/未来有效排程交叉重叠 0。47 条覆盖/矛盾记录（物料与产能各自记录，不能当成 47 个订单）：4 进度矛盾、8 未规划行、8 无活动计划、15 无唯一派工窗口、12 无当前排程。
- 进度矛盾订单：CO202607001、CO202607002、CO20260719002、CO20261114001；这是计划与工单记录不一致，不是确认延期或根因。
- 管理员真实浏览器/Dify：跨订单资源问题及普通库存查询通过；3 专家全部启动早于任一专家结束；资源工具真实事件保留；75 个文本增量拼接与最终回答一致；48 行物料表逐行完整渲染。1440/1920 视口无整页横向溢出、无页面脚本错误；审计 eventId 与真实 SSE 一致且已落盘。
- 7 个已有非管理员账号真实登录复验通过；旧显式管理员预览全部拒绝。2 个客户实际聊天风险分析仅返回本企业订单及授权不足说明，不返回共享物料/产能或他人竞争信息；均保持多次文本增量。
- 报告/截图：docs/ui-verification/shared-resource-risk/、shared-resource-risk-browser/、shared-resource-roles/。未修改业务记录、角色、客户绑定或数据库结构；真实登录仅走原系统会话与审计机制。
