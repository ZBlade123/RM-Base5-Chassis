# 开发、构建与验证

## 环境

当前脚本以 Windows PowerShell 5.1 为基线；测试中的管道 peer 使用 Win32 API，不声明支持 Linux 原样运行。

| 工作 | 依赖 |
| --- | --- |
| C/Java 离线测试 | GCC（MinGW/TDM-GCC）可在 PATH 找到，JDK 17 |
| Android APK | JDK 17，Android SDK platform 34，build-tools 34.0.0 |
| 裸机固件 | Keil ARM Compiler 5 / armasm / armlink / fromelf |
| GCC 固件构建 | GNU Make、CMake 3.20+、arm-none-eabi-gcc；构建三种 PCB1103 镜像 |
| 只读实机诊断 | OpenOCD、CMSIS-DAP v2；不会由普通构建自动连接 |
| Keil 工程 | MDK5、STM32F1xx DFP 2.4.0 及 ARM Compiler 5 |
| 可选 ARM 镜像仿真 | Python 3.10+ 与 [requirements-arm.txt](../tests/requirements-arm.txt) |

构建脚本会按**显式参数 → 环境变量 → PATH / 常见安装目录**查找工具，不要求读者采用作者电脑的盘符。

```powershell
$env:JAVA_HOME = 'C:\Tools\jdk-17'
$env:ANDROID_SDK_ROOT = 'C:\Tools\AndroidSdk'
$env:ARMCC_BIN = 'C:\Keil_v5\ARM\ARMCC\bin'
```

也可显式传入 `-Jdk`、`-Sdk`、`-CompilerBin` / `-Arm`。缺工具时脚本会提示缺失项，Windows 执行策略限制可使用下列单次进程参数；不必修改系统级策略。

## 常用命令

在仓库根目录运行：

```powershell
# 不接硬件也能跑
powershell -NoProfile -ExecutionPolicy Bypass -File tests/check.ps1

# 单独构建
powershell -NoProfile -ExecutionPolicy Bypass -File firmware/build.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File android/build.ps1

# 测试 + 三种接法固件 + 签名 APK + 发布目录
powershell -NoProfile -ExecutionPolicy Bypass -File tools/build-final.ps1
```

发布入口根据AndroidManifest生成 `release/8.1/`，复制APK、三份PCB1103 HEX（H1H3总线、H4总线、PWM）、使用说明，并生成SHA-256清单。顶层 `release/*.apk` 和车载HEX是生成副本，Git忽略。不要手动改APK文件名而不更新清单。

## Android 签名

签名身份在当前用户的 `%LOCALAPPDATA%/RMBaseStandalone/signing`，不在仓库。第一次自行构建时会生成你自己的身份；请自行备份，不要提交或公开。

不同签名的 APK 无法直接覆盖已经安装的官方包。需要延续升级时保留自己的密钥；新安装或卸载后再安装也能使用，但不要索取或复制作者私钥。

APK 的身份、标签、横屏配置见 [AndroidManifest.xml](../android/AndroidManifest.xml)。源码入口：

- `Desk.java`：界面、权限、模式开关、生命周期。
- `JoystickView.java` / `GimbalPad.java`：多指手势、回中、触控取消。
- `ControlMath.java`：死区、PWM 上限、坐标换算。
- `Link.java` / `ReplyInput.java` / `Wire.java`：单请求收发、解析、会话匹配、CRC。

## 固件

源码阅读与烧录文件见 [固件导读](../firmware/README.md)。`app.c` 是主程序和非阻塞调度；`base.c`、`car.c`、`gimbal.c`、`shooter.c` 是芯片无关逻辑；`board.c`、`carhw.c` 访问寄存器。构建脚本按板型和 `GIMBAL_MODE` 生成匹配镜像，给已有 Keil 驾驶工程补上缺少的 `app.c`，保留已有工程与下载器设置。

Keil工程的源文件包含在仓库，AXF/对象缓存不包含；第一次必须先Build。默认PCB1103工程输出 `Base5-Car-PCB1103-H1H3`，使用 `GIMBAL_H1H3=1` 并编入 `gimbal_bus.c`；PWM工程输出 `Base5-Car-PCB1103-PWM`。构建脚本另外保留原H4/PB10镜像。所有工具使用启动文件和链接脚本中的0x08000000 Flash起点。

