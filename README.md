# RM-Base5-Chassis · RM控制手机版 8.1

STM32F103C8T6 四轮麦克纳姆底盘与 Android 蓝牙遥控工程，包含双轴舵机云台和水弹机构的有限次触发。固件使用寄存器与裸机状态机；App 使用 Android 原生控件，无 Gradle、AndroidX 或网络依赖。

**当前入口：** [手机版 8.1](release/8.1/) · [电脑版 8.1](desktop/README.md) · [快速开始](docs/getting-started.md) · [接线](docs/hardware.md) · [开发与测试](docs/development.md) · [完整文档](docs/README.md)

**想查看代码：** 从 [代码导读](代码导读.md) 按功能查找；[烧录固件](firmware/README.md) 已分开主循环、硬件驱动、底盘、云台和发射模块，电脑版也已拆成 [五个职责模块](desktop/src/README.md)。

## 先下载什么

| 文件 | 用途 |
| --- | --- |
| [RM控制手机版.apk](release/8.1/RM控制手机版.apk) | Android 6.0 及以上，横屏摇杆、滑动云台、模式切换、按钮触发、0–100% 输出上限 |
| [RM控制电脑版.exe](desktop/release/8.1/RM控制电脑版.exe) | Windows 10/11 + .NET Framework 4.8，WASD/QE、鼠标云台、左键触发、滚轮调速 |
| [Base5-Car-PCB1103-H1H3.hex](release/8.1/Base5-Car-PCB1103-H1H3.hex) | **PCB1103 + ZX20S总线舵机**，底部左右轴H1，上部俯仰轴H3，两颗无须改ID |
| [Base5-Car-PCB1103.hex](release/8.1/Base5-Car-PCB1103.hex) | 保留的 **H4/PB10总线舵机**版本，使用ID 1/2 |
| [Base5-Car-PCB1103-PWM.hex](release/8.1/Base5-Car-PCB1103-PWM.hex) | **PCB1103 + 普通三线PWM舵机**，按舵机类型与接法选择 |
| [manifest.json](release/8.1/manifest.json) | 版本、文件大小及 SHA-256，用于核对下载文件 |

当前 App 包名为 `org.rmbase.standalone`，版本 **8.1 / 构建号 17**，桌面名称 **RM控制手机版**；电脑版文件版本 **8.1.0.5**。旧车载版 8.0 协议仍兼容，准确回读舵机接法需要新版配套 HEX。不要把当前 App 与纯底盘、自检或回显固件混用。

**这版修了什么：** 手机摇杆增加正方向吸附；两端短暂失去应答后清除旧操作、重新握手并保持锁定，不自动恢复行驶；新增舵机接法回读。H1/H3 总线舵机必须选无 `PWM` 后缀的 H1H3 专用 HEX，PWM 版的 H3 不输出。

当前构建修复首次 12 秒核验超时误杀恢复握手，并在原通道恢复失败后最多重建一次蓝牙连接，重新核验后保持锁定；每次打开通道限时 12 秒。握手报错使用本轮收到的字节数，累计回包不再冒充本轮数据。此项只需更新客户端；若堵轮时主控或模块持续掉电，仍需解决供电问题，程序没有轮速或电流反馈可用于检测堵转。

电脑版 8.1.0.5 在选择蓝牙出站 COM 后直接使用对应配对设备的原生 RFCOMM 通道，绕过虚拟 COM 打开超时；普通串口保持原传输方式。手机本来使用 RFCOMM，本项不修改 APK 或车载固件。

