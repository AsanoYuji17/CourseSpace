[CmdletBinding()]
param([ValidatePattern('^[A-Za-z0-9_]+$')][string]$Database = 'course_website_demo')
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$server = if ($env:COURSE_DB_SERVER) { $env:COURSE_DB_SERVER } else { '127.0.0.1:1433' }
$adoServer = $server -replace ':(\d+)$', ',$1'
$runId = [Guid]::NewGuid().ToString('N')
$restored = 'course_website_restore_test_' + $runId
$evidence = Join-Path $projectRoot 'docs/evidence/final'
New-Item -ItemType Directory -Path $evidence -Force | Out-Null
$result = [ordered]@{ recordedAt = [DateTimeOffset]::Now.ToString('o'); sourceDatabase = $Database; restoreDatabase = $restored; passed = $false }
$restoreAttempted = $false
$process = $null
$previousBase = $env:COURSE_RESTORED_BASE_URL
function SqlText([string]$Value) { return "N'" + $Value.Replace("'", "''") + "'" }
function Connect([string]$Catalog) {
    $connection = [System.Data.SqlClient.SqlConnection]::new("Server=$adoServer;Database=$Catalog;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
    $connection.Open(); return $connection
}
function Query($Connection, [string]$Sql) {
    $command = $Connection.CreateCommand(); $command.CommandText = $Sql; $command.CommandTimeout = 120
    try { $table = [System.Data.DataTable]::new(); $reader = $command.ExecuteReader(); try { $table.Load($reader) } finally { $reader.Dispose() }; return ,$table }
    finally { $command.Dispose() }
}
function Execute($Connection, [string]$Sql) {
    $command = $Connection.CreateCommand(); $command.CommandText = $Sql; $command.CommandTimeout = 120
    try { $command.ExecuteNonQuery() | Out-Null } finally { $command.Dispose() }
}
function Digest([string]$Value) {
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try { return ([BitConverter]::ToString($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($Value)))).Replace('-','').ToLowerInvariant() }
    finally { $sha.Dispose() }
}
function Snapshot([string]$Catalog) {
    $connection = Connect $Catalog
    try {
        $tables = [ordered]@{ accounts='username'; teachers='teacher_no'; students='student_no'; courses='course_code'; terms='term_code'; teaching_classes='term_code,course_code,class_no'; chapters='chapter_id'; enrollments='student_no,term_code,course_code' }
        $snapshot = [ordered]@{}
        foreach ($table in $tables.Keys) {
            $rows = Query $connection "SELECT * FROM dbo.[$table] ORDER BY $($tables[$table]) FOR JSON PATH,INCLUDE_NULL_VALUES"
            $json = ($rows.Rows | ForEach-Object { $_[0] }) -join ''
            $count = (Query $connection "SELECT COUNT(*) FROM dbo.[$table]").Rows[0][0]
            $snapshot[$table] = [ordered]@{ count=[int]$count; sha256=(Digest $json) }
        }
        $schema = Query $connection "SELECT t.name AS table_name,c.name AS column_name,ty.name AS type_name,c.max_length,c.is_nullable,c.is_identity FROM sys.tables t JOIN sys.columns c ON c.object_id=t.object_id JOIN sys.types ty ON ty.user_type_id=c.user_type_id ORDER BY t.name,c.column_id FOR JSON PATH"
        $snapshot['columnsSha256'] = Digest (($schema.Rows | ForEach-Object { $_[0] }) -join '')
        $rules = Query $connection "SELECT type,name,OBJECT_DEFINITION(object_id) AS definition FROM sys.objects WHERE type IN ('PK','UQ','F','C','D') ORDER BY type,name FOR JSON PATH,INCLUDE_NULL_VALUES"
        $snapshot['constraintsSha256'] = Digest (($rules.Rows | ForEach-Object { $_[0] }) -join '')
        return $snapshot
    } finally { $connection.Dispose() }
}
Push-Location $projectRoot
try {
    $sourceBefore = Snapshot $Database
    $master = Connect 'master'
    try {
        $paths = (Query $master "SELECT CAST(SERVERPROPERTY('InstanceDefaultBackupPath') AS nvarchar(4000)) AS backup_path,CAST(SERVERPROPERTY('InstanceDefaultDataPath') AS nvarchar(4000)) AS data_path,CAST(SERVERPROPERTY('InstanceDefaultLogPath') AS nvarchar(4000)) AS log_path").Rows[0]
        $backup = Join-Path ([string]$paths.backup_path) ($Database + '_copy_only_' + $runId + '.bak')
        if (Test-Path -LiteralPath $backup) { throw 'Backup target already exists; refusing to append or overwrite.' }
        if ((Query $master "SELECT DB_ID($(SqlText $restored))").Rows[0][0] -isnot [DBNull]) { throw 'Restore target exists; refusing to overwrite.' }
        $sourceCheck = Query $master "DBCC CHECKDB ([$Database]) WITH TABLERESULTS,NO_INFOMSGS,ALL_ERRORMSGS"
        if ($sourceCheck.Rows.Count -ne 0) { throw 'Source DBCC CHECKDB reported errors.' }
        Execute $master "BACKUP DATABASE [$Database] TO DISK=$(SqlText $backup) WITH COPY_ONLY,CHECKSUM,STOP_ON_ERROR,NAME=N'Course website final verification'"
        Execute $master "RESTORE VERIFYONLY FROM DISK=$(SqlText $backup) WITH CHECKSUM,STOP_ON_ERROR"
        $header = (Query $master "RESTORE HEADERONLY FROM DISK=$(SqlText $backup)").Rows[0]
        if (-not $header.HasBackupChecksums -or -not $header.IsCopyOnly -or $header.IsDamaged) { throw 'Backup header did not confirm a valid COPY_ONLY checksum backup.' }
        $files = Query $master "RESTORE FILELISTONLY FROM DISK=$(SqlText $backup)"
        $moves = @(); $destinations = @()
        foreach ($file in $files.Rows) {
            if ($file.Type -notin @('D','L')) { throw 'This verifier supports only ordinary row-data and log files.' }
            $directory = if ($file.Type -eq 'L') { [string]$paths.log_path } else { [string]$paths.data_path }
            $extension = if ($file.Type -eq 'L') { '.ldf' } else { '.mdf' }
            $destination = Join-Path $directory ($restored + '_' + $file.FileId + $extension)
            if (Test-Path -LiteralPath $destination) { throw 'Restore file target exists; refusing to overwrite.' }
            $destinations += $destination
            $moves += "MOVE $(SqlText ([string]$file.LogicalName)) TO $(SqlText $destination)"
        }
        $restoreAttempted = $true
        Execute $master "RESTORE DATABASE [$restored] FROM DISK=$(SqlText $backup) WITH $($moves -join ','),CHECKSUM,STOP_ON_ERROR,RECOVERY"
        if ((Query $master "DBCC CHECKDB ([$restored]) WITH TABLERESULTS,NO_INFOMSGS,ALL_ERRORMSGS").Rows.Count -ne 0) { throw 'Restored DBCC CHECKDB reported errors.' }
        $restoredConnection = Connect $restored
        try {
            if ((Query $restoredConnection 'DBCC CHECKCONSTRAINTS WITH ALL_CONSTRAINTS').Rows.Count -ne 0) { throw 'Restored constraints have violations.' }
        } finally { $restoredConnection.Dispose() }
        $result['backupPath'] = $backup
        $result['backupSha256'] = (Get-FileHash -LiteralPath $backup -Algorithm SHA256).Hash.ToLowerInvariant()
        $result['backupBytes'] = (Get-Item -LiteralPath $backup).Length
        $result['copyOnly'] = [bool]$header.IsCopyOnly; $result['hasBackupChecksums'] = [bool]$header.HasBackupChecksums
        $result['backupServerVersion'] = "$($header.SoftwareVersionMajor).$($header.SoftwareVersionMinor).$($header.SoftwareVersionBuild)"
        $result['restoredFiles'] = $destinations
    } finally { $master.Dispose() }
    $sourceAfter = Snapshot $Database
    $restoredSnapshot = Snapshot $restored
    $beforeJson = $sourceBefore | ConvertTo-Json -Depth 5 -Compress
    $sourceUnchanged = $beforeJson -ceq ($sourceAfter | ConvertTo-Json -Depth 5 -Compress)
    $restoredEqual = $beforeJson -ceq ($restoredSnapshot | ConvertTo-Json -Depth 5 -Compress)
    if (-not $sourceUnchanged -or -not $restoredEqual) { throw 'Source changed during verification or restored logical data/schema differs; no original data was overwritten.' }
    $result['sourceUnchanged'] = $sourceUnchanged; $result['allEightTablesAndSchemaMatch'] = $restoredEqual
    $result['tableSnapshots'] = $restoredSnapshot
    $result['sourceCheckdb'] = 'passed'; $result['restoreVerifyOnly'] = 'passed'; $result['actualRestore'] = 'passed'; $result['restoredCheckdb'] = 'passed'; $result['restoredCheckconstraints'] = 'passed'
    # Start a fresh packaged application on the restored database, without rebuilding or seeding it.
    $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0); $listener.Start(); $port=$listener.LocalEndpoint.Port; $listener.Stop()
    $jar = Join-Path $projectRoot 'target/course-website-0.0.1-SNAPSHOT.jar'
    $jdbc = "jdbc:sqlserver://$server;databaseName=$restored;integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true;loginTimeout=5"
    $arguments = @("`"-Djava.library.path=$projectRoot/.tools/sqljdbc`"", "`"-Djdk.net.unixdomain.tmpdir=$projectRoot/.tools/tmp`"", '-jar', "`"$jar`"", "--server.port=$port", "`"--spring.datasource.url=$jdbc`"")
    $process = Start-Process (Get-Command java).Source -ArgumentList $arguments -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput "$projectRoot/.tools/restore-app.out.log" -RedirectStandardError "$projectRoot/.tools/restore-app.err.log"
    $env:COURSE_RESTORED_BASE_URL = "http://127.0.0.1:$port"
    $deadline=[DateTime]::UtcNow.AddSeconds(30);$ready=$false
    while([DateTime]::UtcNow -lt $deadline) {
        if($process.HasExited){throw 'Restored application exited before startup.'}
        try {$response=Invoke-WebRequest "$env:COURSE_RESTORED_BASE_URL/login" -UseBasicParsing -TimeoutSec 1;if($response.StatusCode -eq 200){$ready=$true;break}}catch{Start-Sleep -Milliseconds 200}
    }
    if(-not $ready){throw 'Restored application did not start.'}
    & node scripts/restored-browser-check.mjs
    if($LASTEXITCODE -ne 0){throw 'Restored application browser verification failed.'}
    $result['restoredApplication'] = 'passed'; $result['passed']=$true
} catch {
    $result['error'] = $_.Exception.Message
    throw
} finally {
    if($process){if(-not $process.HasExited){Stop-Process -Id $process.Id -Force;$process.WaitForExit()};$process.Dispose()}
    $env:COURSE_RESTORED_BASE_URL = $previousBase
    if($restoreAttempted) {
        if($restored -notmatch '^course_website_restore_test_[a-f0-9]{32}$'){throw 'Unsafe restore cleanup target.'}
        $cleanup=Connect 'master'
        try {Execute $cleanup "IF DB_ID($(SqlText $restored)) IS NOT NULL BEGIN ALTER DATABASE [$restored] SET SINGLE_USER WITH ROLLBACK IMMEDIATE; DROP DATABASE [$restored]; END";$result['restoredDatabaseCleaned']= $true}
        finally {$cleanup.Dispose()}
    }
    $result | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $evidence 'backup-restore-result.json') -Encoding UTF8
    Pop-Location
}
Write-Host "Backup, actual restore, integrity and restored application checks passed. Backup retained at $($result.backupPath)"
