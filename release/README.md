# 发布文件

当前推荐 [8.1](8.1/)。

- [RM控制手机版.apk](8.1/RM控制手机版.apk)：横屏摇杆与滑动云台。
- [总线舵机 HEX](8.1/Base5-Car-PCB1103.hex) 或 [PWM 舵机 HEX](8.1/Base5-Car-PCB1103-PWM.hex)：按舵机接法二选一，均对应 PCB1103。
- [manifest.json](8.1/manifest.json)：大小、版本、SHA-256。
- [回显 HEX](Base5-Echo.hex)：诊断用，不是驾驶固件。

8.1 与 8.0 车载固件字节兼容，已有匹配固件可只升级 App。历史包在 [archive](../archive/README.md)。

构建脚本还会在本目录顶层生成未版本化副本，这些是本机输出且不提交。公开下载以版本号目录为准。