**当前验证状态：** 原生蓝牙在锁定状态、解锁但四轮零输出状态下均完成连续 65 秒实机通信；**电机或舵机实际工作后的断联尚未验证解决**，首次连接也曾出现偶发未应答。PCB 的电机、云台和蓝牙共用 5V，尚无负载下电压或干扰测量，不能把供电波动认定为已确认原因。见 [供电与掉线说明](docs/hardware.md#负载与蓝牙掉线)。

**操作适配：** [硬件说明](docs/hardware.md) 记录的本车轮位（左前 U24、右前 U26、左后 U25、右后 U27）现已映射到 PCB1103 固件。手机右滑和电脑鼠标右移的 Yaw 输入同步反向以匹配当前云台安装；Pitch 不变。纯后退仍为开环等幅 PWM，不声称能自动消除机械或供电造成的偏航。

电脑版与手机版共用同一套主控固件。Windows 端先配对小车、选蓝牙出站 COM，再进入键鼠操控；也可勾选“本地演示”练习，不连接硬件。操作和隐私说明见 [电脑版指南](desktop/README.md)。同一模块不要同时连接手机和电脑。

## 第一次使用

1. 确认板型和舵机接法，按 [硬件说明](docs/hardware.md) 接线，选择对应 HEX。
2. 烧录后让主控独立上电运行，`BOOT0=0`；首次检查时保持动力机构断开。
3. 安卓系统中配对小车蓝牙模块，安装 APK，打开 App 选择小车模块。
4. 等到主控及车载功能确认，再手动解锁。摇杆松手停车，右上急停锁定；轮速滑条调的是**开环输出比例，不是实测 rpm**。

经典蓝牙 SPP 不支持本项目的 iPhone 连接方式。蓝牙只是“连上”不代表主控握手通过；遇到问题先看 [蓝牙排查](docs/蓝牙排查操作步骤.md)。

## 仓库怎么读

```text
android/             当前 Android App 源码及打包脚本
desktop/             Windows 电脑版源码、测试、构建与版本化 EXE
firmware/            当前底盘、云台、机构、板级驱动和 Keil 工程生成器
cmake/               ARM GCC 交叉编译配置；根目录 Makefile / CMakeLists.txt 为构建入口
openocd/             CMSIS-DAP v2 配置与只读四轮寄存器检查
tests/               C/Java 互通、时序、寄存器、摇杆与 ARM 镜像仿真
  stubs/             主机测试用 Android 接口替身，不进入 APK
tools/               构建入口、工具路径发现、串口发帧工具
docs/                当前用户与开发文档
  archive/           旧版说明与实现记录，不能作为当前接线依据
release/
  8.1/               当前可安装APK、三种接法HEX、使用说明与哈希清单
bluetooth-check/     独立蓝牙诊断程序及配套 APK/HEX
archive/
  chassis-5.2/       原始 5.1/5.2 纯底盘源码、发布文件和回归
  releases/8.0/      8.0 竖屏版发布快照
RM-Base-V5-PCB1103.uvprojx  根目录唯一 Keil 入口，H1/H3 总线版
```

根目录构建缓存、AXF/对象文件、IDE 个人状态和签名身份不入库。开发脚本会在 `release/` 顶层生成临时发布副本，读者下载只看带版本号的 `release/8.1/`。

根目录只保留正在使用的 H1/H3 总线版 Keil 工程。PWM、旧板和 Echo/LinkCheck 工程需要时按参数生成；个人 `.uvoptx/.uvguix.*`、汇编清单和日志不用提交，命令见 [固件导读](firmware/README.md)。

## 源码入口

| 想了解什么 | 从这里开始 |
| --- | --- |
| 主控如何启动、收发与调度 | [firmware/app.c](firmware/app.c) |
| 硬件初始化、电机 PWM 与 UART | [firmware/board.c](firmware/board.c) |
| 会话、序号、CRC、底盘混控 | [firmware/base.c](firmware/base.c) |
| 云台、机构、功能核验的路由 | [firmware/car.c](firmware/car.c) |
| 舵机驱动和双模式引脚 | [firmware/carhw.c](firmware/carhw.c)、[gimbal.c](firmware/gimbal.c) |
| 有限次触发时序 | [firmware/shooter.c](firmware/shooter.c) |
| 手机界面、摇杆、云台滑动 | [Desk.java](android/src/org/rmbase/standalone/Desk.java)、[JoystickView.java](android/src/org/rmbase/standalone/JoystickView.java)、[GimbalPad.java](android/src/org/rmbase/standalone/GimbalPad.java) |
| 蓝牙握手与单请求收发 | [Link.java](android/src/org/rmbase/standalone/Link.java)、[ReplyInput.java](android/src/org/rmbase/standalone/ReplyInput.java) |
| 输出上限和坐标变换 | [ControlMath.java](android/src/org/rmbase/standalone/ControlMath.java) |

```mermaid
flowchart LR
    UI[Android 摇杆与按钮] --> Link[单个在途请求]
    Link <-->|经典蓝牙 SPP / 18 字节帧| Board[USART1 / board.c]
    Board --> App[主循环 app.c]
    App --> Base[底盘状态与混控]
    App --> Car[云台及机构状态机]
    Base --> Wheels[四路 PWM]
    Car --> Servos[双轴舵机]
    Car --> Trigger[有限次输出]
```

## 构建与测试

Windows PowerShell，准备 JDK 17、GCC；构建 APK 另需 Android SDK 34/build-tools 34.0.0，构建固件另需 Keil ARM Compiler 5。参数与环境变量详见 [开发说明](docs/development.md)。

```powershell
# 仅运行测试，不连接设备
powershell -NoProfile -ExecutionPolicy Bypass -File tests/check.ps1

# 测试、构建固件、签名 APK、生成 release/8.1
powershell -NoProfile -ExecutionPolicy Bypass -File tools/build-final.ps1

# 电脑版独立测试、构建与打包，不改手机版或刷写硬件
powershell -NoProfile -ExecutionPolicy Bypass -File desktop/build.ps1
```

用 Keil 时打开 [RM-Base-V5-PCB1103.uvprojx](RM-Base-V5-PCB1103.uvprojx)，先 Build；构建输出放在 `keil-out/`，本目录不随仓库提供。PWM/旧板工程已从根目录移除，如需使用可按 [固件导读](firmware/README.md) 显式生成。

也支持 **Makefile + CMake + ARM GCC**：工具加入 PATH 后运行 `make`，三个版本的 ELF/MAP/HEX 生成到 `build/arm-gcc/`，不覆盖正式发布文件。`make inspect` 通过 OpenOCD 只读启动向量、四轮 PWM 和方向寄存器，不复位或烧录。详细命令见 [固件导读](firmware/README.md)。

## 验证边界

主机回归覆盖通信、CRC、超时、松手、急停、连续多轴操作、慢链路、两种舵机配置及旧版兼容；发布 ARM 二进制可通过 `tests/hex_vehicle.py` 直接仿真。

蓝牙双向通信及主控烧录曾在本机实板验证。8.1 手机多指手感、舵机实际行程、供电与实际动作次数仍需按装配验收。没有编码器速度环、主控云台位置反馈、弹丸计数或电流检测；回包是指令状态，不能当作机械动作测量。

## 使用与贡献

提交问题请附 App 版本、HEX 文件名、板型、复现步骤和收发计数，见 [贡献说明](CONTRIBUTING.md)。原有参考使用说明及第三方边界见 [使用说明](LICENSE.md)。
