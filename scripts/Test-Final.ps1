[CmdletBinding()]
param([switch]$SkipBuild)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$output=Join-Path $projectRoot 'docs/evidence/final'
New-Item -ItemType Directory -Path $output -Force | Out-Null
Push-Location $projectRoot
try {
    if(-not $SkipBuild) {
        & "$PSScriptRoot/Setup-LocalTools.ps1"
        & "$projectRoot/mvnw.cmd" -o -B -ntp clean verify
        if($LASTEXITCODE -ne 0){throw 'Offline clean build or real SQL Server/HTTP tests failed.'}
    }
    $jar=Join-Path $projectRoot 'target/course-website-0.0.1-SNAPSHOT.jar'
    if(-not (Test-Path -LiteralPath $jar)){throw 'Packaged JAR is missing; run without -SkipBuild.'}
    $reports=@(Get-ChildItem "$projectRoot/target/failsafe-reports/TEST-*.xml")
    if($reports.Count -eq 0){throw 'Integration results are missing; run without -SkipBuild.'}
    $suites=@();$total=0;$failures=0;$errors=0;$skipped=0
    foreach($file in $reports) {
        [xml]$xml=Get-Content -LiteralPath $file.FullName -Raw
        $suite=$xml.testsuite
        $total += [int]$suite.tests;$failures += [int]$suite.failures;$errors += [int]$suite.errors;$skipped += [int]$suite.skipped
        $suites += [ordered]@{suite=$suite.name;tests=[int]$suite.tests;failures=[int]$suite.failures;errors=[int]$suite.errors;skipped=[int]$suite.skipped;cases=@($suite.testcase | ForEach-Object {$_.name})}
    }
    if($failures -ne 0 -or $errors -ne 0 -or $skipped -ne 0){throw 'Integration results contain failures, errors or skips.'}
    $integration=[ordered]@{recordedAt=[DateTimeOffset]::Now.ToString('o');baseCommit=(& git rev-parse --short HEAD);command='mvnw.cmd -o -B -ntp clean verify';tests=$total;failures=$failures;errors=$errors;skipped=$skipped;suites=$suites;jarSha256=(Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash.ToLowerInvariant()}
    $integration | ConvertTo-Json -Depth 7 | Set-Content -LiteralPath "$output/integration-result.json" -Encoding UTF8
    & "$PSScriptRoot/Test-Browser.ps1" -Final
    if(-not $?){throw 'Final browser verification failed.'}
    & "$PSScriptRoot/Test-BackupRestore.ps1"
    if(-not $?){throw 'Backup/restore verification failed.'}
    & "$PSScriptRoot/Write-FinalReceipt.ps1"
    if(-not $?){throw 'Final environment receipt failed.'}
    $browserGroups=0
    foreach($file in Get-ChildItem "$output/regression" -Recurse -Filter '*result.json') {
        $result=Get-Content -LiteralPath $file.FullName -Raw | ConvertFrom-Json
        if($result.failed -ne 0){throw "Browser result failed: $($file.Name)"}
        $browserGroups += $result.passed
    }
    $journey=Get-Content "$output/journey/final-journey-result.json" -Raw | ConvertFrom-Json
    $restore=Get-Content "$output/backup-restore-result.json" -Raw | ConvertFrom-Json
    $restoreBrowser=Get-Content "$output/restored/restored-browser-result.json" -Raw | ConvertFrom-Json
    if($journey.failed -ne 0 -or -not $restore.passed -or -not $restore.restoredDatabaseCleaned -or $restoreBrowser.failed -ne 0){throw 'Final journey or restore verification failed.'}
    [ordered]@{recordedAt=[DateTimeOffset]::Now.ToString('o');passed=$true;baseCommit=$integration.baseCommit;jarSha256=$integration.jarSha256;integrationTests=$total;regressionBrowserGroups=$browserGroups;integratedJourneyGroups=$journey.passed;restoredBrowserGroups=$restoreBrowser.passed;backupPath=$restore.backupPath;backupSha256=$restore.backupSha256;restoreDatabaseCleaned=$restore.restoredDatabaseCleaned;limitations=@('Physical network adapter was not disconnected.','Only this Windows computer, Chrome and SQL Server 17 instance were tested.','Personal course-design report was not supplied for a full text consistency check.')} | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath "$output/final-result.json" -Encoding UTF8
    Write-Host "Final verification passed: $total integration tests; $browserGroups regression, $($journey.passed) integrated journey and $($restoreBrowser.passed) restored-database browser groups."
} finally {Pop-Location}
