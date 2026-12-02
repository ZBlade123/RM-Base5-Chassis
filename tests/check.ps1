param([string]$Jdk,[string]$Gcc='gcc')
$ErrorActionPreference='Stop'; $root=Split-Path $PSScriptRoot
. (Join-Path $root 'tools/BuildPaths.ps1')
$Jdk=Resolve-BuildJdk $Jdk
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
    # vehicle layer: routing, limits, slew, launcher timing
    $car=Join-Path $work 'car.exe'
    & $Gcc -std=c99 -Wall -Wextra -Werror -I firmware firmware/base.c firmware/car.c firmware/gimbal.c firmware/shooter.c tests/car_test.c -o $car
    if($LASTEXITCODE){throw 'vehicle layer test build failed'}
    & $car; if($LASTEXITCODE){throw 'vehicle layer test failed'}
    $reg=Join-Path $work 'vehicle-regressions.exe'
    & $Gcc -std=c99 -Wall -Wextra -Werror -I firmware firmware/base.c firmware/car.c firmware/gimbal.c firmware/shooter.c tests/vehicle_regressions.c -o $reg
    if($LASTEXITCODE){throw 'vehicle regressions build failed'}
    & $reg; if($LASTEXITCODE){throw 'vehicle regressions failed'}
    $peer=Join-Path $work 'vehicle-peer.exe'
    & $Gcc -std=c99 -Wall -Wextra -Werror -I firmware firmware/base.c firmware/car.c firmware/gimbal.c firmware/shooter.c tests/vehicle_peer.c -o $peer
    if($LASTEXITCODE){throw 'vehicle interop build failed'}
    $stub=@(Get-ChildItem -LiteralPath tests/stubs/android -Filter '*.java' -Recurse | ForEach-Object FullName)
    & "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $work @stub android/src/org/rmbase/standalone/Link.java android/src/org/rmbase/standalone/Wire.java android/src/org/rmbase/standalone/ReplyInput.java android/src/org/rmbase/standalone/ControlMath.java tests/VehicleLinkTest.java tests/LateAimStopTest.java tests/ControlMathTest.java tests/AnalogLinkTest.java tests/ContinuousAxisTest.java
    if($LASTEXITCODE){throw 'vehicle Java build failed'}
    & "$Jdk/bin/java.exe" -cp $work org.rmbase.standalone.VehicleLinkTest $peer
    if($LASTEXITCODE){throw 'vehicle Java/C interop failed'}
    & "$Jdk/bin/java.exe" -cp $work org.rmbase.standalone.LateAimStopTest
    if($LASTEXITCODE){throw 'late aim/stop regression failed'}
    & "$Jdk/bin/java.exe" -cp $work org.rmbase.standalone.ControlMathTest
    if($LASTEXITCODE){throw 'joystick control math failed'}
    & "$Jdk/bin/java.exe" -cp $work org.rmbase.standalone.AnalogLinkTest $peer
    if($LASTEXITCODE){throw 'analog joystick transport failed'}
    & "$Jdk/bin/java.exe" -cp $work org.rmbase.standalone.ContinuousAxisTest $peer
    if($LASTEXITCODE){throw 'continuous multi-axis gesture starvation'}
    # vehicle layer hardware edge, both wiring styles
    foreach($mode in 2,1){
        $hw=Join-Path $work "carhw-$mode.exe"
        & $Gcc -std=c99 -Wall -Wextra -Werror "-DGIMBAL_MODE=$mode" -I firmware tests/car_registers.c -o $hw
        if($LASTEXITCODE){throw 'carhw mock build failed'}
        & $hw; if($LASTEXITCODE){throw 'carhw mock check failed'}
    }
} finally {Pop-Location}
