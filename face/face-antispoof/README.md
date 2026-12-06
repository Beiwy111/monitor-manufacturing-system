# 本地人脸防翻拍服务

本服务在 CPU 上执行小视科技 Silent-Face-Anti-Spoofing 的两套开源 MiniFASNet 权重。
Java 后端负责认证、检测单张人脸、提供原图坐标，以及最终登录判断；浏览器不能提交“活体通过”结果。
服务不保存、不打印请求中的照片、Base64 或人脸框，不提供 CORS，不连接外部推理 API。

## 来源与适用范围

- 上游：[minivision-ai/Silent-Face-Anti-Spoofing](https://github.com/minivision-ai/Silent-Face-Anti-Spoofing)。
- 固定提交：`b6d5f04ad78778917853b25c778acef6d5626d15`。
- 协议：Apache-2.0，完整协议在 `vendor/LICENSE`，文件来源和 SHA-256 在 `PROVENANCE.json`。
- 两个模型文件合计约 3.54 MiB，版本 `sfaf-b6d5f04ad787-v1`。
- `vendor/MiniFASNet.py` 和 `vendor/generate_patches.py` 保留上游代码及署名；不引入上游训练脚本、检测器或旧的无限制 pickle 加载逻辑。
- 加载前校验 SHA-256，使用 `torch.load(..., weights_only=True, map_location="cpu")`，启动时对两个模型真实预热。

上游明确指出 RGB 静默活体受摄像头及使用场景影响，并要求真实摄像头采集、完整人脸和较小姿态角。
该服务不是经独立评测认证的防伪方案；不能保证抵御所有打印、屏幕重放、面具、视频注入或深度伪造。
必须针对实际摄像头、光线、打印纸和显示屏验证误拒率/误受率，再决定生产阈值。

## 安装与启动（PowerShell）

建议独立 Python 3.13 虚拟环境，避免本机多个 OpenCV 包互相覆盖：

```powershell
cd D:\soft\idea\computer\face\face-antispoof
D:\Python\python.exe -m venv .venv
.\.venv\Scripts\python.exe -m pip install torch==2.13.0 --index-url https://download.pytorch.org/whl/cpu
.\.venv\Scripts\python.exe -m pip install -r requirements-dev.txt
.\start.ps1
```

现有已安装依赖的解释器可直接使用：

```powershell
.\start.ps1 -PythonExe D:\Python\python.exe
```

脚本隐藏启动窗口，仅监听 `127.0.0.1:8011`，生成或复用 `.runtime/api-key.txt`，不打印密钥。
新生成的密钥为 48 字节安全随机数的 Base64，Windows ACL 限制为当前账户读取。
`.runtime/` 已被本目录 `.gitignore` 排除；请勿把密钥写入跟踪的配置文件或浏览器。
可用 `-KeyFile` 指向现有密钥文件。已有服务占用端口时脚本停止，不杀死未知进程。
进程 ID 在 `.runtime/pid.txt`，启动诊断在 `.runtime/stderr.log`。

Java 后端通过环境变量读取同一个密钥（只赋值，不输出）：

```powershell
$env:FACE_AUTH_LIVENESS_API_KEY = [IO.File]::ReadAllText('D:\soft\idea\computer\face\face-antispoof\.runtime\api-key.txt').Trim()
```

`run.py` 通过 `FACE_PAD_API_KEY_FILE` 读取密钥；也支持直接设置 `FACE_PAD_API_KEY`。
密钥至少 32 个 ASCII 可见字符（0x21–0x7e，不含空格或控制字符）。
生产部署应将 Java 后端和此服务置于同一受控主机/网络命名空间；不要把 8011 代理到公网。

## HTTP 契约

`GET /health` 和 `POST /check` 均要求 `X-API-Key`。无密钥或不匹配返回 401。
健康检查只有在加载、校验、预热两个模型后才返回 `200 {"ready":true,"modelVersion":"sfaf-b6d5f04ad787-v1"}`。

`POST /check` 要求 `Content-Type: application/json`：

```json
{"image":"纯JPEG的Base64，不包含data:前缀","box":{"x":178,"y":136,"width":224,"height":226}}
```

`box` 为后端可信人脸检测结果，坐标相对完整 JPEG 的编码像素，不应用 EXIF 方向转换。
坐标必须为整数，尺寸为正数，范围完全位于图片内。JSON 拒绝多余字段。
图片尺寸各为 240–2048 像素，总像素不超过 4,000,000；JPEG 字节不超过 3 MiB。
HTTP 完整请求（含 JSON 包装）不超过 4 MiB，因此接近 3 MiB 的 JPEG 可能先触发完整请求限制。
接收请求体最多 5 秒；只允许一个请求处理图片/推理，繁忙立即 503；请求错误不回显输入。

返回示例：

```json
{"modelVersion":"sfaf-b6d5f04ad787-v1","liveScore":0.99508527,"modelScores":[0.99279779,0.99737275],"label":"live"}
```

模型输入严格沿用上游：2.7 / 4.0 扩边、边界平移、80×80 双线性缩放、OpenCV BGR、CHW float32、0–255 **不除以 255**。
`modelScores` 顺序为 MiniFASNetV2（2.7 倍）和 MiniFASNetV1SE（4 倍），数值是各模型 softmax 类别 1 的概率。
`liveScore` 是两者算术平均；`label` 是平均三分类概率的 argmax，类别 1 表示 live，0/2 表示 spoof。
`label` 保留上游分类含义，不等于系统授权通过。
后端默认应要求 `label==live`、两个分数均至少 0.90、平均值一致且版本正确；0.90 是保守初始策略，并非校准后的质量承诺。
任何服务不可用、超时、非法响应、检测失败都应拒绝刷脸认证，同时保留密码入口。

## 验证

```powershell
cd D:\soft\idea\computer\face\face-antispoof
D:\Python\python.exe -m pytest -q
```

测试覆盖真实权重加载及校验、推理、鉴权、输入格式/范围、请求上限、繁忙拒绝，以及官方公开样例。
样例为上游 `images/sample/` 的三张图片；固定测试框人工抄录自上游对应的 `_result.jpg` 标注。
上游样例均带 EXIF=6，HTTP 测试在内存中按显示方向解码并重新编码成无 EXIF 的 JPEG，模拟浏览器 canvas 帧；原始公开样例文件保持不变。
这些公开样例只用于计算回归，不作为任何用户身份绑定材料，也不证明真实摄像头的防伪性能。

2026-11-28，本机 CPython 3.13、PyTorch 2.13.0+cpu、OpenCV headless 5.0.0、双线程，对上游样例按显示方向解码后直接调用模型的结果（HTTP 重新编码会有微小差异）：

| 官方样例 | 双模型 live 分数 | 平均 live 分数 | 分类 / 0.90 双阈值 |
|---|---|---|---|
| image_F1.jpg（纸张照片） | 0.001431 / 0.136680 | 0.069055 | spoof / 拒绝 |
| image_F2.jpg（屏幕翻拍） | 0.000998 / 0.409075 | 0.205037 | spoof / 拒绝 |
| image_T1.jpg（上游真实样例） | 0.992798 / 0.997373 | 0.995085 | live / 通过 |
