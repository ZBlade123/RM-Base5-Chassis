# 工具

| 脚本 | 用途 |
| --- | --- |
| build-final.ps1 | 全部测试、ARM 固件、签名 APK、版本发布目录及哈希清单 |
| BuildPaths.ps1 | 共用工具路径发现；可用 JAVA_HOME、ANDROID_SDK_ROOT、ARMCC_BIN 覆盖 |
| check-repository.py | 仅标准库，检查目录重组后的链接、Keil 源路径、发布哈希和 HEX |
| base_frame.ps1 | 电脑串口发帧；-Dry 只打印，-List 列出端口 |
| gh_push.ps1 | 只推送已经提交的分支；不自动暂存或提交，不保存凭据 |

构建环境和参数见 [开发文档](../docs/development.md)。GitHub 上传使用普通 git / Credential Manager 或 SSH，不依赖作者电脑的 hosts、IP 隧道或后台服务。
