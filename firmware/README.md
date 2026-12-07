# STM32 烧录固件：源码导读

这里是编译成 HEX、烧进 STM32F103C8T6 的程序。查看源码从 [app.c](app.c) 的 `main()` 开始；使用 Keil 时打开下面对应的工程。

| 舵机接法 | Keil 工程 | 编译好的烧录文件 |
| --- | --- | --- |
| ZX20S总线舵机，左右H1/PB0、俯仰H3/PB1 | [RM-Base-V5-PCB1103.uvprojx](../RM-Base-V5-PCB1103.uvprojx) | [Base5-Car-PCB1103-H1H3.hex](../release/8.1/Base5-Car-PCB1103-H1H3.hex) |
| 保留的总线接法，H4/PB10 | 使用构建脚本生成 | [Base5-Car-PCB1103.hex](../release/8.1/Base5-Car-PCB1103.hex) |
| 三线 PWM，PA8 / PB0 | 使用 `project.ps1 -AlternativeProfiles` 按需生成 | [Base5-Car-PCB1103-PWM.hex](../release/8.1/Base5-Car-PCB1103-PWM.hex) |

三种都是含底盘、舵机云台和有限次发射控制的完整车载程序，与手机版、电脑版8.1共用协议。H1H3版不需要重新安装APK，也不需要改两颗出厂舵机的ID。新版客户端通过可选Q9回读实际接法；旧固件仍可使用，但不提供此接法查询。

2026-12-07 起，PCB1103 的逻辑轮序 FL/RL/RR/FR 对应 U24/U25/U27/U26（左前/左后/右后/右前）。客户端构建15 / 电脑版8.1.0.2按实车安装反转水平云台输入，固件的舵机角度映射不再重复反向。轮位调整不包含编码器稳速，持续后退偏航仍需实车机械与供电验收。

## 按功能找文件

| 模块 | 实现 / 接口 | 你会在这里看到什么 |
| --- | --- | --- |
| 主程序 | [app.c](app.c) / [app.h](app.h) | `main → app_init → app_step`，逐字节接收、路由、回包、超时调度 |
| 板型选择 | [board-pcb1103.c](board-pcb1103.c) | 选择 `RR_ALT=2`，编入 `board.c`；Keil 使用此入口 |
| 板级驱动 | [board.c](board.c) / [board.h](board.h) | 引脚表、四路电机 PWM、70 ms 换向保护、蓝牙 UART、时钟、看门狗 |
| 底盘 | [base.c](base.c) / [base.h](base.h) | 握手、CRC、会话序号、解锁、350 ms 超时、四轮混控 |
| 车载协议路由 | [car.c](car.c) / [car.h](car.h) | 功能核验 Q8、连续运动、云台、发射及跟随模式 |
| 舵机云台 | [gimbal.c](gimbal.c) / [gimbal.h](gimbal.h) | 两轴目标、中心角、限位、步进速度、保持 |
| 发射 | [shooter.c](shooter.c) / [shooter.h](shooter.h) | 单次、三连、脉冲时长、间隔、冷却、停止和忙状态 |
| 云台与发射硬件 | [carhw.c](carhw.c) / [carhw.h](carhw.h) | 总线舵机帧、非阻塞队列、PWM 舵机、PB14 发射输出 |
| H1/H3独立总线 | [gimbal_bus.c](gimbal_bus.c) / [gimbal_bus.h](gimbal_bus.h) | TIM3/DMA两路8N1、最新目标、错误及发送超时处理 |
| 启动和内存布局 | [startup.s](startup.s) / [base.sct](base.sct) | 中断向量、复位入口、Flash 与 RAM 分配 |

`base`、`car`、`gimbal`、`shooter` 不直接访问寄存器；`app` 通过 `board.h` 访问底盘硬件，通过车载层调度云台和发射。

## 主循环怎么走

```mermaid
flowchart TD
    Reset[Reset_Handler] --> Main[app.c: main]
    Main --> Init[app_init: board_init / car_init]
    Init --> Step[app_step]
    Step --> Tick[base_tick / car_tick / carhw_tick]
    Tick --> RX[读取一个 UART 字节 / 检查串口错误]
    RX --> Frame[base_byte 拼成完整帧]
    Frame --> Route[car_route 优先，再 base_receive]
    Route --> Output[每毫秒更新车轮并喂看门狗]
    Output --> TX[UART 可发时发送一个应答字节]
    TX --> Step
```

云台请求走 `app → car_route → gimbal → carhw`；发射请求走 `app → car_route → shooter → carhw`。逻辑层只管理目标和时序，实际引脚输出在驱动层。

主循环没有阻塞等待整帧或整段舵机命令。`App` 结构保存底盘状态、接收缓冲、当前回包和时间戳，方便在电脑上逐步验证。

## 常改参数的位置

