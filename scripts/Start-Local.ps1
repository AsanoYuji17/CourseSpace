[CmdletBinding()]
param([int]$Port = 8080, [switch]$Build)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
& "$PSScriptRoot/Setup-LocalTools.ps1"
Push-Location $projectRoot
try {
    $jar = Join-Path $projectRoot 'target/course-website-0.0.1-SNAPSHOT.jar'
    if ($Build -or -not (Test-Path -LiteralPath $jar)) {
        & "$projectRoot/mvnw.cmd" -B -ntp -DskipTests package
        if ($LASTEXITCODE -ne 0) { throw 'Maven build failed.' }
    }
    # Run a copy so Windows does not lock Maven's build output during the next module.
    $runtimeDirectory = Join-Path $projectRoot '.tools/run'
    New-Item -ItemType Directory -Path $runtimeDirectory -Force | Out-Null
    $runtimeJar = Join-Path $runtimeDirectory 'course-website.jar'
    Copy-Item -LiteralPath $jar -Destination $runtimeJar -Force
    & java "-Djava.library.path=$projectRoot/.tools/sqljdbc" "-Djdk.net.unixdomain.tmpdir=$projectRoot/.tools/tmp" -jar $runtimeJar "--server.port=$Port"
    if ($LASTEXITCODE -ne 0) { throw "Application exited with code $LASTEXITCODE." }
} finally { Pop-Location }
