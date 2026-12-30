[CmdletBinding()]
param([switch]$NoBrowser, [string]$BackupPath)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$runId = [Guid]::NewGuid().ToString('N')
$database = 'course_website_fresh_demo_' + $runId
$runDirectory = Join-Path $projectRoot ".tools/fresh-demo/$runId"
$server = '127.0.0.1:1433'
$process = $null
$ownsDatabase = $false
$exitCode = 0
$session = [ordered]@{
    runId = $runId; database = $database; server = $server
    startedAt = [DateTime]::UtcNow.ToString('o'); status = 'preparing'; launcherProcessId = $PID
    port = $null; url = $null; processId = $null; databaseCleaned = $false
}

function Save-Session {
    $session | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath (Join-Path $runDirectory 'session.json') -Encoding UTF8
}

function Connect-FreshDatabase([string]$Catalog) {
    if ($Catalog -ne 'master' -and $Catalog -cne $database) { throw 'Database outside this run.' }
    $connection = [System.Data.SqlClient.SqlConnection]::new(
        "Server=127.0.0.1,1433;Database=$Catalog;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5;Pooling=False;Application Name=CourseSpaceFreshLauncher")
    try { $connection.Open(); return $connection }
    catch { $connection.Dispose(); throw }
}

function Read-FreshSql($Connection, [string]$Sql, [hashtable]$Parameters = @{}) {
    $command = $Connection.CreateCommand()
    $command.CommandText = $Sql
    $command.CommandTimeout = 120
    foreach ($key in $Parameters.Keys) { [void]$command.Parameters.AddWithValue($key, $Parameters[$key]) }
    try {
        $reader = $command.ExecuteReader()
        try { $table = [System.Data.DataTable]::new(); $table.Load($reader); return ,$table }
        finally { $reader.Dispose() }
    } finally { $command.Dispose() }
}

function Invoke-FreshSql($Connection, [string]$Sql, [hashtable]$Parameters = @{}) {
    $command = $Connection.CreateCommand()
    $command.CommandText = $Sql
    $command.CommandTimeout = 120
    foreach ($key in $Parameters.Keys) { [void]$command.Parameters.AddWithValue($key, $Parameters[$key]) }
    try { [void]$command.ExecuteNonQuery() } finally { $command.Dispose() }
}

function Get-FreshDigest([string]$Value) {
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try { return ([BitConverter]::ToString($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($Value)))).Replace('-', '').ToLowerInvariant() }
    finally { $sha.Dispose() }
}

function Assert-FreshSnapshot($Connection, $Expected) {
    $tables = [ordered]@{ accounts='username'; teachers='teacher_no'; students='student_no'; courses='course_code'; terms='term_code'; teaching_classes='term_code,course_code,class_no'; chapters='chapter_id'; enrollments='student_no,term_code,course_code' }
    foreach ($table in $tables.Keys) {
        $rows = Read-FreshSql $Connection "SELECT * FROM dbo.[$table] ORDER BY $($tables[$table]) FOR JSON PATH,INCLUDE_NULL_VALUES"
        $json = ($rows.Rows | ForEach-Object { $_[0] }) -join ''
        $count = (Read-FreshSql $Connection "SELECT COUNT(*) FROM dbo.[$table]").Rows[0][0]
        if ($count -ne $Expected.$table.count -or (Get-FreshDigest $json) -cne $Expected.$table.sha256) {
            throw "恢复后的 $table 与完整备份的验收记录不一致，已停止启动。"
        }
    }
}

