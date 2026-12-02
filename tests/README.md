# 测试入口

运行全部主机测试：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File tests/check.ps1
```

需要 Windows、GCC 与 JDK 17，无需小车或手机。完整覆盖表见 [开发文档](../docs/development.md)。

- stubs/android/：最小 Android Bluetooth 与 SystemClock 替身，仅主机测试使用。
- check-chassis52.ps1：从 archive/chassis-5.2/ 运行历史协议回归，并测试当前 App 的急停确认。
- vehicle_peer.c：真实 C 状态机的 Win32 管道端，硬件输出为空实现。
- hex_vehicle.py：可选，使用 requirements-arm.txt 的库执行发布 ARM HEX；不连接设备。
