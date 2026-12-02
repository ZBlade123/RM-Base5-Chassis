$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$xml=New-Object Xml.XmlDocument
$xml.Load((Join-Path $PSScriptRoot 'keil.template.xml'))
$files=$xml.Project.Targets.Target.SelectSingleNode("Groups/Group[1]/Files")
$pb=$files.SelectSingleNode("File[FileName='board-pb10.c']")
$options=$xml.CreateElement('FileOption');$options.InnerXml='<CommonProperty><IncludeInBuild>1</IncludeInBuild></CommonProperty>';[void]$pb.AppendChild($options)
$pa=$pb.CloneNode($true);$pa.FileName='board-pa15.c';$pa.FilePath='.\firmware\board-pa15.c';$pa.FileOption.CommonProperty.IncludeInBuild='0';[void]$files.AppendChild($pa)
$alt=$xml.Project.Targets.Target.CloneNode($true)
$alt.TargetName='RR-PA15'
$alt.TargetOption.TargetCommonOption.OutputDirectory='.\keil-out\PA15\'
$alt.TargetOption.TargetCommonOption.ListingPath='.\keil-out\PA15\'
$alt.TargetOption.TargetCommonOption.OutputName='Base5-RR-PA15'
$alt.SelectSingleNode(".//File[FileName='board-pb10.c']").FileOption.CommonProperty.IncludeInBuild='0'
$alt.SelectSingleNode(".//File[FileName='board-pa15.c']").FileOption.CommonProperty.IncludeInBuild='1'
[void]$xml.Project.Targets.AppendChild($alt)
$settings=New-Object Xml.XmlWriterSettings
$settings.Encoding=New-Object Text.UTF8Encoding($false)
$settings.Indent=$true
function Save-ProjectXml($doc,$name){
    $writer=[Xml.XmlWriter]::Create((Join-Path $root $name),$settings)
    try {$doc.Save($writer)} finally {$writer.Dispose()}
}
function Set-DapOptions($stem,$names){
    $path=Join-Path $root ($stem+'.uvoptx'); $opts=New-Object Xml.XmlDocument
    $defaults=New-Object Xml.XmlDocument; $defaults.Load((Join-Path $PSScriptRoot 'dap.template.xml'))
    if(Test-Path -LiteralPath $path){$opts.Load($path)}else{$opts.LoadXml($defaults.OuterXml);[void]$opts.DocumentElement.RemoveChild($opts.ProjectOpt.Target)}
    foreach($n in $names){
        $node=$opts.SelectSingleNode("/ProjectOpt/Target[TargetName='$n']")
        if(!$node){$node=$opts.ImportNode($defaults.ProjectOpt.Target,$true); $node.TargetName=$n; [void]$opts.DocumentElement.InsertBefore($node,$opts.SelectSingleNode('/ProjectOpt/Group'))}
        $o=$node.TargetOption; $o.DebugOpt.uSim='0';$o.DebugOpt.uTrg='1';$o.DebugOpt.nTsel='3';$o.DebugOpt.pMon='BIN\CMSIS_AGDI.dll';$o.OPTTT.RunSim='0';$o.OPTTT.RunTarget='1'
        $registry=$o.SelectSingleNode('TargetDriverDllRegistry'); if(!$registry){$registry=$opts.CreateElement('TargetDriverDllRegistry');[void]$o.InsertAfter($registry,$o.SelectSingleNode('DebugOpt'))}
        if(!$registry.SelectSingleNode("SetRegEntry[Key='CMSIS_AGDI']")){$r=$opts.ImportNode($defaults.ProjectOpt.Target.TargetOption.TargetDriverDllRegistry.SetRegEntry,$true);$r.Number=[string](@($registry.SelectNodes('SetRegEntry')).Count);[void]$registry.AppendChild($r)}
    }
    Save-ProjectXml $opts ($stem+'.uvoptx')
}
# Preserve any other choices already saved by the IDE in the legacy project.
$legacy=Join-Path $root 'RM-Base-V5.uvprojx'
if(Test-Path -LiteralPath $legacy){
    $existing=New-Object Xml.XmlDocument; $existing.Load($legacy)
    foreach($t in $existing.Project.Targets.Target){$o=$t.TargetOption;$replacement=$existing.ImportNode($xml.Project.Targets.Target[0].TargetOption.DllOption,$true);$old=$o.SelectSingleNode('DllOption');if($old){[void]$o.ReplaceChild($replacement,$old)}else{[void]$o.InsertAfter($replacement,$o.TargetCommonOption)}}
    Save-ProjectXml $existing 'RM-Base-V5.uvprojx'
}else{Save-ProjectXml $xml 'RM-Base-V5.uvprojx'}
Set-DapOptions 'RM-Base-V5' @('RR-PB10','RR-PA15')

