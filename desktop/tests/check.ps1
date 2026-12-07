param([string]$Compiler)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
if(!$Compiler){$Compiler=Join-Path $env:WINDIR 'Microsoft.NET/Framework64/v4.0.30319/csc.exe'}
$work=[IO.Directory]::CreateDirectory((Join-Path ([IO.Path]::GetTempPath()) ('rm-desktop-test-'+[guid]::NewGuid()))).FullName
$bluetoothSrc=@((Join-Path $root 'src/Communication/ITransport.cs'),(Join-Path $root 'src/Communication/BluetoothTransport.cs'))
& $Compiler /nologo /utf8output /target:exe ("/out:"+(Join-Path $work 'bluetooth-tests.exe')) /r:System.dll /r:System.Core.dll @bluetoothSrc (Join-Path $PSScriptRoot 'BluetoothTransportTests.cs')
if($LASTEXITCODE){throw 'Bluetooth transport test build failed'}
& "$work/bluetooth-tests.exe"
if($LASTEXITCODE){throw 'Bluetooth transport tests failed'}
# Protocol/session tests need only these pure modules, never WinForms or the UI.
$src=@(foreach($module in @('Communication','Input','Models','Protocol')){
    Get-ChildItem -LiteralPath (Join-Path "$root/src" $module) -Filter '*.cs' -File | Sort-Object FullName | ForEach-Object FullName
})
& $Compiler /nologo /utf8output /target:exe ("/out:"+(Join-Path $work 'tests.exe')) /r:System.dll /r:System.Core.dll @src (Join-Path $PSScriptRoot 'DesktopTests.cs')
if($LASTEXITCODE){throw 'Desktop test build failed'}
$uiSrc=@(Get-ChildItem -LiteralPath (Join-Path $root 'src') -Filter '*.cs' -File -Recurse | Sort-Object FullName | ForEach-Object FullName)
& $Compiler /nologo /utf8output /target:exe /main:RmControl.ConnectionUiTests ("/out:"+(Join-Path $work 'ui-tests.exe')) /r:System.dll /r:System.Core.dll /r:System.Drawing.dll /r:System.Windows.Forms.dll @uiSrc (Join-Path $PSScriptRoot 'ConnectionUiTests.cs')
if($LASTEXITCODE){throw 'Desktop UI regression build failed'}
& "$work/ui-tests.exe"
if($LASTEXITCODE){throw 'Desktop UI connection regression failed'}
$repo=Split-Path $root
$peer=Join-Path $work 'vehicle-peer.exe'
& gcc -std=c99 -Wall -Wextra -Werror -I (Join-Path $repo 'firmware') (Join-Path $repo 'firmware/base.c') (Join-Path $repo 'firmware/car.c') (Join-Path $repo 'firmware/gimbal.c') (Join-Path $repo 'firmware/shooter.c') (Join-Path $repo 'tests/vehicle_peer.c') -o $peer
if($LASTEXITCODE){throw 'Real C peer build failed'}
& "$work/tests.exe" $peer
if($LASTEXITCODE){throw 'Desktop tests failed'}
