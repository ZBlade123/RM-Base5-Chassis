param(
    [string]$Port,
    [int]$Baud = 9600,
    [string]$Cmd = 'hs',
    [int]$WaitMs = 400,
    [switch]$List,
    [switch]$Dry
)
# RM 底盘 V5 + 车载扩展：电脑端发帧工具
# 用法示例
#   .\base_frame.ps1 -List
#   .\base_frame.ps1 -Port COM5 -Cmd hs,arm,'move 1'
#   .\base_frame.ps1 -Port COM5 -Cmd 'yaw 1050','pitch 1200'
#   .\base_frame.ps1 -Port COM5 -Cmd 'fire 1'
#   .\base_frame.ps1 -Port COM5 -Cmd q0,q1,q2,q3
#   .\base_frame.ps1 -Dry -Cmd hs,'yaw 900'      # 只打印将要发送的帧
$ErrorActionPreference = 'Stop'

function New-Crc([char[]]$c) {
    $crc = 0
    for ($i = 0; $i -lt 15; $i++) {
        $crc = $crc -bxor ([int][char]$c[$i])
        for ($j = 0; $j -lt 8; $j++) {
            if ($crc -band 0x80) { $crc = (($crc -shl 1) -bxor 0x07) -band 0xFF }
            else { $crc = ($crc -shl 1) -band 0xFF }
        }
    }
    return $crc
}

function New-Frame([char]$Type, [uint32]$Session, [int]$Value) {
    $hex = '0123456789ABCDEF'
    $s = ''
    for ($i = 7; $i -ge 0; $i--) { $s += $hex[(($Session -shr (4 * $i)) -band 0xF)] }
    $body = '~B5' + $Type + $s
    $body += $hex[(($Value -shr 8) -band 0xF)] + $hex[(($Value -shr 4) -band 0xF)] + $hex[($Value -band 0xF)]
    $crc = New-Crc $body.ToCharArray()
    return $body + $hex[($crc -shr 4)] + $hex[($crc -band 0xF)] + "`n"
}

function Format-Reply([string]$line) {
    if ($line.Length -lt 18) { return "短帧/噪声：$line" }
    $type = $line[3]
    $value = [Convert]::ToInt32($line.Substring(12, 3), 16)
    switch ($type) {
        'L' { return "锁定回复  armed=0 方向=$value" }
        'R' { return "解锁回复  armed=1 方向=$value" }
        'y' { return "云台 Yaw 目标 = $value" }
        'p' { return "云台 Pitch 目标 = $value" }
        'x' { return "云台已回中" }
        'f' { return "发射接受 轮数=$value" }
        'i' { return "舵机 ID 已广播 = $value" }
        'K' { return "底盘状态  armed=$([int](($value -band 0x10) -ne 0)) 方向=$($value -band 0x0F)" }
        'j' { return "云台 Yaw 当前 = $value" }
        'k' { return "云台 Pitch 当前 = $value" }
        'l' { return "发射状态  busy=$([int](($value -band 0x100) -ne 0)) 计数=$($value -band 0xFF)" }
        default { return "类型 '$type' 值=$value" }
    }
}

if ($List) {
    [IO.Ports.SerialPort]::GetPortNames() | ForEach-Object { "可用串口：$_" }
    return
}

$session = [uint32]((Get-Random -Minimum 1 -Maximum 2147483647))
$seq = 0
$serialPort = $null
if (-not $Dry) {
    if (-not $Port) { throw '缺少 -Port（先 -List 看端口；只打印帧请加 -Dry）' }
    $serialPort = New-Object IO.Ports.SerialPort $Port, $Baud, 'None', 8, 'One'
    $serialPort.ReadTimeout = $WaitMs
    $serialPort.Open()
}

