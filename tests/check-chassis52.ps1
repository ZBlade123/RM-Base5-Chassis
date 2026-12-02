param([string]$Jdk,[string]$Gcc='gcc')
$ErrorActionPreference='Stop'
$repo=Split-Path $PSScriptRoot
. (Join-Path $repo 'tools/BuildPaths.ps1')
$Jdk=Resolve-BuildJdk $Jdk
$edition=Join-Path $repo 'archive/chassis-5.2'
& "$edition/tests/check.ps1" -Jdk $Jdk -Gcc $Gcc
& "$edition/android-5.2/tests/check.ps1" -Jdk $Jdk

$work=[IO.Directory]::CreateDirectory((Join-Path ([IO.Path]::GetTempPath()) ('rm-stop-'+[guid]::NewGuid()))).FullName
# The historical suite defaults to the earlier Android source tree. Also run its
# interop assertions against the Wire class shipped in the 5.2 package.
$hostExe=Join-Path $work 'chassis-host.exe'
& $Gcc -std=c99 -Wall -Wextra -Werror -I "$edition/firmware" "$edition/firmware/base.c" "$edition/tests/host.c" -o $hostExe
if($LASTEXITCODE){throw '5.2 protocol host build failed'}
$wire52=Join-Path $edition 'android-5.2/src/org/rmbase/standalone/Wire.java'
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $work $wire52 "$edition/tests/Interop.java"
if($LASTEXITCODE){throw '5.2 interop build failed'}
& "$Jdk/bin/java.exe" -cp $work org.rmbase.standalone.Interop $hostExe
if($LASTEXITCODE){throw '5.2 handshake regression'}

$prod=Join-Path $repo 'android/src/org/rmbase/standalone'
$stubs=@(Get-ChildItem -LiteralPath "$PSScriptRoot/stubs/android" -Filter '*.java' -Recurse | ForEach-Object FullName)
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $work @stubs "$prod/Link.java" "$prod/Wire.java" "$prod/ReplyInput.java" "$PSScriptRoot/MainStopTest.java"
if($LASTEXITCODE){throw 'Main app regression build failed'}
& "$Jdk/bin/java.exe" -cp $work org.rmbase.standalone.MainStopTest
if($LASTEXITCODE){throw 'Main app emergency-stop regression'}
