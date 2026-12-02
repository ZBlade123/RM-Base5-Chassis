param([string]$Arm='D:\keil5\Core\ARM\ARMCC\bin', [string]$Jdk='C:\AndroidBuild\jdk-17.0.20.1+1', [string]$Sdk='C:\AndroidBuild\sdk')
$ErrorActionPreference='Stop'
$repo=Split-Path $PSScriptRoot
$tmp=[IO.Directory]::CreateDirectory((Join-Path ([IO.Path]::GetTempPath()) ('pcb1103-linkcheck-'+[guid]::NewGuid()))).FullName
$out=Join-Path $PSScriptRoot 'dist'
function Run([string]$tool,[string[]]$params) { & $tool @params; if($LASTEXITCODE -ne 0){throw "$tool failed ($LASTEXITCODE)"} }
Push-Location $tmp
try {
    $src=Join-Path $PSScriptRoot 'firmware'
    $tests=Join-Path $PSScriptRoot 'tests'
    Run 'gcc' @('-std=c99','-Wall','-Wextra','-Werror','-I',$src,"$src/diag.c","$tests/peer.c",'-o','peer.exe')
    Run "$Jdk/bin/javac.exe" @('--release','8','-encoding','UTF-8','-d',$tmp,"$PSScriptRoot/android/src/org/rmbase/linkcheck/Probe.java","$tests/ProtocolTest.java")
    Run "$Jdk/bin/java.exe" @('-cp',$tmp,'org.rmbase.linkcheck.ProtocolTest',"$tmp/peer.exe")

    Run "$Arm/armasm.exe" @('--cpu','Cortex-M3',"$repo/firmware/startup.s",'-o','startup.o')
    foreach($unit in 'diag','main') {
        Run "$Arm/armcc.exe" @('--cpu','Cortex-M3','--c99','--library_type=microlib','-O2','-c',"$src/$unit.c",'-o',"$unit.o")
    }
    Run "$Arm/armlink.exe" @('--cpu','Cortex-M3','--library_type=microlib','--scatter',"$repo/firmware/base.sct",'--entry','Reset_Handler','--strict','startup.o','diag.o','main.o','-o','check.axf')
    Run "$Arm/fromelf.exe" @('--i32combined','--output=PCB1103-LinkCheck.hex','check.axf')

    # Stage only the diagnostic app: the existing offline APK packager writes relative to its own location.
    Copy-Item -Recurse -LiteralPath "$PSScriptRoot/android" -Destination "$tmp/android"
    Copy-Item -LiteralPath "$repo/android/build.ps1" -Destination "$tmp/android/build.ps1"
    & "$tmp/android/build.ps1" -Jdk $Jdk -Sdk $Sdk
    [void][IO.Directory]::CreateDirectory($out)
    Copy-Item -LiteralPath "$tmp/release/RM-Base-V5.apk" -Destination "$out/PCB1103-LinkCheck.apk"
    Copy-Item -LiteralPath "$tmp/PCB1103-LinkCheck.hex" -Destination $out
} finally { Pop-Location }