try {
    New-Item -ItemType Directory -Path $runDirectory -Force | Out-Null
    $session['launcherParentProcessId'] = (Get-CimInstance Win32_Process -Filter "ProcessId = $PID").ParentProcessId
    Save-Session
    Write-Host '正在准备全新测试演示……' -ForegroundColor Cyan
    $java = Get-Command java -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $java) { throw '找不到 Java。请先安装 JDK 21，并将 java 加入 PATH。' }
    $receiptPath = Join-Path $projectRoot 'docs/evidence/demo-expansion/39f2d76dbe7449778be3d33d783b71f6/result.json'
    $receipt = Get-Content -LiteralPath $receiptPath -Raw -Encoding UTF8 | ConvertFrom-Json
    $pinnedHash = '50ffd7d9416c39922d85b092c8e984212ff363d1b0124bc9254c12634f6275f9'
    if (-not $BackupPath) { $BackupPath = $receipt.backupAfter.path }
    if ((Get-FileHash -LiteralPath $BackupPath -Algorithm SHA256).Hash.ToLowerInvariant() -cne $pinnedHash) {
        throw '备份校验失败。仅接受 2026-12-29 扩充完成后、已验证的完整备份。'
    }
    $session['backupPath'] = (Resolve-Path -LiteralPath $BackupPath).Path
    $session['backupSha256'] = $pinnedHash
    Save-Session
    & "$PSScriptRoot/Setup-LocalTools.ps1"
    $jar = Join-Path $projectRoot 'target/course-website-0.0.1-SNAPSHOT.jar'
    if (-not (Test-Path -LiteralPath $jar)) {
        Push-Location $projectRoot
        try {
            & "$projectRoot/mvnw.cmd" -B -ntp -DskipTests package
            if ($LASTEXITCODE -ne 0) { throw 'Maven 打包失败。' }
        } finally { Pop-Location }
    }
    $runtimeJar = Join-Path $runDirectory 'course-website.jar'
    Copy-Item -LiteralPath $jar -Destination $runtimeJar

    Write-Host '正在从完整备份恢复一个新数据库……'
    $master = Connect-FreshDatabase 'master'
    try {
        if ((Read-FreshSql $master 'SELECT DB_ID(@name)' @{'@name'=$database}).Rows[0][0] -isnot [DBNull]) { throw '随机目标数据库已存在，拒绝覆盖。' }
        Invoke-FreshSql $master 'RESTORE VERIFYONLY FROM DISK=@path WITH CHECKSUM,STOP_ON_ERROR' @{'@path'=$session.backupPath}
        $header = (Read-FreshSql $master 'RESTORE HEADERONLY FROM DISK=@path' @{'@path'=$session.backupPath}).Rows[0]
        if ($header.DatabaseName -cne 'course_website_demo' -or $header.BackupType -ne 1 -or
            -not $header.HasBackupChecksums -or $header.IsDamaged) { throw '完整备份头校验失败。' }
        $paths = (Read-FreshSql $master "SELECT CAST(SERVERPROPERTY('InstanceDefaultDataPath') AS nvarchar(4000)),CAST(SERVERPROPERTY('InstanceDefaultLogPath') AS nvarchar(4000))").Rows[0]
        $files = Read-FreshSql $master 'RESTORE FILELISTONLY FROM DISK=@path' @{'@path'=$session.backupPath}
        $moves = @()
        foreach ($file in $files.Rows) {
            if ($file.Type -notin @('D', 'L')) { throw '备份包含不支持的文件类型。' }
            $directory = if ($file.Type -eq 'L') { [string]$paths[1] } else { [string]$paths[0] }
            $extension = if ($file.Type -eq 'L') { '.ldf' } else { '.mdf' }
            $destination = Join-Path $directory ($database + '_' + $file.FileId + $extension)
            if (Test-Path -LiteralPath $destination) { throw '恢复目标文件已存在，拒绝覆盖。' }
            $moves += "MOVE N'$(([string]$file.LogicalName).Replace("'", "''"))' TO N'$($destination.Replace("'", "''"))'"
        }
        $ownsDatabase = $true
        Invoke-FreshSql $master "RESTORE DATABASE [$database] FROM DISK=@path WITH $($moves -join ','),CHECKSUM,STOP_ON_ERROR,RECOVERY" @{'@path'=$session.backupPath}
    } finally { $master.Dispose() }

    $copy = Connect-FreshDatabase $database
    try {
        if ((Read-FreshSql $copy 'DBCC CHECKDB WITH TABLERESULTS,NO_INFOMSGS,ALL_ERRORMSGS').Rows.Count) { throw '恢复库完整性检查失败。' }
        if ((Read-FreshSql $copy 'DBCC CHECKCONSTRAINTS WITH ALL_CONSTRAINTS').Rows.Count) { throw '恢复库约束检查失败。' }
        Assert-FreshSnapshot $copy $receipt.after.snapshot
    } finally { $copy.Dispose() }
    $session['snapshotVerified'] = $true

    $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
    $listener.Start()
    try { $port = $listener.LocalEndpoint.Port } finally { $listener.Stop() }
    $url = "http://127.0.0.1:$port/courses"
    $jdbc = "jdbc:sqlserver://$server;databaseName=$database;integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true;loginTimeout=5;applicationName=CourseSpaceFresh-$runId"
    $arguments = @(
        "`"-Djava.library.path=$projectRoot/.tools/sqljdbc`"",
        "`"-Djdk.net.unixdomain.tmpdir=$projectRoot/.tools/tmp`"",
        '-jar', "`"$runtimeJar`"", "--server.port=$port", '--server.address=127.0.0.1',
        '--server.servlet.context-path=/', "--server.servlet.session.cookie.name=COURSE_FRESH_$runId",
        "`"--spring.datasource.url=$jdbc`"", '--spring.sql.init.mode=never'
    )
    $process = Start-Process -FilePath $java.Source -ArgumentList $arguments -WorkingDirectory $projectRoot -NoNewWindow -PassThru `
        -RedirectStandardOutput (Join-Path $runDirectory 'application.out.log') -RedirectStandardError (Join-Path $runDirectory 'application.err.log')
    $session.port = $port; $session.url = $url; $session.processId = $process.Id; $session.status = 'starting'
    Save-Session
    $ready = $false
    $deadline = [DateTime]::UtcNow.AddSeconds(90)
    while ([DateTime]::UtcNow -lt $deadline) {
        if ($process.HasExited) { throw '测试网站启动失败。请查看本轮 application.err.log 和 application.out.log。' }
        try {
            $response = Invoke-WebRequest -UseBasicParsing -Uri $url -TimeoutSec 3
            if ($response.StatusCode -eq 200 -and $response.Content -match '课程与教学班') { $ready = $true; break }
        } catch { Start-Sleep -Milliseconds 500 }
    }
    if (-not $ready) { throw '等待测试网站启动超时，请查看本轮运行日志。' }
    $session.status = 'ready'
    Save-Session
    try { $Host.UI.RawUI.WindowTitle = "全新测试演示 - 端口 $port" } catch { }
    Write-Host ''
    Write-Host '全新测试副本已就绪（8 位教师、60 位学生、6 门课程、12 个班、30 章）。' -ForegroundColor Green
    Write-Host "本轮数据库：$database"
    Write-Host "本轮网址：  $url" -ForegroundColor Cyan
    Write-Host '请在这个网址做删除、选退课和录分测试；账号密码沿用完整演示数据。'
    Write-Host "运行记录：  $runDirectory"
    if (-not $NoBrowser) { Start-Process -FilePath $url }
    [void](Read-Host '请保留此窗口。测试结束后按回车，停止网站并清理本轮副本；下次双击会重新创建完整副本')
} catch {
    $exitCode = 1
    $session.status = 'failed'
    $session['error'] = $_.Exception.Message
    Write-Host "准备失败：$($_.Exception.Message)" -ForegroundColor Red
    Write-Host "运行记录：$runDirectory"
} finally {
    if ($process) {
        if (-not $process.HasExited) {
            Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
            $process.WaitForExit()
        }
        $process.Dispose()
    }
    if ($ownsDatabase) {
        try {
            if ($database -cne ('course_website_fresh_demo_' + $runId) -or $runId -cnotmatch '^[a-f0-9]{32}$') { throw 'Unsafe cleanup target.' }
            $cleanup = Connect-FreshDatabase 'master'
            try {
                Invoke-FreshSql $cleanup "IF DB_ID(N'$database') IS NOT NULL BEGIN ALTER DATABASE [$database] SET SINGLE_USER WITH ROLLBACK IMMEDIATE; DROP DATABASE [$database]; END"
                $session.databaseCleaned = $true
            } finally { $cleanup.Dispose() }
        } catch {
            $exitCode = 1
            $session['cleanupError'] = $_.Exception.Message
            Write-Host "本轮副本未能自动清理：$database。详细原因：$($_.Exception.Message)" -ForegroundColor Yellow
        }
    }
    if ($session.status -eq 'ready') { $session.status = 'stopped' }
    $session['endedAt'] = [DateTime]::UtcNow.ToString('o')
    if (Test-Path -LiteralPath $runDirectory) { Save-Session }
}
exit $exitCode