根目录只保留当前 H1/H3 工程，默认运行 `firmware/project.ps1` 不再创建 PWM、旧板、诊断工程或 `.uvoptx`。需要其他板型工程时加 `-AlternativeProfiles`，需要诊断入口时加 `-Diagnostics`，需要默认下载器调试选项时加 `-DebugOptions`；这些可选生成文件不提交。既有历史源码与发布 HEX 保留，工程清理不改变 APK、EXE、HEX 或板上程序。

GNU 工具链使用根目录 `Makefile`、`CMakeLists.txt` 和 `cmake/arm-none-eabi.cmake`，启动及内存布局为 `firmware/startup_gcc.s`、`firmware/stm32f103c8.ld`。工具加入 PATH 后运行 `make`；产物在 `build/arm-gcc/`，可执行 `python tests/hex_vehicle.py build/arm-gcc`。运行 `make inspect` 则通过 OpenOCD 读取寄存器，不暂停、复位或刷写设备。详见 [固件构建入口](../firmware/README.md)。

## 测试怎么读

| 测试 | 检查内容 |
| --- | --- |
| Interop / ReplyInputTest | 真实 Java/C 帧互通、CRC、错误会话、分片和 EOF |
| registers / car_registers | 三种轮位映射、换向、两种舵机、非阻塞总线队列 |
| gimbal_bus_registers | 从实际DMA字解码H1/H3独立串口、帧顺序、目标合并、引脚隔离与DMA错误/超时 |
| app_loop | 真实主循环调度、串口错误、回包拥塞、半帧超时、掉线、看门狗与硬件故障 |
| project-settings | 从空目录生成工程、旧板型驱动互斥、重复生成及迁移保留设置 |
| car_test / vehicle_regressions | 路由、超时、急停、限位、忙时拒绝、残留运动清零 |
| MainStopTest / LateAimStopTest | 迟到回包不能伪造急停确认或重放旧云台目标 |
| VehicleLinkTest | 连续空闲刷新、操作、错误固件拒绝、丢回包安全恢复、迟到回包、主控复位、持续故障上限与旧接法查询兼容 |
| TransportReopenTest / desktop/tests/DesktopTests | 原通道卡死后的有限次重建、重新核验、锁定、不重放旧操作、取消和打开期限；区分本轮握手字节与历史累计 |
| desktop/tests/BluetoothTransportTests | 原生 RFCOMM 地址布局、TCP 回环中的短读/完整写入/EOF/等待期限/释放；回环不访问实物蓝牙 |
| ControlMathTest / AnalogLinkTest | 摇杆、输出上限、保持、松手、速度变化和重解锁 |
| ContinuousAxisTest | 慢链路下不断变化的运动及云台两轴不互相饿死 |
| archive/chassis-5.2 | 保留原始纯底盘协议及旧 App 回归 |

测试替身在 `tests/stubs/android/`，只供主机 javac 使用，不编入正式 APK。

可选的发布 HEX 指令仿真：

```powershell
python -m pip install -r tests/requirements-arm.txt
python tests/hex_vehicle.py release/8.1
python tools/check-repository.py
```

最后一条仅使用 Python 标准库，检查当前文档链接、发布哈希、HEX 校验、工程源路径和明显不应入库的文件。仿真不连接设备，不能替代电源、实际行程和动作次数的实物验收。

## 诊断工具

`bluetooth-check/build.ps1` 独立构建诊断 APK 与 HEX；诊断不是驾驶固件。 `tools/base_frame.ps1 -Dry` 仅输出串口帧。代码没有后台自动刷写步骤，普通构建不会连接小车。

## Windows 电脑版

源码与 WinForms 项目在 [desktop/](../desktop/README.md)。需要 .NET Framework 4.8；构建脚本调用 Windows Framework C# 编译器，不安装 NuGet，不访问网络。Visual Studio 打开 `desktop/RmControl.csproj` 另需对应的 .NET 4.8 developer targeting pack。

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File desktop/tests/check.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File desktop/build.ps1
```

测试使用 GCC 编译同一套真实 C 状态机，硬件输出为空实现，不连接实车。构建输出在 `desktop/release/8.1/`，包含 EXE、说明和 SHA-256 清单；`desktop/bin/`、`obj/`、PDB 和用户 IDE 配置不提交。正式 EXE 无商业代码签名，不把哈希当成发行人证书。
