[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$destination = Join-Path $projectRoot '.tools/sqljdbc'
New-Item -ItemType Directory -Path $destination -Force | Out-Null
New-Item -ItemType Directory -Path (Join-Path $projectRoot '.tools/tmp') -Force | Out-Null
$artifacts = @(
    @{Name='mssql-jdbc_auth-12.8.1.x64.dll'; Url='https://repo.maven.apache.org/maven2/com/microsoft/sqlserver/mssql-jdbc_auth/12.8.1.x64/mssql-jdbc_auth-12.8.1.x64.dll'; Hash='9a92363a42db34e9f27cedffe18b139d7bb6c93495cb8338f7f8dbb93f3ae538'},
    @{Name='mssql-jdbc-12.8.1.jre11.jar'; Url='https://repo.maven.apache.org/maven2/com/microsoft/sqlserver/mssql-jdbc/12.8.1.jre11/mssql-jdbc-12.8.1.jre11.jar'; Hash='e6933c0711e598a224060e52ed31392f720a4a7664e85d8ae37c52a85b67ebb0'}
)
foreach ($artifact in $artifacts) {
    $path = Join-Path $destination $artifact.Name
    if (-not (Test-Path -LiteralPath $path)) {
        Invoke-WebRequest -UseBasicParsing -Uri $artifact.Url -OutFile $path
    }
    if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ne $artifact.Hash) {
        throw "Checksum mismatch: $path. Remove this file and rerun setup."
    }
}
Write-Host 'JDBC driver and Windows x64 authentication library are ready.'