$legacyDoc=New-Object Xml.XmlDocument;$legacyDoc.Load($legacy)
foreach($target in $legacyDoc.Project.Targets.Target){
    $mode=if($target.TargetName -eq 'RR-PB10'){1}else{2}
    $target.TargetOption.TargetArmAds.Cads.VariousControls.Define="CAR_EXT=1,GIMBAL_MODE=$mode"
    $groups=$target.SelectSingleNode('Groups')
    foreach($unit in 'car','gimbal','shooter','carhw'){
        if(!$target.SelectSingleNode(".//File[FileName='$unit.c']")){
            $g=$legacyDoc.CreateElement('Group');$g.InnerXml="<GroupName>Vehicle $unit</GroupName><Files><File><FileName>$unit.c</FileName><FileType>1</FileType><FilePath>.\firmware\$unit.c</FilePath></File></Files>"
            [void]$groups.AppendChild($g)
        }
    }
    $target.TargetOption.TargetCommonOption.OutputName="Base5-Car-$($target.TargetName)"
}
Save-ProjectXml $legacyDoc 'RM-Base-V5.uvprojx'

$native=New-Object Xml.XmlDocument;$native.Load((Join-Path $PSScriptRoot 'keil.template.xml'))
$t=$native.Project.Targets.Target; $t.TargetName='PCB1103';$common=$t.TargetOption.TargetCommonOption
$common.OutputDirectory='.\keil-out\PCB1103\';$common.ListingPath=$common.OutputDirectory;$common.OutputName='Base5-Car-PCB1103'
$t.TargetOption.TargetArmAds.Cads.VariousControls.Define='CAR_EXT=1,GIMBAL_MODE=2'
$f=$t.SelectSingleNode(".//File[FileName='board-pb10.c']");$f.FileName='board-pcb1103.c';$f.FilePath='.\firmware\board-pcb1103.c'
Save-ProjectXml $native 'RM-Base-V5-PCB1103.uvprojx'
Set-DapOptions 'RM-Base-V5-PCB1103' @('PCB1103')

$t.TargetName='PCB1103-PWM'
$common.OutputName='Base5-Car-PCB1103-PWM'
$t.TargetOption.TargetArmAds.Cads.VariousControls.Define='CAR_EXT=1,GIMBAL_MODE=1'
Save-ProjectXml $native 'RM-Base-V5-PCB1103-PWM.uvprojx'
Set-DapOptions 'RM-Base-V5-PCB1103-PWM' @('PCB1103-PWM')

# Diagnostic images ship as their own one-target projects: a single target keeps
# Keil from merging every file group, and Download then flashes exactly that image.
function New-DiagProject($targetName,$output,$files){
    $doc=New-Object Xml.XmlDocument
    $doc.Load((Join-Path $root 'firmware\keil.template.xml'))
    $t=$doc.SelectSingleNode('/Project/Targets/Target')
    $t.TargetName=$targetName
    $opt=$t.TargetOption.TargetCommonOption
    $opt.OutputDirectory=".\keil-out\$targetName\"
    $opt.ListingPath=$opt.OutputDirectory
    $opt.OutputName=$output
    $groups=$t.SelectSingleNode('Groups')
    while($groups.HasChildNodes){[void]$groups.RemoveChild($groups.FirstChild)}
    $g=$doc.CreateElement('Group')
    $gn=$doc.CreateElement('GroupName'); $gn.InnerText="$targetName image"; [void]$g.AppendChild($gn)
    $fs=$doc.CreateElement('Files')
    foreach($f in $files){
        $node=$doc.CreateElement('File')
        $a=$doc.CreateElement('FileName'); $a.InnerText=$f[0]; [void]$node.AppendChild($a)
        $b=$doc.CreateElement('FileType'); $b.InnerText=$f[2]; [void]$node.AppendChild($b)
        $d=$doc.CreateElement('FilePath'); $d.InnerText=$f[1]; [void]$node.AppendChild($d)
        [void]$fs.AppendChild($node)
    }
    [void]$g.AppendChild($fs)
    [void]$groups.AppendChild($g)
    Save-ProjectXml $doc "RM-Base-$targetName.uvprojx"
}
New-DiagProject 'Echo' 'Base5-Echo' @(@('startup.s','.\firmware\startup.s','2'),@('board-echo.c','.\firmware\board-echo.c','1'))
Set-DapOptions 'RM-Base-Echo' @('Echo')
New-DiagProject 'LinkCheck' 'PCB1103-LinkCheck' @(@('startup.s','.\firmware\startup.s','2'),@('diag.c','.\bluetooth-check\firmware\diag.c','1'),@('main.c','.\bluetooth-check\firmware\main.c','1'))
Set-DapOptions 'RM-Base-LinkCheck' @('LinkCheck')
