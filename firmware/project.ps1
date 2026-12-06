param([switch]$AlternativeProfiles,[switch]$Diagnostics,[switch]$DebugOptions)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$settings=New-Object Xml.XmlWriterSettings
$settings.Encoding=New-Object Text.UTF8Encoding($false)
$settings.Indent=$true

function Save-ProjectXml($doc,$name){
    $writer=[Xml.XmlWriter]::Create((Join-Path $root $name),$settings)
    try {$doc.Save($writer)} finally {$writer.Dispose()}
}

# Existing projects keep IDE, compiler, debugger and download settings.
# Only add the application source required by the new board/application split.
function Save-FirmwareProject($defaults,$stem){
    $path=Join-Path $root ($stem+'.uvprojx')
    $doc=New-Object Xml.XmlDocument
    if(Test-Path -LiteralPath $path){$doc.Load($path)}else{$doc.LoadXml($defaults.OuterXml)}
    $changed=!(Test-Path -LiteralPath $path)
    foreach($target in $doc.Project.Targets.Target){
        if($stem -eq 'RM-Base-V5-PCB1103'){
            if($target.TargetOption.TargetCommonOption.OutputName -ne 'Base5-Car-PCB1103-H1H3'){
                $target.TargetOption.TargetCommonOption.OutputName='Base5-Car-PCB1103-H1H3'
                $changed=$true
            }
            $controls=$target.TargetOption.TargetArmAds.Cads.VariousControls
            $defines=[string]$controls.Define
            if($defines -notmatch '(^|[,;\s])GIMBAL_H1H3=1($|[,;\s])'){
                $defines=[regex]::Replace($defines,'(^|[,;\s])GIMBAL_H1H3=\d+','$1').Trim(',',';',' ')
                $controls.Define=$defines+',GIMBAL_H1H3=1'
                $changed=$true
            }
            if(!$target.SelectSingleNode(".//File[FileName='gimbal_bus.c']")){
                $group=$doc.CreateElement('Group')
                $group.InnerXml='<GroupName>H1 H3 bus driver</GroupName><Files><File><FileName>gimbal_bus.c</FileName><FileType>1</FileType><FilePath>.\firmware\gimbal_bus.c</FilePath></File><File><FileName>gimbal_bus.h</FileName><FileType>5</FileType><FilePath>.\firmware\gimbal_bus.h</FilePath></File></Files>'
                [void]$target.Groups.AppendChild($group)
                $changed=$true
            }
        }
        if(!$target.SelectSingleNode(".//File[FileName='app.c']")){
            $group=$doc.CreateElement('Group')
            $group.InnerXml='<GroupName>Application</GroupName><Files><File><FileName>app.c</FileName><FileType>1</FileType><FilePath>.\firmware\app.c</FilePath></File><File><FileName>app.h</FileName><FileType>5</FileType><FilePath>.\firmware\app.h</FilePath></File><File><FileName>board.h</FileName><FileType>5</FileType><FilePath>.\firmware\board.h</FilePath></File></Files>'
            [void]$target.Groups.AppendChild($group)
            $changed=$true
        }
    }
    if($changed){Save-ProjectXml $doc ($stem+'.uvprojx')}
}

function Ensure-DapOptions($stem,$names){
    if(!$DebugOptions){return}
    $path=Join-Path $root ($stem+'.uvoptx')
    if(Test-Path -LiteralPath $path){return}
    $doc=New-Object Xml.XmlDocument
    $doc.Load((Join-Path $PSScriptRoot 'dap.template.xml'))
    $original=$doc.ProjectOpt.Target.CloneNode($true)
    [void]$doc.DocumentElement.RemoveChild($doc.ProjectOpt.Target)
    foreach($name in $names){
        $node=$original.CloneNode($true)
        $node.TargetName=$name
        [void]$doc.DocumentElement.InsertBefore($node,$doc.SelectSingleNode('/ProjectOpt/Group'))
    }
    Save-ProjectXml $doc ($stem+'.uvoptx')
}

