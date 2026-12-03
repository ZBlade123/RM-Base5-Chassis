param([string]$CompilerBin)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
. (Join-Path $root 'tools/BuildPaths.ps1')
$CompilerBin=Resolve-BuildArm $CompilerBin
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
    RunArm 'armcc.exe' ($flags + @('app.c','-o','app.o'))
    foreach ($src in 'gimbal','shooter') {
        RunArm 'armcc.exe' ($flags + @('-DCAR_EXT=1',"$src.c",'-o',"$src.o"))
    }
    foreach ($mode in 2,1) {
        foreach ($src in 'app','car','carhw') {
            RunArm 'armcc.exe' ($flags + @('-DCAR_EXT=1',"-DGIMBAL_MODE=$mode","$src.c",'-o',"$src-$mode.o"))
        }
    }
    foreach ($src in 'car','carhw','gimbal_bus') {
        RunArm 'armcc.exe' ($flags + @('-DCAR_EXT=1','-DGIMBAL_MODE=2','-DGIMBAL_H1H3=1',"$src.c",'-o',"$src-h1h3.o"))
    }
    foreach ($profile in 'PB10','PA15','PCB1103') {
        $alt = @('PB10','PA15','PCB1103').IndexOf($profile)
        $name = if ($profile -eq 'PCB1103') { 'Base5-PCB1103' } else { "Base5-RR-$profile" }
        $carName = $name -replace '^Base5-','Base5-Car-'
        # 1) chassis only, same protocol and pin mapping as the shipped firmware
        RunArm 'armcc.exe' ($flags + @("-DRR_ALT=$alt",'board.c','-o','board.o'))
        RunArm 'armlink.exe' @('--cpu','Cortex-M3','--library_type=microlib','--scatter','base.sct','--entry','Reset_Handler','--strict','startup.o','base.o','app.o','board.o','-o',"$name.axf")
        RunArm 'fromelf.exe' @('--i32combined',"--output=$name.hex","$name.axf")
        $keilOut=[IO.Directory]::CreateDirectory((Join-Path $root "keil-out\$profile")).FullName
        Copy-Item -LiteralPath "$name.hex","$name.axf" -Destination $keilOut -Force
        # PB10 belongs to a motor on the legacy RR-PB10 board, so that profile uses PWM.
        $modes=if($profile -eq 'PCB1103'){@(2,1)}elseif($profile -eq 'PB10'){@(1)}else{@(2)}
        foreach ($mode in $modes) {
            $image=if($profile -eq 'PCB1103' -and $mode -eq 1){"$carName-PWM"}else{$carName}
            RunArm 'armcc.exe' ($flags + @("-DRR_ALT=$alt",'-DCAR_EXT=1',"-DGIMBAL_MODE=$mode",'board.c','-o','board-car.o'))
            RunArm 'armlink.exe' @('--cpu','Cortex-M3','--library_type=microlib','--scatter','base.sct','--entry','Reset_Handler','--strict','startup.o','base.o',"app-$mode.o",'board-car.o',"car-$mode.o",'gimbal.o','shooter.o',"carhw-$mode.o",'-o',"$image.axf")
            RunArm 'fromelf.exe' @('--i32combined',"--output=$image.hex","$image.axf")
            Copy-Item -LiteralPath "$image.hex","$image.axf" -Destination $keilOut -Force
            if($profile -eq 'PCB1103'){Copy-Item -LiteralPath "$image.hex" -Destination $release -Force}
            if($profile -eq 'PCB1103' -and $mode -eq 2){
                $h1h3Image="$carName-H1H3"
                RunArm 'armlink.exe' @('--cpu','Cortex-M3','--library_type=microlib','--scatter','base.sct','--entry','Reset_Handler','--strict','startup.o','base.o','app-2.o','board-car.o','car-h1h3.o','gimbal.o','shooter.o','carhw-h1h3.o','gimbal_bus-h1h3.o','-o',"$h1h3Image.axf")
                RunArm 'fromelf.exe' @('--i32combined',"--output=$h1h3Image.hex","$h1h3Image.axf")
                Copy-Item -LiteralPath "$h1h3Image.hex","$h1h3Image.axf" -Destination $keilOut -Force
                Copy-Item -LiteralPath "$h1h3Image.hex" -Destination $release -Force
            }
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
