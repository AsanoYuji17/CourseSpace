[CmdletBinding()]
param([ValidateSet('probe','init')][string]$Action = 'probe')
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
& "$PSScriptRoot/Setup-LocalTools.ps1"
Push-Location $projectRoot
try {
    & java "-Djava.library.path=$projectRoot/.tools/sqljdbc" --class-path "$projectRoot/.tools/sqljdbc/mssql-jdbc-12.8.1.jre11.jar" "$PSScriptRoot/java/DatabaseTool.java" $Action
    if ($LASTEXITCODE -ne 0) { throw "Database $Action failed (exit $LASTEXITCODE)." }
} finally { Pop-Location }
