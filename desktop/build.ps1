param([string]$Compiler)
$ErrorActionPreference='Stop'
if(!$Compiler){$Compiler=Join-Path $env:WINDIR 'Microsoft.NET/Framework64/v4.0.30319/csc.exe'}
if(!(Test-Path -LiteralPath $Compiler)){throw 'Install .NET Framework 4.8 or pass -Compiler.'}
& (Join-Path $PSScriptRoot 'tests/check.ps1') -Compiler $Compiler
$work=[IO.Directory]::CreateDirectory((Join-Path ([IO.Path]::GetTempPath()) ('rm-desktop-build-'+[guid]::NewGuid()))).FullName
$name='RM'+[char]0x63A7+[char]0x5236+[char]0x7535+[char]0x8111+[char]0x7248+'.exe'
$exe=Join-Path $work $name
$src=@(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src') -Filter '*.cs' -File -Recurse | Sort-Object FullName | ForEach-Object FullName)
& $Compiler /nologo /utf8output /target:winexe /optimize+ /platform:anycpu ("/out:"+$exe) /r:System.dll /r:System.Core.dll /r:System.Drawing.dll /r:System.Windows.Forms.dll @src
if($LASTEXITCODE){throw 'Desktop build failed'}
$out=[IO.Directory]::CreateDirectory((Join-Path $PSScriptRoot 'release/8.1')).FullName
[IO.File]::Copy($exe,(Join-Path $out $name),$true)
$readme=Join-Path $PSScriptRoot 'README.md'
if(Test-Path -LiteralPath $readme){
    $releaseNotes=[IO.File]::ReadAllText($readme).Replace('](src/README.md)','](../../src/README.md)').Replace('](../docs/','](../../../docs/')
    [IO.File]::WriteAllText((Join-Path $out 'README.md'),$releaseNotes,[Text.UTF8Encoding]::new($false))
}
$record=[ordered]@{version='8.1';platform='Windows .NET Framework 4.8';label='RM Desktop Control';compatibleFirmware='Base5-Car-PCB1103 (bus or PWM), Q8 capability 0x132/0x131';files=@()}
foreach($file in @($name,'README.md')){
    $path=Join-Path $out $file
    $record.files+=@{name=$file;bytes=(Get-Item -LiteralPath $path).Length;sha256=(Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash}
}
[IO.File]::WriteAllText((Join-Path $out 'manifest.json'),($record|ConvertTo-Json -Depth 5),[Text.UTF8Encoding]::new($false))
Write-Output ('Desktop executable: '+(Join-Path $out $name))