function New-Profile($name,$output,$board,$mode,$folder){
    $doc=New-Object Xml.XmlDocument
    $doc.Load((Join-Path $PSScriptRoot 'keil.template.xml'))
    $target=$doc.Project.Targets.Target
    $target.TargetName=$name
    $common=$target.TargetOption.TargetCommonOption
    $common.OutputDirectory=".\keil-out\$folder\"
    $common.ListingPath=$common.OutputDirectory
    $common.OutputName=$output
    $target.TargetOption.TargetArmAds.Cads.VariousControls.Define="CAR_EXT=1,GIMBAL_MODE=$mode"
    $file=$target.SelectSingleNode(".//File[FileName='board-pb10.c']")
    $file.FileName=$board
    $file.FilePath=".\firmware\$board"
    return ,$doc
}

if($AlternativeProfiles){
$legacy=New-Profile 'RR-PB10' 'Base5-Car-RR-PB10' 'board-pb10.c' 1 'PB10'
$pa=New-Profile 'RR-PA15' 'Base5-Car-RR-PA15' 'board-pa15.c' 2 'PA15'
[void]$legacy.Project.Targets.AppendChild($legacy.ImportNode($pa.Project.Targets.Target,$true))
# Keil merges file lists across targets. Explicit exclusions prevent both
# board wrappers from being linked into a fresh legacy target at once.
foreach($target in $legacy.Project.Targets.Target){
    $selected=if($target.TargetName -eq 'RR-PB10'){'board-pb10.c'}else{'board-pa15.c'}
    $files=$target.SelectSingleNode(".//File[FileName='$selected']/..")
    foreach($board in 'board-pb10.c','board-pa15.c'){
        $file=$files.SelectSingleNode("File[FileName='$board']")
        if(!$file){
            $file=$legacy.CreateElement('File')
            $file.InnerXml="<FileName>$board</FileName><FileType>1</FileType><FilePath>.\firmware\$board</FilePath>"
            [void]$files.AppendChild($file)
        }
        $include=if($board -eq $selected){1}else{0}
        $option=$legacy.CreateElement('FileOption')
        $option.InnerXml="<CommonProperty><IncludeInBuild>$include</IncludeInBuild></CommonProperty>"
        [void]$file.AppendChild($option)
    }
}
Save-FirmwareProject $legacy 'RM-Base-V5'
Ensure-DapOptions 'RM-Base-V5' @('RR-PB10','RR-PA15')
}

$bus=New-Profile 'PCB1103' 'Base5-Car-PCB1103' 'board-pcb1103.c' 2 'PCB1103'
Save-FirmwareProject $bus 'RM-Base-V5-PCB1103'
Ensure-DapOptions 'RM-Base-V5-PCB1103' @('PCB1103')
if($AlternativeProfiles){
$pwm=New-Profile 'PCB1103-PWM' 'Base5-Car-PCB1103-PWM' 'board-pcb1103.c' 1 'PCB1103'
Save-FirmwareProject $pwm 'RM-Base-V5-PCB1103-PWM'
Ensure-DapOptions 'RM-Base-V5-PCB1103-PWM' @('PCB1103-PWM')
}

# Diagnostic projects have their own main and must not link app.c.
function Ensure-DiagProject($name,$output,$files){
    $stem="RM-Base-$name"
    if(!(Test-Path -LiteralPath (Join-Path $root ($stem+'.uvprojx')))){
        $doc=New-Profile $name $output 'board-pb10.c' 2 $name
        $target=$doc.Project.Targets.Target
        $target.TargetOption.TargetArmAds.Cads.VariousControls.Define=''
        $groups=$target.Groups
        $groups.RemoveAll()
        $group=$doc.CreateElement('Group')
        $group.InnerXml="<GroupName>$name image</GroupName><Files />"
        foreach($file in $files){
            $node=$doc.CreateElement('File')
            $node.InnerXml="<FileName>$($file[0])</FileName><FileType>$($file[2])</FileType><FilePath>$($file[1])</FilePath>"
            [void]$group.SelectSingleNode('Files').AppendChild($node)
        }
        [void]$groups.AppendChild($group)
        Save-ProjectXml $doc ($stem+'.uvprojx')
    }
    Ensure-DapOptions $stem @($name)
}
if($Diagnostics){
    Ensure-DiagProject 'Echo' 'Base5-Echo' @(@('startup.s','.\firmware\startup.s','2'),@('board-echo.c','.\firmware\board-echo.c','1'))
    Ensure-DiagProject 'LinkCheck' 'PCB1103-LinkCheck' @(@('startup.s','.\firmware\startup.s','2'),@('diag.c','.\bluetooth-check\firmware\diag.c','1'),@('main.c','.\bluetooth-check\firmware\main.c','1'))
}
