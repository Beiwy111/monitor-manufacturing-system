# 人脸服务

- `compreface/`：CompreFace 身份检测与比对，沿用原项目名、数据库卷和服务密钥。
- `face-antispoof/`：独立本地活体检测，沿用原模型与 `.runtime/api-key.txt`。
- MES 接入、迁移和验证脚本仍在 `../backend/deploy/compreface/`。
- 完整接入说明见 [MES 人脸登录](../backend/docs/face-auth/README.md)。

从项目根目录启动：

```powershell
.\face\face-antispoof\start.ps1
.\face\compreface\Start-CompreFace.ps1
```

具体参数和已有部署的复用规则以两个组件各自 README 为准。
