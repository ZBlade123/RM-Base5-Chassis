# RM 底盘 5.2

本目录现为历史纯底盘备份。当前含舵机、云台和水弹机构的使用说明见 [8.1 文档](../../docs/README.md)，文件在 `../../release/8.1/`。以下是旧纯底盘版本的配对关系。

本目录收录 `RM底盘版本` 中的 Android 源码、底盘固件、Keil 工程、调试配置、发布文件和测试。以下配对适用于 PCB1103。

| 用途 | 手机 App | 主控固件 | 正常提示 |
| --- | --- | --- | --- |
| 四轮底盘（历史 5.1） | [RM 底盘 V5，版本 5.1](release/RM-Base-V5.apk) | [Base5-PCB1103.hex](release/Base5-PCB1103.hex) | 主控已确认 · 停车锁定 |
| 四轮底盘（备用） | [RM 底盘 5.2](release/RM-Base-V5.2.apk) | [Base5-PCB1103.hex](release/Base5-PCB1103.hex) | 主控已确认 · 停车锁定 |
| 独立蓝牙自检 | [PCB1103 蓝牙自检](../../bluetooth-check/dist/PCB1103-LinkCheck.apk) | [PCB1103-LinkCheck.hex](../../bluetooth-check/dist/PCB1103-LinkCheck.hex) | 本次双向握手通过 |

历史 5.1 APK 是本目录 `release/RM-Base-V5.apk` 原件，包名 `org.rmbase.standalone`，版本 5.1（构建号 6）。它和仓库根目录 `release/RM-Base-V5.apk` 的 车载版同名、同包名，不能按图标名称区分。请在 Android 应用详情里核对版本。若手机上已经装了 7.0 且系统拒绝降级，可先卸载 7.0，再安装本目录的 5.1。

5.1 和 5.2 的握手请求和回包各为 18 字节。连接成功后，手机在停车锁定状态下约每 90 毫秒刷新一次。接到自检固件时，手机会收到主控每半秒发出的 4 字节自检消息，然后报告「未匹配本次底盘握手」。5.1 显示「主控应答超时，已锁定」时，表示手机等回包超时并已停发，不代表主控回传了锁定确认。

PCB1103 工程入口是 [RM-Base-V5-PCB1103.uvprojx](RM-Base-V5-PCB1103.uvprojx)。首次从源码使用 Keil 时先 Build，以生成该工程自己的 `keil-out`。另外两份带 `RR-PB10`、`RR-PA15` 的固件对应旧板布局。早期 App 保存在 `android/`，5.2 的源码和急停测试在 `android-5.2/`。5.2 只包含底盘功能，已有云台模块位于 RM-Base5 主工程。

## 复查

在 RM-Base5 项目根目录运行以下命令，检查底盘握手、坏帧、超时、三种板型，以及手机急停回包的先后顺序。

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\check-chassis52.ps1
```
