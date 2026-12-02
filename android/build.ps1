param([string]$Jdk,[string]$Sdk,[string]$BuildTools='34.0.0')
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
. (Join-Path $root 'tools/BuildPaths.ps1')
$Jdk=Resolve-BuildJdk $Jdk
$Sdk=Resolve-BuildSdk $Sdk
$release=[IO.Directory]::CreateDirectory((Join-Path $root 'release')).FullName
$work=[IO.Directory]::CreateDirectory((Join-Path ([IO.Path]::GetTempPath()) ('base5-android-'+[guid]::NewGuid().ToString('N')))).FullName
$classes=[IO.Directory]::CreateDirectory((Join-Path $work 'classes')).FullName
$dex=[IO.Directory]::CreateDirectory((Join-Path $work 'dex')).FullName
$platform=Join-Path $Sdk 'platforms\android-34\android.jar'
$bt=Join-Path $Sdk "build-tools\$BuildTools"
function RunTool([string]$exe,[string[]]$arguments) { & $exe @arguments; if($LASTEXITCODE -ne 0){throw "$([IO.Path]::GetFileName($exe)) failed: $LASTEXITCODE"} }
$sources=@(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src') -Filter '*.java' -Recurse | ForEach-Object FullName)
RunTool (Join-Path $Jdk 'bin\javac.exe') (@('--release','8','-encoding','UTF-8','-cp',$platform,'-d',$classes)+$sources)
$pack=Join-Path $work 'classes.jar'; RunTool (Join-Path $Jdk 'bin\jar.exe') @('cf',$pack,'-C',$classes,'.')
$java=Join-Path $Jdk 'bin\java.exe'
RunTool $java @('-cp',(Join-Path $bt 'lib\d8.jar'),'com.android.tools.r8.D8','--min-api','23','--lib',$platform,'--output',$dex,$pack)
$raw=Join-Path $work 'unsigned.apk'; $manifest=Join-Path $work 'AndroidManifest.xml'; Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'AndroidManifest.xml') -Destination $manifest
RunTool (Join-Path $bt 'aapt2.exe') @('link','-I',$platform,'--manifest',$manifest,'-o',$raw)
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip=[IO.Compression.ZipFile]::Open($raw,'Update'); try { [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,(Join-Path $dex 'classes.dex'),'classes.dex') } finally {$zip.Dispose()}
$aligned=Join-Path $work 'aligned.apk'; RunTool (Join-Path $bt 'zipalign.exe') @('-f','4',$raw,$aligned)
# Local signing identity: never distribute its keystore or password with the project.
$keyDir=[IO.Directory]::CreateDirectory((Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'RMBaseStandalone\signing')).FullName
$ks=Join-Path $keyDir 'base5.p12'; $passFile=Join-Path $keyDir 'base5.pass'
if(!(Test-Path -LiteralPath $ks) -and !(Test-Path -LiteralPath $passFile)){
    $keyBytes=New-Object byte[] 32; $rng=[Security.Cryptography.RandomNumberGenerator]::Create();try{$rng.GetBytes($keyBytes)}finally{$rng.Dispose()}
    [IO.File]::WriteAllText($passFile,[Convert]::ToBase64String($keyBytes),[Text.Encoding]::ASCII)
    RunTool (Join-Path $Jdk 'bin\keytool.exe') @('-genkeypair','-keystore',$ks,'-storetype','PKCS12','-storepass:file',$passFile,'-alias','base5','-keyalg','RSA','-keysize','3072','-validity','10000','-dname','CN=Base5 Local App')
}
if(!(Test-Path -LiteralPath $ks) -or !(Test-Path -LiteralPath $passFile)){throw 'Incomplete local signing identity; preserve it and restore its matching file.'}
$signed=Join-Path $work 'Base5.apk'; $signer=Join-Path $bt 'lib\apksigner.jar'
RunTool $java @('-jar',$signer,'sign','--ks',$ks,'--ks-key-alias','base5','--ks-pass',("file:"+$passFile),'--v4-signing-enabled','false','--out',$signed,$aligned)
RunTool $java @('-jar',$signer,'verify','--verbose',$signed)
RunTool (Join-Path $bt 'zipalign.exe') @('-c','4',$signed)
Copy-Item -LiteralPath $signed -Destination (Join-Path $release 'RM-Base-V5.apk')
$app=[xml](Get-Content -LiteralPath (Join-Path $PSScriptRoot 'AndroidManifest.xml') -Encoding UTF8 -Raw)
$label=[string]$app.manifest.application.label
Copy-Item -LiteralPath $signed -Destination (Join-Path $release ($label+'.apk'))
