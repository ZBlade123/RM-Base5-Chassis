param([string]$Remote='origin',[string]$Branch='main')
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot)
try {
    # Authentication uses the user's Git credential manager or SSH configuration.
    # Review and commit explicitly before this helper; it never stages files.
    & git push -- $Remote $Branch
    if($LASTEXITCODE){throw "Git push failed ($LASTEXITCODE)"}
} finally {Pop-Location}
