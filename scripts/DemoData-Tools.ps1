# Internal helpers for Expand-DemoData.ps1. No application startup hooks.
$script:DemoRoot = Split-Path -Parent $PSScriptRoot
$script:DemoServer = if ($env:COURSE_DB_SERVER) { $env:COURSE_DB_SERVER } else { '127.0.0.1:1433' }
if ($script:DemoServer -notmatch '^(127\.0\.0\.1|localhost)(:\d+)?$') { throw 'Expansion accepts only the explicitly local TCP SQL Server.' }
$script:DemoOwned = [System.Collections.Generic.List[string]]::new()
$script:DemoTables = [ordered]@{ accounts='username'; teachers='teacher_no'; students='student_no'; courses='course_code'; terms='term_code'; teaching_classes='term_code,course_code,class_no'; chapters='chapter_id'; enrollments='student_no,term_code,course_code' }
function Demo-Connect([string]$Catalog) {
    if ($Catalog -ne 'master' -and $Catalog -ne 'course_website_demo' -and $Catalog -notmatch '^course_website_expand_test_[a-f0-9]{32}$') { throw 'Database is outside the expansion allowlist.' }
    $adoServer = $script:DemoServer -replace ':(\d+)$', ',$1'
    $connection = [System.Data.SqlClient.SqlConnection]::new("Server=$adoServer;Database=$Catalog;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5;Application Name=CourseSpaceDemoExpansion")
    $connection.Open()
    return $connection
}
function Demo-Query($Connection,[string]$Sql,$Transaction=$null,$Parameters=@{}) {
    $command=$Connection.CreateCommand();$command.CommandText=$Sql;$command.CommandTimeout=120
    if ($Transaction) { $command.Transaction=$Transaction }
    foreach ($key in $Parameters.Keys) { [void]$command.Parameters.AddWithValue($key,$Parameters[$key]) }
    try {
        $reader=$command.ExecuteReader()
        try { $table=[System.Data.DataTable]::new();$table.Load($reader);return ,$table }
        finally { $reader.Dispose() }
    } finally { $command.Dispose() }
}
function Demo-Execute($Connection,[string]$Sql,$Transaction=$null,$Parameters=@{}) {
    $command=$Connection.CreateCommand();$command.CommandText=$Sql;$command.CommandTimeout=120
    if ($Transaction) { $command.Transaction=$Transaction }
    foreach ($key in $Parameters.Keys) { [void]$command.Parameters.AddWithValue($key,$Parameters[$key]) }
    try { [void]$command.ExecuteNonQuery() } finally { $command.Dispose() }
}
function Demo-Rows($Table) {
    foreach ($row in $Table.Rows) {
        $item=[ordered]@{}
        foreach ($column in $Table.Columns) { $value=$row[$column.ColumnName];$item[$column.ColumnName]=if($value -is [DBNull]){$null}else{$value} }
        [pscustomobject]$item
    }
}
function Demo-Digest([string]$Value) {
    $sha=[System.Security.Cryptography.SHA256]::Create()
    try { return ([BitConverter]::ToString($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes($Value)))).Replace('-','').ToLowerInvariant() }
    finally { $sha.Dispose() }
}
function Demo-Json($Connection,[string]$Sql,$Transaction=$null) {
    $data=Demo-Query $Connection ($Sql+' FOR JSON PATH,INCLUDE_NULL_VALUES') $Transaction
    return (($data.Rows | ForEach-Object { $_[0] }) -join '')
}
function Demo-Snapshot($Connection,$Transaction=$null) {
    $snapshot=[ordered]@{}
    foreach ($name in $script:DemoTables.Keys) {
        $json=Demo-Json $Connection "SELECT * FROM dbo.[$name] ORDER BY $($script:DemoTables[$name])" $Transaction
        $count=(Demo-Query $Connection "SELECT COUNT(*) FROM dbo.[$name]" $Transaction).Rows[0][0]
        $snapshot[$name]=[ordered]@{count=[int]$count;sha256=(Demo-Digest $json)}
    }
    $columns=Demo-Query $Connection "SELECT t.name AS table_name,c.name AS column_name,ty.name AS type_name,c.max_length,c.is_nullable,c.is_identity FROM sys.tables t JOIN sys.columns c ON c.object_id=t.object_id JOIN sys.types ty ON ty.user_type_id=c.user_type_id ORDER BY t.name,c.column_id FOR JSON PATH" $Transaction
    $rules=Demo-Json $Connection "SELECT type,name,OBJECT_DEFINITION(object_id) AS definition FROM sys.objects WHERE type IN ('PK','UQ','F','C','D') ORDER BY type,name" $Transaction
    $snapshot['columnsSha256']=Demo-Digest (($columns.Rows | ForEach-Object { $_[0] }) -join '')
    $snapshot['constraintsSha256']=Demo-Digest $rules
    return $snapshot
}
function Demo-Same($Left,$Right) { return (($Left | ConvertTo-Json -Depth 8 -Compress) -ceq ($Right | ConvertTo-Json -Depth 8 -Compress)) }
function Demo-AssertOrigin($Connection,$Transaction=$null) {
    $historical=Get-Content -LiteralPath "$script:DemoRoot/docs/evidence/final/backup-restore-result.json" -Raw -Encoding UTF8 | ConvertFrom-Json
    $filters=@{
        accounts="username IN(N'admin',N'T001',N'T002',N'S001',N'S002',N'S003')"
        teachers="teacher_no IN(N'T001',N'T002')"; students="student_no IN(N'S001',N'S002',N'S003')"
        courses="course_code IN(N'DB101',N'JAVA101')"; terms='1=1'; chapters='chapter_id IN(1,2,3)'
        enrollments="student_no IN(N'S001',N'S002',N'S003')"
    }
    foreach ($name in $filters.Keys) {
        $json=Demo-Json $Connection "SELECT * FROM dbo.[$name] WHERE $($filters[$name]) ORDER BY $($script:DemoTables[$name])" $Transaction
        if ((Demo-Digest $json) -cne $historical.tableSnapshots.$name.sha256) { throw "Protected original rows differ in $name. No automatic merge is permitted." }
    }
    $snapshot=Demo-Snapshot $Connection $Transaction
    foreach ($property in @('columnsSha256','constraintsSha256')) {
        if ($snapshot[$property] -cne $historical.tableSnapshots.$property) { throw "Historical schema differs ($property)." }
    }
}
function Demo-Plan($Connection,[bool]$Write=$false,$Transaction=$null) {
    # Execute as a top-level batch: parameters would scope CREATE #temp to sp_executesql.
    $flag=if($Write){'1'}else{'0'}
    Demo-Execute $Connection ('DECLARE @ExecuteWrite bit='+$flag+';'+[Environment]::NewLine+[IO.File]::ReadAllText("$script:DemoRoot/sql/03-expand-demo-data.sql")) $Transaction
}
function Demo-Checks($Connection,$Transaction=$null) {
    return @(Demo-Rows (Demo-Query $Connection ([IO.File]::ReadAllText("$script:DemoRoot/sql/04-verify-demo-data.sql")) $Transaction))
}
function Demo-AssertExpanded($Connection,$Transaction=$null) {
    Demo-AssertOrigin $Connection $Transaction
    $checks=Demo-Checks $Connection $Transaction
    $failed=@($checks | Where-Object { -not $_.passed })
    if ($failed.Count) { throw ('Expanded-data assertions failed: '+(($failed | ForEach-Object {$_.check_name}) -join ', ')) }
    return $checks
}
function Demo-IsBaseline($Connection,$Transaction=$null) {
    $sql=@'
SELECT CASE WHEN (SELECT COUNT(*) FROM dbo.accounts)=6 AND (SELECT COUNT(*) FROM dbo.teachers)=2
AND (SELECT COUNT(*) FROM dbo.students)=3 AND (SELECT COUNT(*) FROM dbo.courses)=2
AND (SELECT COUNT(*) FROM dbo.terms)=2 AND (SELECT COUNT(*) FROM dbo.chapters)=3 AND (SELECT COUNT(*) FROM dbo.enrollments)=5
AND (SELECT COUNT(*) FROM dbo.teaching_classes) IN(3,4)
AND (SELECT COUNT(*) FROM dbo.teaching_classes WHERE (term_code=N'DEMO_OPEN' AND course_code=N'DB101' AND class_no=N'01' AND teacher_no=N'T001' AND capacity=2)
OR (term_code=N'DEMO_OPEN' AND course_code=N'DB101' AND class_no=N'02' AND teacher_no=N'T002' AND capacity=3)
OR (term_code=N'DEMO_CLOSED' AND course_code=N'DB101' AND class_no=N'01' AND teacher_no=N'T001' AND capacity=40))=3
AND NOT EXISTS(SELECT 1 FROM dbo.teaching_classes WHERE NOT (
(term_code=N'DEMO_OPEN' AND course_code=N'DB101' AND class_no=N'01' AND teacher_no=N'T001' AND capacity=2)
OR (term_code=N'DEMO_OPEN' AND course_code=N'DB101' AND class_no=N'02' AND teacher_no=N'T002' AND capacity=3)
OR (term_code=N'DEMO_CLOSED' AND course_code=N'DB101' AND class_no=N'01' AND teacher_no=N'T001' AND capacity=40)
OR (term_code=N'DEMO_OPEN' AND course_code=N'JAVA101' AND class_no=N'01' AND teacher_no=N'T002' AND capacity=30)))
THEN 1 ELSE 0 END
'@
    return ([int](Demo-Query $Connection $sql $Transaction).Rows[0][0] -eq 1)
}
function Demo-Secret {
    # Reuse the convention already present in the original seed; never duplicate it in new artifacts.
    $text=[IO.File]::ReadAllText("$script:DemoRoot/sql/02-demo-data.sql")
    $match=[regex]::Match($text,'BCrypt hash of the demonstration password ([^\r\n]+)\.\r?\n')
    if (-not $match.Success) { throw 'Existing local demonstration convention is unavailable.' }
    return $match.Groups[1].Value
}
function Demo-Crypto([string]$Mode,[string[]]$Hashes=@()) {
    # Use the exact dependencies in the packaged application, not another cached framework version.
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive=[IO.Compression.ZipFile]::OpenRead("$script:DemoRoot/target/course-website-0.0.1-SNAPSHOT.jar")
    try {
        $cryptoEntry=@($archive.Entries | Where-Object {$_.FullName -match '^BOOT-INF/lib/spring-security-crypto-[^/]+\.jar$'})
        $loggingEntry=@($archive.Entries | Where-Object {$_.FullName -match '^BOOT-INF/lib/commons-logging-[^/]+\.jar$'})
        if ($cryptoEntry.Count -ne 1 -or $loggingEntry.Count -ne 1) { throw 'Cannot identify the exact packaged encoder dependencies.' }
        $cryptoVersion=$cryptoEntry[0].Name -replace '^spring-security-crypto-|\.jar$',''
        $loggingVersion=$loggingEntry[0].Name -replace '^commons-logging-|\.jar$',''
        $crypto=Join-Path "$env:USERPROFILE/.m2/repository/org/springframework/security/spring-security-crypto/$cryptoVersion" $cryptoEntry[0].Name
        $logging=Join-Path "$env:USERPROFILE/.m2/repository/commons-logging/commons-logging/$loggingVersion" $loggingEntry[0].Name
        if (-not (Test-Path -LiteralPath $crypto) -or -not (Test-Path -LiteralPath $logging)) { throw 'Packaged encoder dependencies are missing from the existing local cache.' }
    } finally { $archive.Dispose() }
    $info=[Diagnostics.ProcessStartInfo]::new();$info.FileName=(Get-Command java).Source
    $info.Arguments='--class-path "'+$crypto+';'+$logging+'" "'+$script:DemoRoot+'/scripts/java/DemoPasswordTool.java" '+$Mode
    if ($Mode -eq 'generate') { $info.Arguments+=' 63' }
    $info.UseShellExecute=$false;$info.CreateNoWindow=$true;$info.RedirectStandardInput=$true;$info.RedirectStandardOutput=$true;$info.RedirectStandardError=$true
    $process=[Diagnostics.Process]::new();$process.StartInfo=$info
    try {
        [void]$process.Start();$process.StandardInput.WriteLine((Demo-Secret))
        foreach ($hash in $Hashes) { $process.StandardInput.WriteLine($hash) }
        $process.StandardInput.Close();$output=$process.StandardOutput.ReadToEnd();$errorText=$process.StandardError.ReadToEnd();$process.WaitForExit()
        if ($process.ExitCode -ne 0) { throw 'Existing BCrypt encoder could not validate/generate the fictional credentials. No credential output was retained.' }
        return @($output.Trim() -split '\r?\n')
    } finally { $process.Dispose() }
}
function Demo-VerifyCredentials($Connection) {
    $rows=Demo-Query $Connection 'SELECT password_hash FROM dbo.accounts ORDER BY username'
    $privateHashes=@($rows.Rows | ForEach-Object { [string]$_[0] })
    $result=@(Demo-Crypto 'verify' $privateHashes)
    if ([int]$result[0] -ne $rows.Rows.Count) { throw 'Credential verification count differs.' }
    return $rows.Rows.Count
}
function Demo-Expand($Connection,$ExpectedSnapshot,[ValidateSet('None','Disconnect')][string]$Fault='None') {
    if ($Connection.Database -ne 'course_website_demo' -and -not $script:DemoOwned.Contains($Connection.Database)) { throw 'Write target is not owned by this run.' }
    if ($Fault -ne 'None' -and -not $script:DemoOwned.Contains($Connection.Database)) { throw 'Fault injection is restricted to owned disposable copies.' }
    Demo-AssertOrigin $Connection
    Demo-Plan $Connection
    $initialChecks=Demo-Checks $Connection
    if (@($initialChecks | Where-Object {-not $_.passed}).Count -eq 0) {
        [void](Demo-VerifyCredentials $Connection)
        return [ordered]@{state='already-expanded';committed=$false;inserted=0;updated=0;checks=$initialChecks}
    }
    if (-not (Demo-IsBaseline $Connection)) { throw 'Source is neither the approved baseline nor the complete target. No automatic partial import or merge.' }
    if (-not ($initialChecks | Where-Object {$_.check_name -eq 'term_windows'}).passed) { throw 'Term windows no longer match the approved demonstration state.' }
    $ids=@(Demo-Rows (Demo-Query $Connection "SELECT username FROM #plan_accounts WHERE username NOT IN(N'admin',N'T001',N'T002',N'S001',N'S002',N'S003') ORDER BY username"))
    $privateHashes=Demo-Crypto 'generate'
    if ($privateHashes.Count -ne 63 -or $ids.Count -ne 63) { throw 'New-account generation count differs.' }
    $transaction=$Connection.BeginTransaction()
    try {
        Demo-Execute $Connection "SET XACT_ABORT ON; SET LOCK_TIMEOUT 15000; DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=N'CourseSpace.demo-expansion.v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=15000; IF @r<0 THROW 51004,'Expansion execution lock unavailable.',1;" $transaction
        # Hold locks through all rechecks and commit; application requests cannot race the import.
        foreach ($table in @('terms','teaching_classes','students','courses','teachers','chapters','accounts','enrollments')) {
            Demo-Execute $Connection "DECLARE @n bigint; SELECT @n=COUNT_BIG(*) FROM dbo.[$table] WITH(TABLOCKX,HOLDLOCK);" $transaction
        }
        if (-not (Demo-Same (Demo-Snapshot $Connection $transaction) $ExpectedSnapshot)) { throw 'Source changed after preflight/backup; import rolled back.' }
        Demo-AssertOrigin $Connection $transaction
        if (-not (Demo-IsBaseline $Connection $transaction)) { throw 'Baseline changed while acquiring locks.' }
        Demo-Execute $Connection 'CREATE TABLE #new_account_hashes(username nvarchar(40) PRIMARY KEY,password_hash varchar(100) NOT NULL)' $transaction
        for ($i=0;$i -lt $ids.Count;$i++) {
            Demo-Execute $Connection 'INSERT #new_account_hashes VALUES(@username,@hash)' $transaction @{'@username'=[string]$ids[$i].username;'@hash'=[string]$privateHashes[$i]}
        }
        Demo-Plan $Connection $true $transaction
        if ($Fault -eq 'Disconnect') { $Connection.Close();throw 'Intentional disposable-copy disconnect before commit.' }
        $checks=Demo-AssertExpanded $Connection $transaction
        $finalSnapshot=Demo-Snapshot $Connection $transaction
        $inserted=0
        foreach ($name in $script:DemoTables.Keys) { $inserted+=[int]$finalSnapshot[$name].count-[int]$ExpectedSnapshot[$name].count }
        $transaction.Commit()
        return [ordered]@{state='expanded';committed=$true;inserted=$inserted;updated=2;checks=$checks}
    } catch {
        if ($Connection.State -eq 'Open') { try {$transaction.Rollback()} catch {} }
        throw
    } finally { $transaction.Dispose();$privateHashes=$null }
}
function Demo-Summary($Connection) {
    $environment=Demo-Rows (Demo-Query $Connection "SELECT @@SERVERNAME AS instance,DB_NAME() AS database_name,CONVERT(varchar(33),SYSDATETIME(),126) AS database_time,CAST(SERVERPROPERTY('ProductVersion') AS varchar(50)) AS server_version,(SELECT encrypt_option FROM sys.dm_exec_connections WHERE session_id=@@SPID) AS encrypted")
    $classes=Demo-Rows (Demo-Query $Connection 'SELECT c.term_code,c.course_code,c.class_no,c.teacher_no,c.capacity,COUNT(e.student_no) AS enrolled,c.capacity-COUNT(e.student_no) AS remaining FROM dbo.teaching_classes c LEFT JOIN dbo.enrollments e ON e.term_code=c.term_code AND e.course_code=c.course_code AND e.class_no=c.class_no GROUP BY c.term_code,c.course_code,c.class_no,c.teacher_no,c.capacity ORDER BY c.term_code,c.course_code,c.class_no')
    $grades=Demo-Rows (Demo-Query $Connection 'SELECT term_code,COUNT(*) AS total,SUM(CASE WHEN final_grade IS NULL THEN 1 ELSE 0 END) AS ungraded,SUM(CASE WHEN final_grade IS NOT NULL THEN 1 ELSE 0 END) AS graded,SUM(CASE WHEN final_grade=0 THEN 1 ELSE 0 END) AS zero,SUM(CASE WHEN final_grade=100 THEN 1 ELSE 0 END) AS full_mark FROM dbo.enrollments GROUP BY term_code ORDER BY term_code')
    return [ordered]@{environment=@($environment);snapshot=(Demo-Snapshot $Connection);classes=@($classes);grades=@($grades)}
}
function Demo-Backup([string]$Database,[string]$Label) {
    $connection=Demo-Connect 'master'
    try {
        $directory=[string](Demo-Query $connection "SELECT CAST(SERVERPROPERTY('InstanceDefaultBackupPath') AS nvarchar(4000))").Rows[0][0]
        $path=Join-Path $directory ('course_website_demo_expansion_'+$Label+'_'+[Guid]::NewGuid().ToString('N')+'.bak')
        if (Test-Path -LiteralPath $path) { throw 'Unique backup target already exists.' }
        Demo-Execute $connection "BACKUP DATABASE [$Database] TO DISK=@path WITH COPY_ONLY,CHECKSUM,STOP_ON_ERROR,NAME=N'CourseSpace demonstration expansion'" $null @{'@path'=$path}
        Demo-Execute $connection 'RESTORE VERIFYONLY FROM DISK=@path WITH CHECKSUM,STOP_ON_ERROR' $null @{'@path'=$path}
        $header=(Demo-Query $connection 'RESTORE HEADERONLY FROM DISK=@path' $null @{'@path'=$path}).Rows[0]
        if (-not $header.IsCopyOnly -or -not $header.HasBackupChecksums -or $header.IsDamaged) { throw 'Backup header validation failed.' }
        return [ordered]@{path=$path;bytes=(Get-Item -LiteralPath $path).Length;sha256=(Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant();copyOnly=$true;checksum=$true;verifyOnly='passed'}
    } finally { $connection.Dispose() }
}
function Demo-Restore($Backup) {
    $database='course_website_expand_test_'+[Guid]::NewGuid().ToString('N')
    $connection=Demo-Connect 'master'
    try {
        if ((Demo-Query $connection 'SELECT DB_ID(@name)' $null @{'@name'=$database}).Rows[0][0] -isnot [DBNull]) { throw 'Restore destination exists.' }
        $paths=(Demo-Query $connection "SELECT CAST(SERVERPROPERTY('InstanceDefaultDataPath') AS nvarchar(4000)),CAST(SERVERPROPERTY('InstanceDefaultLogPath') AS nvarchar(4000))").Rows[0]
        $files=Demo-Query $connection 'RESTORE FILELISTONLY FROM DISK=@path' $null @{'@path'=$Backup.path}
        $moves=@();$parameters=@{'@path'=$Backup.path}
        foreach ($file in $files.Rows) {
            if ($file.Type -notin @('D','L')) { throw 'Unexpected database file type.' }
            $directory=if($file.Type -eq 'L'){[string]$paths[1]}else{[string]$paths[0]}
            $extension=if($file.Type -eq 'L'){'.ldf'}else{'.mdf'}
            $destination=Join-Path $directory ($database+'_'+$file.FileId+$extension)
            if (Test-Path -LiteralPath $destination) { throw 'New restore file path already exists.' }
            $moves+="MOVE N'$(([string]$file.LogicalName).Replace("'","''"))' TO N'$($destination.Replace("'","''"))'"
        }
        $script:DemoOwned.Add($database)
        Demo-Execute $connection "RESTORE DATABASE [$database] FROM DISK=@path WITH $($moves -join ','),CHECKSUM,STOP_ON_ERROR,RECOVERY" $null $parameters
        $copy=Demo-Connect $database
        try {
            if ((Demo-Query $copy "DBCC CHECKDB WITH TABLERESULTS,NO_INFOMSGS,ALL_ERRORMSGS").Rows.Count -ne 0) { throw 'Restored CHECKDB reported errors.' }
            if ((Demo-Query $copy 'DBCC CHECKCONSTRAINTS WITH ALL_CONSTRAINTS').Rows.Count -ne 0) { throw 'Restored constraints reported errors.' }
        } finally { $copy.Dispose() }
        return $database
    } finally { $connection.Dispose() }
}
function Demo-Cleanup([string]$Database) {
    if ($Database -notmatch '^course_website_expand_test_[a-f0-9]{32}$' -or -not $script:DemoOwned.Contains($Database)) { throw 'Unsafe disposable-copy cleanup target.' }
    $connection=Demo-Connect 'master'
    try { Demo-Execute $connection "IF DB_ID(N'$Database') IS NOT NULL BEGIN ALTER DATABASE [$Database] SET SINGLE_USER WITH ROLLBACK IMMEDIATE; DROP DATABASE [$Database]; END" }
    finally { $connection.Dispose() }
}
