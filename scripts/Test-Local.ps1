[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
& "$PSScriptRoot/Setup-LocalTools.ps1"
Push-Location $projectRoot
try {
    & "$projectRoot/mvnw.cmd" -B -ntp verify
    if ($LASTEXITCODE -ne 0) { throw 'Build or integration tests failed. See target/failsafe-reports.' }
} finally { Pop-Location }
