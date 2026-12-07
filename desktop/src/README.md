# 电脑版模块导读

一个职责一组文件。先看入口和输入，再看通信；查界面布局时不必翻协议代码。

| 模块 | 文件 | 负责什么 |
| --- | --- | --- |
| 程序入口 | [Program.cs](Program.cs) | 启动 WinForms、本地演示和离线窗口检查 |
| 主窗口 | [UI/MainForm.cs](UI/MainForm.cs) | 窗口字段、构造和生命周期 |
| 窗口布局 | [UI/MainForm.Layout.cs](UI/MainForm.Layout.cs) | 按钮、串口框、滑条、文字和事件绑定 |
| 键鼠操作 | [UI/MainForm.Input.cs](UI/MainForm.Input.cs) | 键位、鼠标捕获、解锁、急停、调速和全屏 |
| UI 与连接 | [UI/MainForm.Connection.cs](UI/MainForm.Connection.cs) | 连接/断开、刷新状态、轮询回读和鼠标位移采样 |
| 控制视窗 | [UI/GameViewport.cs](UI/GameViewport.cs) | 绘制网格、准星和按键高亮 |
| 输入数据 | [Input/InputState.cs](Input/InputState.cs) | 记录键位，检查解锁中立状态，计算限幅后的 vx/vy/wz |
| 会话规则 | [Communication/VehicleSession.cs](Communication/VehicleSession.cs) | 排队、握手、功能核验、应答匹配、超时和急停 |
| 后台通信 | [Communication/Connection.cs](Communication/Connection.cs) | 线程收发循环、计时、UI 心跳和连接退出 |
| 传输接口 | [Communication/ITransport.cs](Communication/ITransport.cs) | 字节 Read/Write/Dispose 契约 |
| 串口实现 | [Communication/SerialTransport.cs](Communication/SerialTransport.cs) | 打开 COM、设置 9600 8N1、读写和释放 |
| 蓝牙设备映射 | [Communication/VehicleTransport.cs](Communication/VehicleTransport.cs) | 从所选出站 COM 只读解析配对设备；不保存地址 |
| 原生蓝牙实现 | [Communication/BluetoothTransport.cs](Communication/BluetoothTransport.cs) | Windows RFCOMM SPP、连接期限、完整发送、字节接收与关闭 |
| 演示实现 | [Communication/DemoTransport.cs](Communication/DemoTransport.cs) | 内存模拟主控，完全不接硬件 |
| 帧编码 | [Protocol/Wire.cs](Protocol/Wire.cs) | 18 字节编码、CRC、会话校验和模拟值打包 |
| 流分帧 | [Protocol/FrameReader.cs](Protocol/FrameReader.cs) | 从任意字节流识别完整帧和重新同步 |
| 请求模型 | [Models/Request.cs](Models/Request.cs) | 一个已编码在途请求，携带操作、值和急停修订号 |
| 状态模型 | [Models/SessionSnapshot.cs](Models/SessionSnapshot.cs) | UI 读取状态的副本，不让 UI 直接修改内部会话状态 |

## 推荐阅读顺序

1. `Program` → `MainForm`：看程序如何创建窗口、注册事件。
2. `MainForm.Layout` → `MainForm.Input` → `InputState`：看按键/鼠标如何形成操作和运动需求。
3. `MainForm.Connection` → `Connection`：看 UI 定时刷新和后台线程怎样配合。
4. `VehicleSession.Next()` / `Feed()`：看主控请求如何选择、回包如何确认；这里决定急停和超时语义。
5. `Wire` → `FrameReader` → `ITransport` 的实现：看最底层的帧与字节流。

```mermaid
flowchart LR
    UI[MainForm.Input] --> Input[InputState]
    Input --> Session[VehicleSession]
    UI --> Session
    Session --> Request[Request]
    Loop[Connection 后台线程] --> Session
    Loop <--> Transport[ITransport 串口或演示]
    Session --> Wire[Wire / FrameReader]
    Session --> Snapshot[SessionSnapshot]
    Snapshot --> Refresh[MainForm.Connection]
    Refresh --> View[GameViewport / 控件]
```

## 常见修改去哪里

- 改 WASD/QE：`MainForm.Input.ActKey()` 与 `InputState`。保留松键、焦点丢失和急停清零。
- 改速度或组合限幅：`InputState.Demand()`；帧量化则看 `Wire.Stick()`。
- 改按钮位置、文字、颜色：`MainForm.Layout.BuildUi()`。
- 改鼠标灵敏度：`MainForm.Connection.Tick()` 中的位移采样。
- 改超时和请求调度：`VehicleSession.Next()`，同时检查 `Feed()` 与对应测试，不能只延长等待时间。
- 接入另一种字节传输：实现 `ITransport`，连接入口仍交给 `Connection`；不要把硬件收发塞进 UI 事件。

`MainForm.*.cs` 是 C# 的 **partial class**：编译后仍是同一个窗口类，仅按职责分开阅读，没有增加运行层级。其他类型保留同一命名空间 `RmControl` 和原公共调用接口。

测试和构建命令见 [电脑版说明](../README.md)。本次拆分保持原成员代码的语法 token 不变，只增加目录、注释和排版；正式行为以回归测试为准。
