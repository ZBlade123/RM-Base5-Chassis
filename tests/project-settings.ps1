$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$scratch=[IO.Directory]::CreateDirectory((Join-Path ([IO.Path]::GetTempPath()) ('rm-project-test-'+[guid]::NewGuid().ToString('N')))).FullName
$firmwareDir=[IO.Directory]::CreateDirectory((Join-Path $scratch 'firmware')).FullName
foreach($name in 'project.ps1','keil.template.xml','dap.template.xml'){
    Copy-Item -LiteralPath (Join-Path $root "firmware/$name") -Destination $firmwareDir
}
$generate=Join-Path $firmwareDir 'project.ps1'
& $generate
$defaultProjects=@(Get-ChildItem -LiteralPath $scratch -Filter '*.uvprojx')
if($defaultProjects.Count -ne 1 -or $defaultProjects[0].Name -ne 'RM-Base-V5-PCB1103.uvprojx'){throw 'Default generation must contain only the H1 H3 driving project'}
if(@(Get-ChildItem -LiteralPath $scratch -Filter '*.uvoptx').Count){throw 'Default generation must not create local debugger state'}
& $generate -AlternativeProfiles -Diagnostics -DebugOptions
$projects=@(Get-ChildItem -LiteralPath $scratch -Filter '*.uvprojx')
if($projects.Count -ne 5){throw 'Fresh project generation count'}
foreach($project in $projects){
    $doc=[xml]([IO.File]::ReadAllText($project.FullName))
    foreach($target in $doc.Project.Targets.Target){
        $count=$target.SelectNodes(".//File[FileName='app.c']").Count
        $expected=if($project.BaseName -match 'Echo|LinkCheck'){0}else{1}
        if($count -ne $expected){throw "Incorrect application source count: $($project.Name)"}
    }
}

# Both wrappers must be listed, with exactly one enabled in each legacy target.
# Keil merges source lists across targets even when the XML lists only one.
$legacy=[xml]([IO.File]::ReadAllText((Join-Path $scratch 'RM-Base-V5.uvprojx')))
foreach($target in $legacy.Project.Targets.Target){
    $selected=if($target.TargetName -eq 'RR-PB10'){'board-pb10.c'}else{'board-pa15.c'}
    foreach($board in 'board-pb10.c','board-pa15.c'){
        $file=$target.SelectSingleNode(".//File[FileName='$board']")
        $expected=if($board -eq $selected){'1'}else{'0'}
        if(!$file -or $file.FileOption.CommonProperty.IncludeInBuild -ne $expected){
            throw "Board exclusion missing: $($target.TargetName), $board"
        }
    }
}

# Changing IDE/compiler settings must survive repeated project generation.
$settingPath=Join-Path $scratch 'RM-Base-V5-PCB1103.uvprojx'
$doc=[xml]([IO.File]::ReadAllText($settingPath))
$doc.Project.Targets.Target.TargetOption.TargetArmAds.Cads.Optim='2'
$doc.Save($settingPath)
if($doc.Project.Targets.Target.TargetOption.TargetArmAds.Cads.VariousControls.Define -notmatch 'GIMBAL_H1H3=1'){
    throw 'PCB1103 bus project must select H1/H3 wiring'
}
if($doc.SelectNodes(".//File[FileName='gimbal_bus.c']").Count -ne 1){throw 'H1/H3 DMA source missing'}
$before=@{}
Get-ChildItem -LiteralPath $scratch -File | ForEach-Object {$before[$_.Name]=(Get-FileHash -LiteralPath $_.FullName).Hash}
& $generate
Get-ChildItem -LiteralPath $scratch -File | ForEach-Object {
    if($before[$_.Name] -ne (Get-FileHash -LiteralPath $_.FullName).Hash){throw "Changed existing settings: $($_.Name)"}
}

# Simulate upgrading an existing project which does not yet include app.c.
$appFile=$doc.Project.Targets.Target.SelectSingleNode(".//File[FileName='app.c']")
[void]$appFile.ParentNode.RemoveChild($appFile)
$expectedOptions=$doc.Project.Targets.Target.TargetOption.OuterXml
$doc.Save($settingPath)
& $generate
$repaired=[xml]([IO.File]::ReadAllText($settingPath))
if($repaired.Project.Targets.Target.TargetOption.OuterXml -ne $expectedOptions){throw 'Migration changed target options'}
if($repaired.SelectNodes(".//File[FileName='app.c']").Count -ne 1){throw 'Migration did not restore application source'}
Write-Output 'PASS: five fresh Keil projects, diagnostic separation, repeatability and settings-preserving migration'
