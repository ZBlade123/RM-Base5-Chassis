# 参与开发

## 报告问题

请附：App 版本、HEX 文件名/哈希、PCB 版本、模块与舵机类型、复现步骤、实际结果、期望结果。蓝牙问题附手机写入帧数、读到字节数，以及主控是否能独立上电。

不要提交签名身份、口令、访问令牌、手机蓝牙地址或原始个人日志。

## 修改与验证

先阅读 [源码分工与环境](docs/development.md)，改动前后运行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tests/check.ps1
python tools/check-repository.py
```

修改协议时同时更新 Java、C、协议文档和互通测试；不要只靠延长超时掩盖请求/回包不匹配。新增功能应保留松手停车、急停确认、错误帧不续命和断链超时的行为。

APK 与 HEX 放在版本目录，并更新 manifest；不要提交 keil-out、DebugConfig、AXF、IDE 个人状态或签名目录。提交说明写清改了什么、跑了哪些验证、是否接过实物。
