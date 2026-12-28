[CmdletBinding()]
param()
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$output=Join-Path $projectRoot 'docs/evidence/final'
New-Item -ItemType Directory -Path $output -Force | Out-Null
$server=if($env:COURSE_DB_SERVER){$env:COURSE_DB_SERVER}else{'127.0.0.1:1433'}
$adoServer=$server -replace ':(\d+)$',',$1'
Push-Location $projectRoot
try {
    $probe=@(& "$PSScriptRoot/Database.ps1" probe)
    if($LASTEXITCODE -ne 0){throw 'JDBC probe failed.'}
    $connection=[System.Data.SqlClient.SqlConnection]::new("Server=$adoServer;Database=course_website_demo;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
    try {
        $connection.Open();$command=$connection.CreateCommand()
        $command.CommandText="SELECT (SELECT COUNT(*) FROM sys.tables) AS table_count,(SELECT COUNT(*) FROM sys.foreign_keys) AS foreign_key_count,(SELECT COUNT(*) FROM sys.check_constraints) AS check_constraint_count,(SELECT COUNT(*) FROM dbo.accounts) AS account_count,(SELECT COUNT(*) FROM dbo.teaching_classes) AS class_count,(SELECT COUNT(*) FROM dbo.chapters) AS chapter_count,(SELECT COUNT(*) FROM dbo.enrollments) AS enrollment_count,(SELECT COUNT(*) FROM dbo.enrollments WHERE final_grade IS NULL) AS unrecorded_grade_count,(SELECT COUNT(*) FROM dbo.enrollments WHERE final_grade=0) AS zero_grade_count,(SELECT COUNT(*) FROM dbo.enrollments WHERE final_grade=100) AS full_grade_count,(SELECT COUNT(*) FROM sys.databases WHERE name LIKE 'course_website_test[_]%' OR name LIKE 'course_website_restore_test[_]%') AS remaining_test_databases"
        $reader=$command.ExecuteReader();$reader.Read() | Out-Null
        $environment=[ordered]@{recordedAt=[DateTimeOffset]::Now.ToString('o');database='course_website_demo';baseCommit=(& git rev-parse --short HEAD)}
        for($index=0;$index -lt $reader.FieldCount;$index++){$environment[$reader.GetName($index)]=$reader.GetValue($index)}
        $reader.Close()
    } finally {$connection.Dispose()}
    $environment['listener']=@(Get-NetTCPConnection -State Listen -LocalPort 8080 -ErrorAction SilentlyContinue | Select-Object LocalAddress,LocalPort,OwningProcess)
    $environment['jdbcProbe']=@($probe | ForEach-Object {"$_"} | Where-Object {$_ -like 'JDBC read-only probe:*'})
    $environment['jarSha256']=(Get-FileHash target/course-website-0.0.1-SNAPSHOT.jar -Algorithm SHA256).Hash.ToLowerInvariant()
    if(Test-Path .tools/run/course-website.jar){$environment['runningJarSha256']=(Get-FileHash .tools/run/course-website.jar -Algorithm SHA256).Hash.ToLowerInvariant()}
    $guide=Get-ChildItem -LiteralPath $projectRoot -File -Filter '*.doc' | Where-Object {$_.Name -notlike '~$*'} | Select-Object -First 1
    if($guide){$environment['guideSha256']=(Get-FileHash -LiteralPath $guide.FullName -Algorithm SHA256).Hash.ToLowerInvariant()}
    $environment | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath "$output/environment-result.json" -Encoding UTF8
    $files=@()
    foreach($directory in @('src','scripts','sql','config','.mvn')) {
        $files += Get-ChildItem -LiteralPath (Join-Path $projectRoot $directory) -Recurse -File -Force | Where-Object {$_.Name -notlike 'application-local*'}
    }
    foreach($name in @('pom.xml','mvnw','mvnw.cmd','AGENTS.md')){$files+=Get-Item -LiteralPath (Join-Path $projectRoot $name)}
    $manifest=@($files | Sort-Object FullName | ForEach-Object {[ordered]@{path=$_.FullName.Substring($projectRoot.Length+1).Replace('\','/');bytes=$_.Length;sha256=(Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLowerInvariant()}})
    [ordered]@{recordedAt=[DateTimeOffset]::Now.ToString('o');baseCommit=$environment.baseCommit;scope='sources, tests, SQL, build/config and verification scripts; excludes local config, tools, build output, backups and screenshots';files=$manifest} | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath "$output/source-manifest.json" -Encoding UTF8
    Write-Host "Final environment and $($manifest.Count) source-file checksums recorded."
} finally {Pop-Location}
