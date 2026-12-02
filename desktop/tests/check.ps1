param([string]$Compiler)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
if(!$Compiler){$Compiler=Join-Path $env:WINDIR 'Microsoft.NET/Framework64/v4.0.30319/csc.exe'}
$work=[IO.Directory]::CreateDirectory((Join-Path ([IO.Path]::GetTempPath()) ('rm-desktop-test-'+[guid]::NewGuid()))).FullName
$src=@(Get-ChildItem -LiteralPath "$root/src" -Filter '*.cs' -File | Where-Object Name -notin @('Program.cs','MainForm.cs') | ForEach-Object FullName)
& $Compiler /nologo /utf8output /target:exe ("/out:"+(Join-Path $work 'tests.exe')) /r:System.dll /r:System.Core.dll @src (Join-Path $PSScriptRoot 'DesktopTests.cs')
if($LASTEXITCODE){throw 'Desktop test build failed'}
$repo=Split-Path $root
$peer=Join-Path $work 'vehicle-peer.exe'
& gcc -std=c99 -Wall -Wextra -Werror -I (Join-Path $repo 'firmware') (Join-Path $repo 'firmware/base.c') (Join-Path $repo 'firmware/car.c') (Join-Path $repo 'firmware/gimbal.c') (Join-Path $repo 'firmware/shooter.c') (Join-Path $repo 'tests/vehicle_peer.c') -o $peer
if($LASTEXITCODE){throw 'Real C peer build failed'}
& "$work/tests.exe" $peer
if($LASTEXITCODE){throw 'Desktop tests failed'}
