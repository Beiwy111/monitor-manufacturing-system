# 第三阶段执行记录

日期：2026-11-08。范围为已批准的第一版公开RAG与保守订单只读工具，不等于整个智能助手已上线。

## 改动与落点

1. `backend/assistant/rag`：独立Python3.13环境；来源校验、页内token切片、E5 ONNX CPU嵌入、Qdrant、版本发布、撤回、引用回查、FastAPI和18项测试。三篇论文原件保留，最新索引125块；PDF53页。固定模型revision，384维、4线程，不修改YOLO环境。
2. `backend/assistant/deploy`：独立Qdrant compose、知识服务启动脚本、Git忽略的本地私有配置、运行/备份指南。Dify overlay补齐沙箱共享密钥映射及Docker宿主机域名访问；未关闭SSRF。只重建Dify api/worker/ssrf_proxy，不重启MES。
3. `backend/assistant/rag/corpus`：18张项目工艺/检验知识卡、38处源码引用，均DRAFT、不公开入库；已记录现有流程与质量规则待确认项，未修改这些业务实现。
4. `backend/src/main/java/com/upc/computer/assistant/v2`：新增9个生产文件，包含E0—E5 Controller、专用Mapper/配置、会话授权、scope/query证据登记、纯数量计算。双开关默认关闭，只读SELECT，当前仅有效ADMIN。引用绑定用户/订单并复核数据；修正BOM跨日计算与指纹基准不一致问题。
5. `backend/assistant/agents/workflows/stage3-public-rag.yml`：独立7节点公共论文演示；应用818d9352-e16a-4b2e-be2a-8bd04ca7615b，已发布版本2026-11-08 08:01:19.077971。非七Agent业务流程，没有订单/库存工具；未替换原Java配置的Dify应用。

## 本次验证

| 检查 | 结果 | 范围限制 |
|---|---|---|
| 后端 `mvnw -Pquality test` | 153通过、0失败/错误/跳过 | 不代替真实MES登录和事务链验收 |
| Python pytest | 18通过 | 有Starlette httpx弃用提示及内存Qdrant索引提示，不影响结果 |
| 前端assistantStream | 5通过 | 本阶段未改前端，验证既有解析兼容 |
| 真实MySQL投影 | 14条SELECT成功、事务回滚 | 无DDL/DML；不证明复杂业务归属/性能正确 |
| 真CPU模型/Qdrant/API | 4道中文题均在top5找到预期论文，原文回查一致 | 自拟冒烟题，不是独立准确率评测 |
| API边界 | 匿名401、额外roles参数422 | 公开文献域，尚非私有MES授权 |
| Qdrant只读凭据 | 空points写请求403 | 验证读写凭据分离；未写入数据 |
| Dify→HTTP→Python→Qdrant→DeepSeek | 3次成功 | 控制台真实draft运行后发布；无MES端到端 |
| Dify引用 | 所有引用页在返回证据内，15次回查成功 | 不是自动语义蕴含证明；抽查Mura结论页数字一致 |
| 私有资产 | env、venv、模型被Git忽略 | 不将凭据写入记录 |

真实Dify问题：Mura检测方法；实际可发货库存；工厂Mura放行阈值及某订单交期。第一题引用P02页码，后两题明确业务数据不足，不编库存或承诺交期。详见stage3-dify-live.json、stage3-retrieval-evaluation.json、stage3-quality.log、stage3-delivery-readonly-db.json。

## 尚未完成，不能当作已实现

- Neo4j/GraphRAG、总协调+六业务Agent运行授权及编排、私有知识授权、MES新入口切换、本地生成模型/LoRA均属后续阶段。
- 剩余交付量只在发货归属/数量/覆盖完整时确定；缺失或歧义不当零。
- 物料有当前有效BOM估计，但完整净需求、退料、多级BOM、共享库存分配未证明时保持UNKNOWN。
- 可发货数量缺少质量、已入库及订单占用归属的完整核对，保持null；不能把总库存当可发货数量。所有成功业务envelope保持PARTIAL。
- 没有正式历史重建、资源日历、采购到货承诺或交期预测，不能根据当前计划直接承诺按期交付。
- 项目卡需要确认后才能加入私有知识域，论文只作为方法参考。

本次不提交/推送，不恢复用户删除的AGENTS.md，不整理或覆盖其他已有未提交文件。用户业务目录、旧助手和既有业务流程继续保留；仅新增模块和部署资产按上述位置落盘。
