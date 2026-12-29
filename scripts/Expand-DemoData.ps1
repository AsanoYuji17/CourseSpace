[CmdletBinding()]
param(
    [ValidateSet('Preview','Verify','Rehearse','Apply')][string]$Mode='Preview',
    [ValidatePattern('^course_website_demo$')][string]$Database,
    [string]$EvidenceDirectory
)
$ErrorActionPreference='Stop'
. "$PSScriptRoot/DemoData-Tools.ps1"
if ($Mode -eq 'Apply' -and -not $PSBoundParameters.ContainsKey('Database')) { throw 'Apply requires an explicit -Database course_website_demo.' }
if (-not $Database) { $Database='course_website_demo' }
$runId=[Guid]::NewGuid().ToString('N')
if (-not $EvidenceDirectory) { $EvidenceDirectory=Join-Path $script:DemoRoot ('docs/evidence/demo-expansion/'+$runId) }
$evidence=[IO.Path]::GetFullPath($EvidenceDirectory)
if (Test-Path -LiteralPath $evidence) { throw 'Evidence directory already exists; refusing to overwrite previous results.' }
New-Item -ItemType Directory -Path $evidence -Force | Out-Null
$result=[ordered]@{recordedAt=[DateTimeOffset]::Now.ToString('o');mode=$Mode;sourceDatabase=$Database;passed=$false;sourceCommitted=$false;sourceInserted=0;sourceUpdated=0;checks=@();temporaryDatabases=@();cleanedDatabases=@();historicalTimestampExceptions=3}
$source=$null
function Save-ExpansionResult {
    $result | ConvertTo-Json -Depth 18 | Set-Content -LiteralPath (Join-Path $evidence 'result.json') -Encoding UTF8
}
function Record-ExpansionCheck([string]$Name,$Details=$null) {
    $result.checks+=@([ordered]@{name=$Name;passed=$true;details=$Details})
    Write-Host "PASS: $Name"
    Save-ExpansionResult
}
function Start-ExpansionBrowser([string]$Catalog,[string]$Scenario,[string]$Label) {
    if ($Scenario -ne 'read' -and -not $script:DemoOwned.Contains($Catalog)) { throw 'Browser business mutations require an owned disposable copy.' }
    $jar=Join-Path $script:DemoRoot 'target/course-website-0.0.1-SNAPSHOT.jar'
    if (-not (Test-Path -LiteralPath $jar)) { throw 'Build the existing application before browser verification.' }
    $runtime=Join-Path $script:DemoRoot ('.tools/demo-expansion/'+$runId)
    New-Item -ItemType Directory -Path $runtime -Force | Out-Null
    $runtimeJar=Join-Path $runtime 'course-website.jar'
    if (-not (Test-Path -LiteralPath $runtimeJar)) { Copy-Item -LiteralPath $jar -Destination $runtimeJar }
    $listener=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0);$listener.Start();$port=$listener.LocalEndpoint.Port;$listener.Stop()
    $jdbc="jdbc:sqlserver://$script:DemoServer;databaseName=$Catalog;integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true;loginTimeout=5"
    $arguments=@("`"-Djava.library.path=$script:DemoRoot/.tools/sqljdbc`"","`"-Djdk.net.unixdomain.tmpdir=$script:DemoRoot/.tools/tmp`"",'-jar',"`"$runtimeJar`"","--server.port=$port","`"--spring.datasource.url=$jdbc`"")
    $process=$null;$previous=@{}
    foreach ($name in @('COURSE_EXPANSION_URL','COURSE_EXPANSION_DATABASE','COURSE_EXPANSION_SCENARIO','COURSE_EXPANSION_EVIDENCE','COURSE_DEMO_PASSWORD')) { $previous[$name]=[Environment]::GetEnvironmentVariable($name,'Process') }
    try {
        $process=Start-Process -FilePath (Get-Command java).Source -ArgumentList $arguments -WorkingDirectory $script:DemoRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $runtime "$Label.out.log") -RedirectStandardError (Join-Path $runtime "$Label.err.log")
        $env:COURSE_EXPANSION_URL="http://127.0.0.1:$port";$env:COURSE_EXPANSION_DATABASE=$Catalog;$env:COURSE_EXPANSION_SCENARIO=$Scenario
        $env:COURSE_EXPANSION_EVIDENCE=Join-Path $evidence $Label;$env:COURSE_DEMO_PASSWORD=Demo-Secret
        $deadline=[DateTime]::UtcNow.AddSeconds(45);$ready=$false
        while ([DateTime]::UtcNow -lt $deadline) {
            if ($process.HasExited) { throw "Owned application $Label exited during startup; inspect ignored runtime logs." }
            try { $response=Invoke-WebRequest "$env:COURSE_EXPANSION_URL/login" -UseBasicParsing -TimeoutSec 1;if($response.StatusCode -eq 200){$ready=$true;break} } catch { Start-Sleep -Milliseconds 200 }
        }
        if (-not $ready) { throw 'Owned application startup timed out.' }
        & node (Join-Path $PSScriptRoot 'expanded-demo-browser-check.mjs')
        if ($LASTEXITCODE -ne 0) { throw "Expanded demo browser scenario failed: $Scenario" }
        return (Get-Content -LiteralPath (Join-Path $env:COURSE_EXPANSION_EVIDENCE 'result.json') -Raw -Encoding UTF8 | ConvertFrom-Json)
    } finally {
        foreach ($name in $previous.Keys) { [Environment]::SetEnvironmentVariable($name,$previous[$name],'Process') }
        if ($process) { if (-not $process.HasExited) { Stop-Process -Id $process.Id -Force;$process.WaitForExit() };$process.Dispose() }
    }
}
try {
    $source=Demo-Connect $Database
    Demo-AssertOrigin $source
    Demo-Plan $source
    $result['before']=Demo-Summary $source
    $checks=Demo-Checks $source
    $complete=@($checks | Where-Object {-not $_.passed}).Count -eq 0
    $baseline=Demo-IsBaseline $source
    if (-not $complete -and -not $baseline) { throw 'Database differs from both approved baseline and full target. Source was not written.' }
    if (-not ($checks | Where-Object {$_.check_name -eq 'term_windows'}).passed) { throw 'Required open/closed term state differs. Source was not written.' }
    $result['classification']=if($complete){'already-expanded'}else{'approved-baseline'}
    $result['targetCounts']=[ordered]@{accounts=69;teachers=8;students=60;courses=6;terms=2;teaching_classes=12;chapters=30;enrollments=235}
    $result['targetChecks']=$checks
    $credentialCount=Demo-VerifyCredentials $source
    Record-ExpansionCheck 'preflight: protected original rows, schema, term state, local encryption and credentials' @{verifiedAccounts=$credentialCount}
    if ($Mode -eq 'Preview') {
        $result['passed']=$true
        Write-Host "Preview only: $($result.classification). No database transaction submitted."
    } elseif ($complete) {
        $result['after']=Demo-Summary $source
        $result['passed']=$true
        Record-ExpansionCheck 'complete target: read-only verification, zero inserts and updates' $checks
    } elseif ($Mode -eq 'Verify') { throw 'Verify expects the completed target; use Preview to inspect an initial baseline.' }
    else {
        $beforeSnapshot=$result.before.snapshot
        $result['backupBefore']=Demo-Backup $Database 'before'
        Save-ExpansionResult
        $copy=Demo-Restore $result.backupBefore
        $copyConnection=Demo-Connect $copy
        try {
            if (-not (Demo-Same (Demo-Snapshot $copyConnection) $beforeSnapshot)) { throw 'Restored pre-expansion copy differs from the preflight snapshot.' }
            Record-ExpansionCheck 'before backup: COPY_ONLY, checksum, VERIFYONLY, actual restore, CHECKDB, constraints and full data match' @{database=$copy}
            $expanded=Demo-Expand $copyConnection $beforeSnapshot
            $expandedSnapshot=Demo-Snapshot $copyConnection
            $again=Demo-Expand $copyConnection $expandedSnapshot
            if ($again.inserted -ne 0 -or $again.updated -ne 0 -or $again.committed -or -not (Demo-Same $expandedSnapshot (Demo-Snapshot $copyConnection))) { throw 'Repeated import changed completed data.' }
            Record-ExpansionCheck 'copy expansion: all target assertions and repeat-run full snapshot unchanged' @{database=$copy;first=$expanded;repeat=$again}
        } finally { $copyConnection.Dispose() }
        # A separate copy contains a deliberately occupied target account. It must be rejected unchanged.
        $conflict=Demo-Restore $result.backupBefore
        $conflictConnection=Demo-Connect $conflict
        try {
            Demo-Execute $conflictConnection "INSERT dbo.accounts(username,password_hash,role) SELECT N'T003',password_hash,'TEACHER' FROM dbo.accounts WHERE username=N'T001'"
            $conflictBefore=Demo-Snapshot $conflictConnection;$rejected=$false
            try { [void](Demo-Expand $conflictConnection $conflictBefore) } catch { if ($_.Exception.Message -notlike '*neither the approved baseline*') { throw };$rejected=$true }
            if (-not $rejected -or -not (Demo-Same $conflictBefore (Demo-Snapshot $conflictConnection))) { throw 'Conflicting import was not safely rejected.' }
            Record-ExpansionCheck 'occupied identifier: rejected without overwriting or partial additions' @{database=$conflict}
        } finally { $conflictConnection.Dispose() }
        # A real connection close after DML, before commit, exercises SQL Server rollback.
        $interrupted=Demo-Restore $result.backupBefore
        $interruptedConnection=Demo-Connect $interrupted
        try {
            $interruptedBefore=Demo-Snapshot $interruptedConnection;$rejected=$false
            try { [void](Demo-Expand $interruptedConnection $interruptedBefore 'Disconnect') } catch { if ($_.Exception.Message -notlike '*Intentional disposable-copy disconnect*') { throw };$rejected=$true }
            if (-not $rejected) { throw 'Disposable disconnect did not run.' }
        } finally { $interruptedConnection.Dispose() }
        $interruptedConnection=Demo-Connect $interrupted
        try {
            if (-not (Demo-Same $interruptedBefore (Demo-Snapshot $interruptedConnection))) { throw 'Connection interruption left partial business rows.' }
            Record-ExpansionCheck 'connection interruption: all DML and capacity updates rolled back' @{database=$interrupted}
        } finally { $interruptedConnection.Dispose() }
        $journey=Start-ExpansionBrowser $copy 'journey' 'journey'
        Record-ExpansionCheck 'browser journey on restored copy' $journey
        $race=Demo-Restore $result.backupBefore
        $raceConnection=Demo-Connect $race
        try { [void](Demo-Expand $raceConnection (Demo-Snapshot $raceConnection)) } finally { $raceConnection.Dispose() }
        $raceResult=Start-ExpansionBrowser $race 'race' 'race'
        $raceConnection=Demo-Connect $race
        try {
            $raceRows=Demo-Query $raceConnection "SELECT COUNT(*) FROM dbo.enrollments WHERE term_code=N'DEMO_OPEN' AND course_code=N'DB101' AND class_no=N'01'"
            if ([int]$raceRows.Rows[0][0] -ne 30) { throw 'Race final roster is not exactly 30.' }
        } finally { $raceConnection.Dispose() }
        Record-ExpansionCheck 'fresh-copy independent-session last-seat race: one success, final 30/30' $raceResult
        if (-not (Demo-Same $beforeSnapshot (Demo-Snapshot $source))) { throw 'Source changed during rehearsal. Source expansion refused.' }
        Record-ExpansionCheck 'source full snapshot unchanged throughout rehearsals'
        if ($Mode -eq 'Apply') {
            $sourceResult=Demo-Expand $source $beforeSnapshot
            # Save the commit flag immediately, even if a later backup/browser check fails.
            $result.sourceCommitted=$sourceResult.committed;$result.sourceInserted=$sourceResult.inserted;$result.sourceUpdated=$sourceResult.updated
            $result['sourceExpansion']=$sourceResult;Save-ExpansionResult
            Demo-Plan $source
            [void](Demo-AssertExpanded $source)
            $result['after']=Demo-Summary $source
            $afterSnapshot=$result.after.snapshot
            $result['backupAfter']=Demo-Backup $Database 'after';Save-ExpansionResult
            $afterCopy=Demo-Restore $result.backupAfter
            $afterConnection=Demo-Connect $afterCopy
            try {
                if (-not (Demo-Same $afterSnapshot (Demo-Snapshot $afterConnection))) { throw 'Restored expanded backup differs from the committed source.' }
                Demo-Plan $afterConnection;[void](Demo-AssertExpanded $afterConnection)
            } finally { $afterConnection.Dispose() }
            $afterBrowser=Start-ExpansionBrowser $afterCopy 'read' 'restored-expanded'
            Record-ExpansionCheck 'after backup: actual restore, full data match and read-only application smoke' $afterBrowser
            $sourceBrowser=Start-ExpansionBrowser $Database 'read' 'source-readonly'
            if (-not (Demo-Same $afterSnapshot (Demo-Snapshot $source))) { throw 'Source changed after commit during read-only checks.' }
            Record-ExpansionCheck 'committed source: read-only browser and exact preserved demonstration start' $sourceBrowser
        }
        $result['passed']=$true
    }
} catch {
    $result['error']=$_.Exception.Message
    Write-Error $_ -ErrorAction Continue
    throw
} finally {
    if ($source) { $source.Dispose() }
    $result.temporaryDatabases=@($script:DemoOwned)
    foreach ($catalog in $script:DemoOwned) {
        try { Demo-Cleanup $catalog;$result.cleanedDatabases+=@($catalog) }
        catch { $result.passed=$false;$result['cleanupError']=$_.Exception.Message;Write-Warning "Temporary cleanup failed for $catalog; source and backups were retained." }
    }
    Save-ExpansionResult
    Write-Host "Receipt: $(Join-Path $evidence 'result.json')"
    Write-Host "Source committed: $($result.sourceCommitted); inserted: $($result.sourceInserted); updated: $($result.sourceUpdated)"
}
if (-not $result.passed) { throw 'Expansion verification or cleanup did not complete.' }
