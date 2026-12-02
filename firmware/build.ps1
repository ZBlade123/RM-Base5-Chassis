param([string]$CompilerBin = 'D:\keil5\Core\ARM\ARMCC\bin')
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$release = [IO.Directory]::CreateDirectory((Join-Path $root 'release')).FullName
$work = [IO.Directory]::CreateDirectory((Join-Path ([IO.Path]::GetTempPath()) ('base5-arm-' + [guid]::NewGuid().ToString('N')))).FullName
Copy-Item -Path (Join-Path $PSScriptRoot '*.c'),(Join-Path $PSScriptRoot '*.h'),(Join-Path $PSScriptRoot '*.s'),(Join-Path $PSScriptRoot '*.sct') -Destination $work
function RunArm([string]$tool,[string[]]$arguments) {
    & (Join-Path $CompilerBin $tool) @arguments
    if ($LASTEXITCODE -ne 0) { throw "$tool failed ($LASTEXITCODE)" }
}
Push-Location $work
try {
    RunArm 'armasm.exe' @('--cpu','Cortex-M3','startup.s','-o','startup.o')
    $flags = @('--cpu','Cortex-M3','--c99','--library_type=microlib','-O2','-c')
    RunArm 'armcc.exe' ($flags + @('base.c','-o','base.o'))
    # Vehicle layer objects: identical for every board profile.
    foreach ($src in 'car','gimbal','shooter','carhw') {
        RunArm 'armcc.exe' ($flags + @('-DCAR_EXT=1','-DGIMBAL_MODE=2',"$src.c",'-o',"$src.o"))
    }
    foreach ($profile in 'PB10','PA15','PCB1103') {
        $alt = @('PB10','PA15','PCB1103').IndexOf($profile)
        $name = if ($profile -eq 'PCB1103') { 'Base5-PCB1103' } else { "Base5-RR-$profile" }
        $carName = $name -replace '^Base5-','Base5-Car-'
        # 1) chassis only, byte-for-byte the firmware that already shipped
        RunArm 'armcc.exe' ($flags + @("-DRR_ALT=$alt",'board.c','-o','board.o'))
        RunArm 'armlink.exe' @('--cpu','Cortex-M3','--library_type=microlib','--scatter','base.sct','--entry','Reset_Handler','--strict','startup.o','base.o','board.o','-o',"$name.axf")
        RunArm 'fromelf.exe' @('--i32combined',"--output=$name.hex","$name.axf")
        # 2) same chassis plus the vehicle layer
        RunArm 'armcc.exe' ($flags + @("-DRR_ALT=$alt",'-DCAR_EXT=1','board.c','-o','board-car.o'))
        RunArm 'armlink.exe' @('--cpu','Cortex-M3','--library_type=microlib','--scatter','base.sct','--entry','Reset_Handler','--strict','startup.o','base.o','board-car.o','car.o','gimbal.o','shooter.o','carhw.o','-o',"$carName.axf")
        RunArm 'fromelf.exe' @('--i32combined',"--output=$carName.hex","$carName.axf")
        $keilOut=[IO.Directory]::CreateDirectory((Join-Path $root "keil-out\$profile")).FullName
        Copy-Item -LiteralPath "$name.hex","$name.axf","$carName.hex","$carName.axf" -Destination $keilOut -Force
        # release/ only carries the image people actually flash on this board.
        # Other profiles stay in keil-out/ so nobody flashes the wrong hex by mistake.
        if ($profile -eq 'PCB1103') {
            Copy-Item -LiteralPath "$carName.hex" -Destination $release -Force
        }
    }
# 3) wire test image: echoes every byte, nothing else (see board-echo.c)
    RunArm 'armcc.exe' ($flags + @('board-echo.c','-o','board-echo.o'))
    RunArm 'armlink.exe' @('--cpu','Cortex-M3','--library_type=microlib','--scatter','base.sct','--entry','Reset_Handler','--strict','startup.o','board-echo.o','-o','Base5-Echo.axf')
    RunArm 'fromelf.exe' @('--i32combined','--output=Base5-Echo.hex','Base5-Echo.axf')
    Copy-Item -LiteralPath 'Base5-Echo.hex','Base5-Echo.axf' -Destination (Join-Path $root 'keil-out\PCB1103') -Force
    Copy-Item -LiteralPath 'Base5-Echo.hex' -Destination $release -Force
} finally { Pop-Location }
& (Join-Path $PSScriptRoot 'project.ps1')