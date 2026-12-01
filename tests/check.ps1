param([string]$Jdk='C:\AndroidBuild\jdk-17.0.20.1+1',[string]$Gcc='gcc')
$ErrorActionPreference='Stop'; $root=Split-Path $PSScriptRoot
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
    # vehicle layer hardware edge, both wiring styles
    foreach($mode in 2,1){
        $hw=Join-Path $work "carhw-$mode.exe"
        & $Gcc -std=c99 -Wall -Wextra -Werror "-DGIMBAL_MODE=$mode" -I firmware tests/car_registers.c -o $hw
        if($LASTEXITCODE){throw 'carhw mock build failed'}
        & $hw; if($LASTEXITCODE){throw 'carhw mock check failed'}
    }
} finally {Pop-Location}