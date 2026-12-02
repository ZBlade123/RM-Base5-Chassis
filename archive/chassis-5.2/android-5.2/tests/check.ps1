param([string]$Jdk='C:\AndroidBuild\jdk-17.0.20.1+1')
$ErrorActionPreference='Stop'
$out=[IO.Directory]::CreateDirectory((Join-Path ([IO.Path]::GetTempPath()) ('rm52-test-'+[guid]::NewGuid().ToString('N')))).FullName
$prod=Join-Path (Split-Path $PSScriptRoot) 'src/org/rmbase/standalone'
$files=@(Get-ChildItem -LiteralPath $PSScriptRoot -Filter '*.java' -Recurse | ForEach-Object FullName)
$files+=@('Link.java','Wire.java','ReplyInput.java' | ForEach-Object {Join-Path $prod $_})
& (Join-Path $Jdk 'bin/javac.exe') --release 8 -encoding UTF-8 -d $out @files
if($LASTEXITCODE){throw 'Java test build failed'}
& (Join-Path $Jdk 'bin/java.exe') -cp $out org.rmbase.standalone.StopHandshakeTest
if($LASTEXITCODE){throw 'Stop handshake regression'}
