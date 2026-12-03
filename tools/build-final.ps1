param([string]$Arm,[string]$Jdk,[string]$Sdk)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
. (Join-Path $PSScriptRoot 'BuildPaths.ps1')
$Arm=Resolve-BuildArm $Arm
$Jdk=Resolve-BuildJdk $Jdk
$Sdk=Resolve-BuildSdk $Sdk
Push-Location $root
try {
    & "$root/tests/check.ps1" -Jdk $Jdk
    & "$root/firmware/build.ps1" -CompilerBin $Arm
    & "$root/android/build.ps1" -Jdk $Jdk -Sdk $Sdk
    $app=[xml](Get-Content -LiteralPath "$root/android/AndroidManifest.xml" -Encoding UTF8 -Raw)
    $version=$app.manifest.GetAttribute('versionName','http://schemas.android.com/apk/res/android')
    $code=[int]$app.manifest.GetAttribute('versionCode','http://schemas.android.com/apk/res/android')
    $label=[string]$app.manifest.application.label
    $apkName=$label+'.apk'
    $out=[IO.Directory]::CreateDirectory((Join-Path $root "release/$version")).FullName
    $names=@($apkName,'Base5-Car-PCB1103.hex','Base5-Car-PCB1103-PWM.hex','Base5-Car-PCB1103-H1H3.hex')
    foreach($name in $names){Copy-Item -LiteralPath "$root/release/$name" -Destination "$out/$name" -Force}
    $notes=@(Get-ChildItem -LiteralPath "$root/docs" -Filter "*$version*.md" -File)
    if($notes.Count -ne 1){throw "Expected one release note for $version"}
    [IO.File]::Copy($notes[0].FullName,(Join-Path $out 'README.md'),$true)
    $record=[ordered]@{version=$version;versionCode=$code;package=[string]$app.manifest.package;label=$label;board='PCB1103';files=@()}
    foreach($name in ($names+@('README.md'))){
        $p=Join-Path $out $name
        $record.files+=@{name=$name;bytes=(Get-Item -LiteralPath $p).Length;sha256=(Get-FileHash -LiteralPath $p -Algorithm SHA256).Hash}
    }
    [IO.File]::WriteAllText((Join-Path $out 'manifest.json'),($record|ConvertTo-Json -Depth 5),[Text.UTF8Encoding]::new($false))
    Write-Output "Verified release: $out"
} finally {Pop-Location}