function Send([string]$frame, [string]$label) {
    $shown = $frame.TrimEnd("`n")
    "→ $label  [$shown]"
    if ($Dry -or -not $serialPort) { return }
    $serialPort.Write($frame)
    $buf = ''
    $deadline = (Get-Date).AddMilliseconds($WaitMs)
    try {
        while ((Get-Date) -lt $deadline) {
            $ch = $serialPort.ReadChar()
            $buf += [char]$ch
            if ($ch -eq 10) { break }
        }
    } catch { }
    if ($buf) { "← " + (Format-Reply $buf) + "  [" + $buf.TrimEnd() + "]" }
    else { '← （无回复）' }
}

try {
    foreach ($item in ($Cmd -split '[,;]')) {
        $parts = $item.Trim() -split '\s+'
        $head = $parts[0].ToLower()
        $arg = if ($parts.Count -gt 1) { [int]$parts[1] } else { 0 }
        $arg2 = if ($parts.Count -gt 2) { [int]$parts[2] } else { 0 }
        switch ($head) {
            'hs' { Send (New-Frame 'H' $session 0) '握手 H'; $seq = 0 }
            'arm' { $seq++; Send (New-Frame 'A' $session ($seq * 16)) '解锁 A' }
            'stop' { $seq++; Send (New-Frame 'S' $session ($seq * 16)) '停车 S' }
            'move' {
                if ($arg -lt 0 -or $arg -gt 6) { throw '方向 0..6' }
                $seq++
                Send (New-Frame 'M' $session ($seq * 16 + $arg)) "行驶 M 方向=$arg"
            }
            'yaw' { Send (New-Frame 'Y' $session $arg) "云台 Yaw=$arg" }
            'pitch' { Send (New-Frame 'P' $session $arg) "云台 Pitch=$arg" }
            'centre' { Send (New-Frame 'X' $session 0) '云台回中 X' }
            'fire' { Send (New-Frame 'F' $session $arg) "发射 F=$arg" }
            'id' { Send (New-Frame 'I' $session $arg) "舵机 ID=$arg（广播 #255PID<n>!）" }
            'q0' { Send (New-Frame 'Q' $session 0) '查询 底盘状态' }
            'q1' { Send (New-Frame 'Q' $session 1) '查询 Yaw' }
            'q2' { Send (New-Frame 'Q' $session 2) '查询 Pitch' }
            'q3' { Send (New-Frame 'Q' $session 3) '查询 发射' }
            'q4' { Send (New-Frame 'Q' $session 4) '查询 行驶矢量' }
            'q5' { Send (New-Frame 'Q' $session 5) '查询 自转' }
            'q6' { Send (New-Frame 'Q' $session 6) '查询 解锁/会话' }
            'q7' { Send (New-Frame 'Q' $session 7) '查询 跟随' }
            'v' {
                if ($arg -lt -1000 -or $arg -gt 1000 -or $arg2 -lt -1000 -or $arg2 -gt 1000) { throw 'V 两个轴各 -1000..1000' }
                $xc = 31 + [int][Math]::Round($arg * 31 / 1000)
                $yc = 31 + [int][Math]::Round($arg2 * 31 / 1000)
                $xc = [Math]::Max(0, [Math]::Min(63, $xc)); $yc = [Math]::Max(0, [Math]::Min(63, $yc))
                Send (New-Frame 'V' $session (($xc -shl 6) -bor $yc)) "模拟行驶 vx=$arg vy=$arg2"
            }
            'rot' {
                if ($arg -lt -1000 -or $arg -gt 1000) { throw '自转 -1000..1000' }
                Send (New-Frame 'Z' $session ($arg + 1000)) "模拟自转 wz=$arg"
            }
            'follow' { Send (New-Frame 'G' $session $arg) "跟随 G=$arg（0 车体系 / 1 云台系）" }
            default { "跳过未知指令：$item" }
        }
        Start-Sleep -Milliseconds 40
    }
} finally {
    if ($serialPort -and $serialPort.IsOpen) { $serialPort.Close() }
}