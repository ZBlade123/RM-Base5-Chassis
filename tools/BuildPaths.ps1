# Shared Windows tool discovery. Explicit arguments override environment and PATH.
function Resolve-BuildPath([string]$Explicit,[string[]]$Candidates,[string]$Required,[string]$Hint) {
    if($Explicit){
        if(!(Test-Path -LiteralPath (Join-Path $Explicit $Required))){throw "Invalid tool directory '$Explicit': expected $Required. $Hint"}
        return (Get-Item -LiteralPath $Explicit).FullName
    }
    foreach($candidate in $Candidates){
        if($candidate -and (Test-Path -LiteralPath (Join-Path $candidate $Required))){return (Get-Item -LiteralPath $candidate).FullName}
    }
    throw "Tool not found: $Required. $Hint"
}
function Resolve-BuildJdk([string]$Value) {
    $candidates=@($env:JAVA_HOME)
    $javac=Get-Command javac.exe -ErrorAction SilentlyContinue
    if($javac){$candidates+=Split-Path (Split-Path $javac.Source)}
    foreach($parent in @('C:\AndroidBuild','C:\Program Files\Java','C:\Program Files\Eclipse Adoptium')){
        if(Test-Path -LiteralPath $parent){$candidates+=@(Get-ChildItem -LiteralPath $parent -Directory -Filter '*jdk*' | Sort-Object Name -Descending | ForEach-Object FullName)}
    }
    Resolve-BuildPath $Value $candidates 'bin\javac.exe' 'Install JDK 17; set JAVA_HOME or pass -Jdk.'
}
function Resolve-BuildSdk([string]$Value) {
    Resolve-BuildPath $Value @($env:ANDROID_SDK_ROOT,$env:ANDROID_HOME,(Join-Path $env:LOCALAPPDATA 'Android\Sdk'),'C:\AndroidBuild\sdk') 'platforms\android-34\android.jar' 'Install Android platform 34; set ANDROID_SDK_ROOT or pass -Sdk.'
}
function Resolve-BuildArm([string]$Value) {
    $candidates=@($env:ARMCC_BIN)
    $armcc=Get-Command armcc.exe -ErrorAction SilentlyContinue
    if($armcc){$candidates+=Split-Path $armcc.Source}
    $candidates+=@('C:\Keil_v5\ARM\ARMCC\bin','C:\Keil_v5\Core\ARM\ARMCC\bin','D:\keil5\Core\ARM\ARMCC\bin')
    Resolve-BuildPath $Value $candidates 'armcc.exe' 'Install ARM Compiler 5; set ARMCC_BIN or pass -CompilerBin/-Arm.'
}
