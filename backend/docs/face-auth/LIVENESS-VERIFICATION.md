# 人脸登录防翻拍接入与验证

验证日期：2026-11-28。范围为人脸登录，保留原有 CompreFace 身份比对、绿色跟随框、密码登录和管理权限。

## 方案与来源

CompreFace 当前官方服务/插件清单不包含内置活体分类器；官方讨论中的关键点方案也不提供现成防翻拍认证。因此接入独立本地 CPU 服务，使用 Silent-Face-Anti-Spoofing 的双 MiniFASNet 模型。

- [CompreFace 服务与插件](https://github.com/exadel-inc/CompreFace/blob/master/docs/Face-services-and-plugins.md)
- [维护者关于活体检测的讨论](https://github.com/exadel-inc/CompreFace/issues/802)
- [Silent-Face-Anti-Spoofing](https://github.com/minivision-ai/Silent-Face-Anti-Spoofing)，Apache-2.0
- 固定提交 `b6d5f04ad78778917853b25c778acef6d5626d15`，模型版本 `sfaf-b6d5f04ad787-v1`。
- 完整许可、上游文件路径与 SHA-256 保存在 `face/face-antispoof/vendor/LICENSE` 和 `face/face-antispoof/PROVENANCE.json`。

## 实际登录流程

1. 保留账号状态检查、用户授权、一次性 challenge 和失败限流。
2. 后端解析本次提交图像，CompreFace 检测单张人脸并检查画质。
3. 将同一张标准化 JPEG 和服务端获得的人脸框发送给本地 PAD。
4. 两个模型 live 分数均须达到配置阈值（本地 0.90），分类、平均值和固定模型版本也必须合法。
5. 通过后才进行原有身份匹配、绑定版本复核和 JWT 签发。

客户端预览成功、绿色框、扫描动画或自行附加的 passed/box 字段都不能替代后端检查。PAD 不可用、超时、密钥不符、响应超限或格式错误均拒绝刷脸登录。健康探测不排队，成功缓存 3 秒、失败缓存 1 秒；每次登录仍独立检查实际图像。

Java 到本地 Uvicorn 固定 HTTP/1.1：真实联调发现默认 h2c 升级会导致请求兼容问题，已修正并增加无 Upgrade/HTTP2-Settings 的契约断言。

新服务只监听 `127.0.0.1:8011`，健康与推理接口均要求随机密钥。不写入图像、Base64 或特征向量到日志/存储；模型校验后采用 `weights_only=True` 加载。未改变 CompreFace 的既有留存配置。管理中心录入及匹配测试仍是原有诊断流程，不表示通过登录活体检查。

## 验证结果

- 模型服务：25 项测试通过，包括真实权重推理、鉴权、输入边界、模型校验与公开样例。
- 后端：完整人脸回归 73 项执行通过（29 认证 + 40 管理，其中管理继承认证用例 + 4 schema）；HTTP/1.1 修正后另外复测认证 29 项，全部通过。
- 前端：20 项登录交互、6 项手动摄像头、14 项管理用例均通过。完整运行初次有一项测试在视频元数据就绪前点击拍摄；测试辅助流程改为等待真实 videoWidth 后，失败用例和全部 14 项管理回归通过。生产摄像头跟随代码未修改。
- 前端构建通过。桌面 1280×800、1366×768 无弹窗主体滚动；390×844 无横向溢出。实际接口读取显示 `livenessAvailable=true`、`livenessRequired=true`、`loginAllowed=true`、授权版本 v5。
- 复查修正了阻塞健康探测和模型版本未固定两处问题；复核无新增阻断项。

### 使用真实服务的公开样例检查

上游公开样例先按 EXIF 方向转换，再生成类似浏览器的 JPEG90；通过实际 `FaceImageQuality.decode` 二次编码，调用真实 CompreFace 检测/画质检查，再由正式 `FaceLivenessClient` 调用真实 PAD。以下检查不涉及任何 MES 用户的录入、登录或绑定修改。

| 上游样例 | 真实组合调用结果 |
| --- | --- |
| image_F1.jpg，打印照片 | LIVENESS_REJECTED |
| image_F2.jpg，屏幕翻拍 | LIVENESS_REJECTED |
| image_T1.jpg，真人采集 | PASSED |

运行证据：`tmp/face-pad-live/real-adapter-smoke.json`、`java-normalization-smoke.json`、`capabilities.json`、`ui/result.json`。页面截图：`tmp/face-pad-live/ui/desktop.png`、`desktop-1366.png`、`mobile.png`、`privacy.png`。

## 本地运行

本地 PAD 和现有 MES 后端已启动，后端使用测试通过的 face 包，原启动参数、数据库、Redis、识别 Key 和绑定范围均保持原值。

新密钥保存在已忽略的 `face/face-antispoof/.runtime/api-key.txt`；现有已忽略的 `backend/deploy/compreface/mes-face.local.yaml` 增加本地 PAD 配置，后续原后端启动方式仍能读取。没有将密钥放入前端或跟踪配置。

PAD 停止后，先运行 `face/face-antispoof/start.ps1 -PythonExe D:/Python/python.exe`；其他环境参见 `face/face-antispoof/README.md` 和 `backend/deploy/compreface/FACE-LIVENESS.md`。PAD 未就绪时使用密码登录，不能通过关闭前端提示绕过。

## 能力边界与摄像头验收

公开样例证明集成和计算回归正确，不能作为识别率、误受率或认证资质证明。0.90 是保守初始阈值，尚未针对用户的摄像头和光照标定。

RGB 静默防伪不能保证拦截所有高质量打印、屏幕、视频、面具、深度伪造或摄像头注入。一次性 challenge 不能证明浏览器提交的像素一定来自刚刚拍摄的物理真人。保留 demoOnly、安全局限说明、密码备用及原有敏感操作的二次身份验证。

仍需在实际设备上测试本人、打印照片、手机显示照片、视频重放，并覆盖不同光照/距离，分别记录误拒和误受情况。此轮没有访问用户真实摄像头，也没有更改任何用户的人脸绑定；不能宣称已完成这些实物验收。
