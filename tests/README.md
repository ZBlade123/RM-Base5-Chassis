# 测试入口

分别运行手机/固件与电脑版主机测试：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tests/check.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File desktop/tests/check.ps1
```

需要 Windows、GCC 与 JDK 17，无需小车或手机。完整覆盖表见 [开发文档](../docs/development.md)。

- stubs/android/：最小 Android Bluetooth 与 SystemClock 替身，仅主机测试使用。
- check-chassis52.ps1：从 archive/chassis-5.2/ 运行历史协议回归，并测试当前 App 的急停确认。
- vehicle_peer.c：真实 C 状态机的 Win32 管道端，硬件输出为空实现。
- VehicleLinkTest.java / TransportReopenTest.java：实际手机通信循环的丢回包、通道重建、次数和时间限制、取消与旧操作清除。
- desktop/tests/DesktopTests.cs：键鼠指令、车载协议、有限次恢复与断开；ConnectionUiTests.cs 覆盖首次超时与后续恢复的边界。
- desktop/tests/BluetoothTransportTests.cs：原生蓝牙地址布局与 TCP 回环字节流测试，不连接实物蓝牙。
- hex_vehicle.py：可选，使用 requirements-arm.txt 的库执行发布 ARM HEX；不连接设备。

主机测试、ARM 仿真与实物带载验收是不同层级。当前实车的带载断联状态见 [硬件说明](../docs/hardware.md#负载与蓝牙掉线)。