| 想修改什么 | 位置 |
| --- | --- |
| 电机接线与极性 | `board.c` 的 `motors` 表，按左前、左后、右后、右前排列 |
| 蓝牙波特率、系统时钟、PWM 周期 | `board.c` 的 `board_init`；这些参数要配套计算 |
| 舵机角度范围、中心和转动步进 | `gimbal.h` 的常量 |
| 发射脉冲、间隔、冷却 | `shooter.h` 的常量 |
| 总线舵机 ID、UART3 / PWM 初始化、发射引脚 | `carhw.c` |
| 蓝牙帧与命令含义 | [通信协议](../docs/protocol.md)，修改时同步手机和电脑 |

PCB1103的USART1使用PA9/PA10、9600 8N1；H1H3总线版使用PB0/PB1，保留H4版使用PB10；PWM云台使用PA8/PB0；发射使用PB14。完整接线及270°模式标定见 [硬件说明](../docs/hardware.md)。

## 编译与检查

### Makefile / ARM GCC / CMake / OpenOCD

把 `arm-none-eabi-gcc`、`cmake`、GNU `make` 和 `openocd` 加入 PATH 后，在仓库根目录运行：

```powershell
make
make inspect
```

`make` 用 CMake 生成 Makefile，再用 ARM GCC 编译同一套业务源码。GNU 专用的 [startup_gcc.s](startup_gcc.s) 和 [stm32f103c8.ld](stm32f103c8.ld) 完成启动、数据段复制、BSS 清零及 64 KiB Flash / 20 KiB RAM 布局，保留原 Keil 启动文件。带调试符号的 ELF、MAP、HEX 输出到 `build/arm-gcc/`，不覆盖正式发布文件，也不自动烧录。

`make inspect` 通过 CMSIS-DAP v2 / SWD 100 kHz 读取运行中的主控，显示启动向量、TIM2 和 GPIO；不暂停、不复位、不写电机寄存器。OpenOCD 的 `scripts` 目录需要能被其安装位置或 `OPENOCD_SCRIPTS` 找到。采样只能确认主控端输出，不能测量驱动模块的电源、电流或电机实际转速。三个 GCC HEX 可用下方 `hex_vehicle.py` 对 `build/arm-gcc/` 执行仿真回归，通过后仍需独立实物验收。

Keil 打开对应工程，先 Build；确认下载器和板子接好后再执行 Download。`board-pcb1103.c` 已包含 `board.c`，不要把两者同时作为独立源文件加入同一 Keil 目标。

根目录只保留当前使用的 `RM-Base-V5-PCB1103.uvprojx`（H1/H3 总线版）。PWM 和旧板工程已移出；如需兼容其他接法，运行 `powershell -NoProfile -ExecutionPolicy Bypass -File firmware/project.ps1 -AlternativeProfiles` 按需生成，不自动创建。`.uvoptx` 是本机调试选项，`.uvguix.*` 是个人窗口状态，`.lst`、日志和 `EventRecorderStub.scvd` 是生成文件，均不作为公开源码提交。Keil 可能在使用时重新生成这些本地文件。

默认运行 `firmware/project.ps1` 不生成诊断工程或调试选项；需要排查蓝牙时可显式运行 `powershell -NoProfile -ExecutionPolicy Bypass -File firmware/project.ps1 -Diagnostics`，需要默认下载器选项再加 `-DebugOptions`。这些可选生成文件被 Git 忽略，普通构建不会把它们重新放回公开源码。

也可在仓库根目录运行：

```powershell
# 离线测试：协议互通、板级寄存器、真实主循环、云台及发射时序
powershell -NoProfile -ExecutionPolicy Bypass -File tests/check.ps1

# ARM Compiler 5 编译：不执行烧录
powershell -NoProfile -ExecutionPolicy Bypass -File firmware/build.ps1

# 可选：直接执行生成的 ARM HEX，需安装 tests/requirements-arm.txt
python tests/hex_vehicle.py release
```

构建产生的PCB1103 HEX在 `release/` 顶层，Keil产物在 `keil-out/PCB1103/`。总线Keil工程输出 `Base5-Car-PCB1103-H1H3.hex`。正式下载目录是 `release/8.1/`；发布整套APK/HEX时使用 [build-final.ps1](../tools/build-final.ps1) 更新文件及哈希。

[project.ps1](project.ps1) 会给已有驾驶工程补上缺少的 `app.c`，保留已有编译、调试和下载设置；缺失的工程才从模板生成。诊断工程有独立入口，仍与驾驶工程分开。

新增 [app_loop.c](../tests/app_loop.c) 测试真实主循环的握手、回包、串口错误、发送拥塞、半帧超时、通信超时、看门狗和车载硬件故障；寄存器测试继续检查原有引脚与换向保护。离线测试和 HEX 仿真不能代替实物供电与机械动作验收。
