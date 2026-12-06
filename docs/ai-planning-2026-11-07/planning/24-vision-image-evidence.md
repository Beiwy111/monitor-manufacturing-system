# YOLO图片证据实施方案与进度

用户已要求实现原图、标注图保存和聊天查看，沿用现有旁路归档、登录及只读助手架构，不新增业务表或改变检测放行。Ruling：直接实施已授权功能，保留当前工作区及已有未提交改动，不额外建立项目或提交代码。

## 设计

选择本地私有目录（现有assistant/data/vision-evidence）保存图片，成本最低且与已有记录同址；对象存储留待跨机器部署需要时再引入；不把base64塞进业务数据库、Dify上下文或聊天历史。

检测继续发送压缩后的file，另可携带originalFile保存用户原始JPEG/PNG，保留旧调用。实际推理输入、原图和模型返回resultImage分开保存和标识；不重新推理补造标注，不将压缩图叫原始上传文件。原图不支持、超限或标注缺失明确给出状态，旁路失败不改变检测结论。检验单、批次、工单和物料由服务端检验记录绑定，不接受用户提供batchNo。

归档schemaVersion=2，兼容旧1；增加inspectionNo/batchNo/workOrderId/materialId/bindingSource及images。images的original/input/annotated条目包含status、mimeType、sha256、byteSize、width、height、source，AVAILABLE仅用于实际保存并可读取的文件；其他MISSING/INVALID明确原因。不向外输出磁盘路径。图像字节按recordId与固定variant存放；manifest最后提交。校验JPEG/PNG实际解码、尺寸/字节上限、hash与安全路径；设置有限存储预算，满时明确提示，不自动删除原证据。

读图接口：GET /quality/vision/evidence/{inspectionId}/{recordId}/{variant}。沿用当前MES会话及实时QC/ADMIN角色鉴权，检查检验单存在与归档归属，variant固定original/input/annotated；无公开静态映射，不接受任意路径/URL。响应image/jpeg或image/png，no-store、nosniff。聊天ADMIN沿用当前权限，点击时带Bearer获取blob，不把token放URL；对象URL关闭/卸载时释放。

质量/售后仍通过Q1和既有交接取得图片元数据，图像内容不自动发给DeepSeek。图像证据进入业务指纹复核，图片缺失/改变可显式说明。前端原图/标注图并列预览、可放大，展示检验单/批次/时间/模拟标志；历史无图记录继续兼容，DATA_CHANGED不能展示旧图片。

## 实施与验证

- [x] A 后端归档schema2、文件读写/配额/兼容、质量证据传递及测试。
- [x] B 原检测接口optional originalFile、服务端绑定与鉴权读图接口及测试。
- [x] C 上传原图与聊天图片查看、鉴权blob/释放/历史兼容测试。
- [x] D 隔离Java构建与测试、前端测试/构建、质量及售后Dify回归、图片链路验证（真实绑定在临时目录测试；生产仅不绑定检测）。

分工按subagent-driven-development实施，父任务负责B与集成。构建仅使用assistant/rag/data下隔离输出，不能覆盖运行中backend/target，也不能覆盖运行中独立助手classes。单测使用临时目录，不向真实业务检验单插入测试图。主后端需要重启时完成可审查代码和测试后通知用户；Dify与其他业务保持原样。新增配置仅为可选目录/存储预算，复用现有密钥。

## 完成记录（2026-11-09）

- Java助手套件236项：230通过、6跳过、0失败/错误。其中新归档14项含1项Windows无符号链接权限跳过，新HTTP访问4项全通过。隔离目录为`assistant/rag/data/vision-image-access-build`。
- 前端全量Node测试57项通过，Vite构建成功（已有依赖注释/重复导入/大包警告）；Dify编排测试20项通过。静态审查未发现P1/P2。
- 图片归档覆盖三张不同内容/尺寸的JPEG/PNG、真实字节校验、哈希篡改、部分缺图、旧schema、坏格式、截断、尺寸/10MiB上限、并发配额、图片删除/mtime变化指纹；接口测试使用临时目录及模拟检验身份，未写真实业务记录。
- 浏览器独立测试页使用显式模拟记录验证原图1024×600/标注512×300并排加载、Bearer鉴权请求、放大和DATA_CHANGED关闭弹窗，无JS错误；测试页关闭，不写聊天历史或业务记录。
- 用户重启主后端后已确认新读图路由加载：错误variant返回400、匿名返回401、已登录不存在图片返回404。带originalFile但无inspectionId的实际YOLO检测返回有效推理和resultImage、归档UNBOUND；未绑定真实检验单。
- 独立运行时更新为已测试classes，原MES输出未被本轮隔离构建覆盖。QUALITY/AFTERSALES提示词增加图片元数据和“未读取像素”边界，两应用各10节点已发布。实际订单100售后回归成功，执行QUALITY→AFTERSALES；历史无图仍明确缺失。
- 默认2GiB预算、每图10MiB/40MP，满额不自动删除；无需新增密钥或租GPU。跨机器需同步归档目录并另行规划存储与备份。配置/使用说明见`backend/assistant/deploy/WORKBENCH-SETUP.md`。
