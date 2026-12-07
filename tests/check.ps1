param([string]$Jdk,[string]$Gcc='gcc')
$ErrorActionPreference='Stop'; $root=Split-Path $PSScriptRoot
. (Join-Path $root 'tools/BuildPaths.ps1')
$Jdk=Resolve-BuildJdk $Jdk
& (Join-Path $PSScriptRoot 'project-settings.ps1')
& (Join-Path $PSScriptRoot 'check-chassis52.ps1') -Jdk $Jdk -Gcc $Gcc
$work=[IO.Directory]::CreateDirectory((Join-Path ([IO.Path]::GetTempPath()) ('base5-test-'+[guid]::NewGuid().ToString('N')))).FullName
$exe=Join-Path $work 'host.exe'
Push-Location $root
try {
    & $Gcc -std=c99 -Wall -Wextra -Werror -I firmware firmware/base.c tests/host.c -o $exe
    if($LASTEXITCODE){throw 'host compile failed'}
    & (Join-Path $Jdk 'bin\javac.exe') --release 8 -encoding UTF-8 -d $work android/src/org/rmbase/standalone/Wire.java android/src/org/rmbase/standalone/ReplyInput.java tests/Interop.java tests/ReplyInputTest.java
    if($LASTEXITCODE){throw 'Java test compile failed'}
    & (Join-Path $Jdk 'bin\java.exe') -cp $work org.rmbase.standalone.Interop $exe
    if($LASTEXITCODE){throw 'interop failure'}
    & (Join-Path $Jdk 'bin\java.exe') -cp $work org.rmbase.standalone.ReplyInputTest
    if($LASTEXITCODE){throw 'receive regression failure'}
    foreach($profile in 0,1,2){
        $driver=Join-Path $work "driver-$profile.exe"
        & $Gcc -std=c99 -Wall -Wextra -Werror "-DRR_ALT=$profile" -I firmware firmware/base.c tests/registers.c -o $driver
        if($LASTEXITCODE){throw 'mock register build failed'}
        & $driver; if($LASTEXITCODE){throw 'mock register check failed'}
    }
    # Real application loop with board IO replaced, chassis and both servo modes.
    foreach($variant in @(@(0,2),@(1,2),@(1,1))){
        $loop=Join-Path $work "app-$($variant[0])-$($variant[1]).exe"
        & $Gcc -std=c99 -Wall -Wextra -Werror "-DCAR_EXT=$($variant[0])" "-DGIMBAL_MODE=$($variant[1])" -I firmware firmware/base.c firmware/car.c firmware/gimbal.c firmware/shooter.c tests/app_loop.c -o $loop
        if($LASTEXITCODE){throw 'application scheduler build failed'}
        & $loop; if($LASTEXITCODE){throw 'application scheduler check failed'}
    }
    # vehicle layer: routing, limits, slew, launcher timing
    $car=Join-Path $work 'car.exe'
    & $Gcc -std=c99 -Wall -Wextra -Werror -I firmware firmware/base.c firmware/car.c firmware/gimbal.c firmware/shooter.c tests/car_test.c -o $car
    if($LASTEXITCODE){throw 'vehicle layer test build failed'}
    & $car; if($LASTEXITCODE){throw 'vehicle layer test failed'}
    $reg=Join-Path $work 'vehicle-regressions.exe'
    & $Gcc -std=c99 -Wall -Wextra -Werror -I firmware firmware/base.c firmware/car.c firmware/gimbal.c firmware/shooter.c tests/vehicle_regressions.c -o $reg
    if($LASTEXITCODE){throw 'vehicle regressions build failed'}
    & $reg; if($LASTEXITCODE){throw 'vehicle regressions failed'}
    & $Gcc -std=c99 -Wall -Wextra -Werror -DGIMBAL_MODE=2 -DGIMBAL_H1H3=1 -I firmware firmware/base.c firmware/car.c firmware/gimbal.c firmware/shooter.c tests/vehicle_regressions.c -o $reg
    if($LASTEXITCODE){throw 'H1 H3 capability regression build failed'}
    & $reg; if($LASTEXITCODE){throw 'H1 H3 capability regression failed'}
    $peer=Join-Path $work 'vehicle-peer.exe'
    & $Gcc -std=c99 -Wall -Wextra -Werror -I firmware firmware/base.c firmware/car.c firmware/gimbal.c firmware/shooter.c tests/vehicle_peer.c -o $peer
    if($LASTEXITCODE){throw 'vehicle interop build failed'}
    $stub=@(Get-ChildItem -LiteralPath tests/stubs/android -Filter '*.java' -Recurse | ForEach-Object FullName)
    & "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $work @stub android/src/org/rmbase/standalone/Link.java android/src/org/rmbase/standalone/Wire.java android/src/org/rmbase/standalone/ReplyInput.java android/src/org/rmbase/standalone/ControlMath.java tests/VehicleLinkTest.java tests/TransportReopenTest.java tests/LateAimStopTest.java tests/ControlMathTest.java tests/AnalogLinkTest.java tests/ContinuousAxisTest.java
    if($LASTEXITCODE){throw 'vehicle Java build failed'}
    & "$Jdk/bin/java.exe" -cp $work org.rmbase.standalone.VehicleLinkTest $peer
    if($LASTEXITCODE){throw 'vehicle Java/C interop failed'}
    & "$Jdk/bin/java.exe" -cp $work org.rmbase.standalone.TransportReopenTest $peer
    if($LASTEXITCODE){throw 'Android transport reopen regression failed'}
    & "$Jdk/bin/java.exe" -cp $work org.rmbase.standalone.LateAimStopTest
    if($LASTEXITCODE){throw 'late aim/stop regression failed'}
    & "$Jdk/bin/java.exe" -cp $work org.rmbase.standalone.ControlMathTest
    if($LASTEXITCODE){throw 'joystick control math failed'}
    & "$Jdk/bin/java.exe" -cp $work org.rmbase.standalone.AnalogLinkTest $peer
    if($LASTEXITCODE){throw 'analog joystick transport failed'}
    & "$Jdk/bin/java.exe" -cp $work org.rmbase.standalone.ContinuousAxisTest $peer
    if($LASTEXITCODE){throw 'continuous multi-axis gesture starvation'}
    # vehicle layer hardware edge, both wiring styles
    $dma=Join-Path $work 'gimbal-bus.exe'
    & $Gcc -std=c99 -Wall -Wextra -Werror -DGIMBAL_MODE=2 -DGIMBAL_H1H3=1 -I firmware tests/gimbal_bus_registers.c -o $dma
    if($LASTEXITCODE){throw 'H1 H3 DMA build failed'}
    & $dma; if($LASTEXITCODE){throw 'H1 H3 DMA serial regression failed'}
    $routing=Join-Path $work 'carhw-h1h3.exe'
    & $Gcc -std=c99 -Wall -Wextra -Werror -DGIMBAL_MODE=2 -DGIMBAL_H1H3=1 -I firmware tests/car_registers.c -o $routing
    if($LASTEXITCODE){throw 'H1 H3 routing build failed'}
    & $routing; if($LASTEXITCODE){throw 'H1 H3 routing regression failed'}
    foreach($mode in 2,1){
        $hw=Join-Path $work "carhw-$mode.exe"
        & $Gcc -std=c99 -Wall -Wextra -Werror "-DGIMBAL_MODE=$mode" -I firmware tests/car_registers.c -o $hw
        if($LASTEXITCODE){throw 'carhw mock build failed'}
        & $hw; if($LASTEXITCODE){throw 'carhw mock check failed'}
    }
} finally {Pop-Location}
