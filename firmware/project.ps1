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

$native=New-Object Xml.XmlDocument;$native.Load((Join-Path $PSScriptRoot 'keil.template.xml'))
$t=$native.Project.Targets.Target; $t.TargetName='PCB1103';$common=$t.TargetOption.TargetCommonOption
$common.OutputDirectory='.\keil-out\PCB1103\';$common.ListingPath=$common.OutputDirectory;$common.OutputName='Base5-PCB1103'
$f=$t.SelectSingleNode(".//File[FileName='board-pb10.c']");$f.FileName='board-pcb1103.c';$f.FilePath='.\firmware\board-pcb1103.c'
Save-ProjectXml $native 'RM-Base-V5-PCB1103.uvprojx'
Set-DapOptions 'RM-Base-V5-PCB1103' @('PCB1103')
