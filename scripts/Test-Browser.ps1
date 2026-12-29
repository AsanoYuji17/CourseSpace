[CmdletBinding()]
param([switch]$Final, [switch]$Navigation, [string]$EvidenceDirectory = 'docs/evidence/final/regression')
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
& "$PSScriptRoot/Setup-LocalTools.ps1"
$jar = Join-Path $projectRoot 'target/course-website-0.0.1-SNAPSHOT.jar'
if (-not (Test-Path -LiteralPath $jar)) { throw 'Run scripts/Test-Local.ps1 first to build the application.' }
if (-not (Test-Path -LiteralPath "$projectRoot/.tools/browser/node_modules/playwright")) {
    & npm.cmd install --prefix "$projectRoot/.tools/browser" --no-audit --no-fund playwright@1.58.2
    if ($LASTEXITCODE -ne 0) { throw 'Playwright setup failed.' }
}
$server = if ($env:COURSE_DB_SERVER) { $env:COURSE_DB_SERVER } else { '127.0.0.1:1433' }
$database = 'course_website_test_browser_' + [Guid]::NewGuid().ToString('N')
$catalogDatabase = 'course_website_test_catalog_' + [Guid]::NewGuid().ToString('N')
$createdDatabases = [System.Collections.Generic.List[string]]::new()
$processes = [System.Collections.Generic.List[System.Diagnostics.Process]]::new()
$previous = @{}
foreach ($key in @('COURSE_BASE_URL','COURSE_ERROR_BASE_URL','COURSE_EMPTY_BASE_URL','COURSE_AUTH_BASE_URL','COURSE_EVIDENCE_ROOT','COURSE_DEMO_PASSWORD','COURSE_JOURNEY_EVIDENCE_ROOT')) { $previous[$key] = [Environment]::GetEnvironmentVariable($key, 'Process') }
$env:COURSE_EVIDENCE_ROOT = $EvidenceDirectory
if ($PSBoundParameters.ContainsKey('EvidenceDirectory')) {
    $env:COURSE_JOURNEY_EVIDENCE_ROOT = Join-Path (Join-Path $projectRoot $EvidenceDirectory) 'journey'
}

function Start-TestServer([string]$Label, [string]$JdbcUrl) {
    $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
    $listener.Start()
    $port = $listener.LocalEndpoint.Port
    $listener.Stop()
    $arguments = @(
        "`"-Djava.library.path=$projectRoot/.tools/sqljdbc`"",
        "`"-Djdk.net.unixdomain.tmpdir=$projectRoot/.tools/tmp`"",
        '-jar', "`"$jar`"", "--server.port=$port",
        "`"--spring.datasource.url=$JdbcUrl`"", '--spring.datasource.hikari.connection-timeout=500'
    )
    $process = Start-Process -FilePath (Get-Command java).Source -ArgumentList $arguments -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput "$projectRoot/.tools/browser-$Label.out.log" -RedirectStandardError "$projectRoot/.tools/browser-$Label.err.log"
    $processes.Add($process)
    $url = "http://127.0.0.1:$port"
    $deadline = [DateTime]::UtcNow.AddSeconds(30)
    while ([DateTime]::UtcNow -lt $deadline) {
        if ($process.HasExited) { throw "Server $Label exited; see .tools/browser-$Label.err.log" }
        try {
            $request = [System.Net.HttpWebRequest]::Create("$url/")
            $request.AllowAutoRedirect = $false
            $request.Timeout = 500
            $response = $request.GetResponse()
            $response.Close()
            return $url
        } catch { Start-Sleep -Milliseconds 200 }
    }
    throw "Server $Label did not start in 30 seconds."
}

Push-Location $projectRoot
try {
    # A separate, empty SQL Server database lets the browser verify the real empty state.
    $adoServer = $server -replace ':(\d+)$', ',$1'
    $master = [System.Data.SqlClient.SqlConnection]::new("Server=$adoServer;Database=master;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
    try {
        $master.Open()
        $command = $master.CreateCommand()
        $command.CommandText = "CREATE DATABASE [$database]"
        $command.ExecuteNonQuery() | Out-Null
        $createdDatabases.Add($database)
        $master.ChangeDatabase($database)
        $command.CommandText = [System.IO.File]::ReadAllText("$projectRoot/sql/01-schema.sql")
        $command.ExecuteNonQuery() | Out-Null
        # Catalog assertions require the original four-class fixture, never the user's live demo data.
        $master.ChangeDatabase('master')
        $command.CommandText = "CREATE DATABASE [$catalogDatabase]"
        $command.ExecuteNonQuery() | Out-Null
        $createdDatabases.Add($catalogDatabase)
        $master.ChangeDatabase($catalogDatabase)
        foreach ($file in @('01-schema.sql','02-demo-data.sql')) {
            $command.CommandText = [System.IO.File]::ReadAllText("$projectRoot/sql/$file")
            $command.ExecuteNonQuery() | Out-Null
        }
    } finally { $master.Dispose() }
    $options = ';integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true;loginTimeout=1'
    $env:COURSE_BASE_URL = Start-TestServer 'catalog' "jdbc:sqlserver://$server;databaseName=$catalogDatabase$options"
    $env:COURSE_EMPTY_BASE_URL = Start-TestServer 'empty' "jdbc:sqlserver://$server;databaseName=$database$options"
    $env:COURSE_ERROR_BASE_URL = Start-TestServer 'error' "jdbc:sqlserver://127.0.0.1:1;databaseName=unavailable$options"
    & node scripts/browser-check.mjs
    if ($LASTEXITCODE -ne 0) { throw 'Browser checks failed.' }
    if ($Navigation) {
        $convention = [regex]::Match([IO.File]::ReadAllText("$projectRoot/sql/02-demo-data.sql"), 'BCrypt hash of the demonstration password ([^\r\n]+)\.\r?\n')
        if (-not $convention.Success) { throw 'Local fictional credential convention is unavailable.' }
        $env:COURSE_DEMO_PASSWORD = $convention.Groups[1].Value
        & node scripts/navigation-browser-check.mjs
        if ($LASTEXITCODE -ne 0) { throw 'Navigation and profile browser checks failed.' }
        & node scripts/navigation-refinement-browser-check.mjs
        if ($LASTEXITCODE -ne 0) { throw 'Catalog, return navigation or unsaved form checks failed.' }
    }
    # The empty-state browser has finished. Seed only this disposable database for authentication tests.
    $seed = [System.Data.SqlClient.SqlConnection]::new("Server=$adoServer;Database=$database;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
    try {
        $seed.Open()
        $command = $seed.CreateCommand()
        $command.CommandText = [System.IO.File]::ReadAllText("$projectRoot/sql/02-demo-data.sql")
        $command.ExecuteNonQuery() | Out-Null
        $command.CommandText = "UPDATE dbo.accounts SET is_enabled=0 WHERE username=N'S003'"
        $command.ExecuteNonQuery() | Out-Null
    } finally { $seed.Dispose() }
    $env:COURSE_AUTH_BASE_URL = $env:COURSE_EMPTY_BASE_URL
    & node scripts/auth-browser-check.mjs
    if ($LASTEXITCODE -ne 0) { throw 'Authentication browser checks failed.' }
    & node scripts/admin-browser-check.mjs
    if ($LASTEXITCODE -ne 0) { throw 'Administrator browser checks failed.' }
    $enrollmentSeed = [System.Data.SqlClient.SqlConnection]::new("Server=$adoServer;Database=$database;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
    try {
        $enrollmentSeed.Open()
        $command = $enrollmentSeed.CreateCommand()
        $command.CommandText = [System.IO.File]::ReadAllText("$projectRoot/src/test/resources/sql/enrollment-browser-fixture.sql")
        $command.ExecuteNonQuery() | Out-Null
    } finally { $enrollmentSeed.Dispose() }
    & node scripts/enrollment-browser-check.mjs
    if ($LASTEXITCODE -ne 0) { throw 'Student enrollment browser checks failed.' }
    $contentSeed = [System.Data.SqlClient.SqlConnection]::new("Server=$adoServer;Database=$database;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
    try {
        $contentSeed.Open()
        $command = $contentSeed.CreateCommand()
        $command.CommandText = [System.IO.File]::ReadAllText("$projectRoot/src/test/resources/sql/content-browser-fixture.sql")
        $command.ExecuteNonQuery() | Out-Null
    } finally { $contentSeed.Dispose() }
    & node scripts/content-browser-check.mjs
    if ($LASTEXITCODE -ne 0) { throw 'Shared teaching content browser checks failed.' }
    $gradesSeed = [System.Data.SqlClient.SqlConnection]::new("Server=$adoServer;Database=$database;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
    try {
        $gradesSeed.Open()
        $command = $gradesSeed.CreateCommand()
        $command.CommandText = [System.IO.File]::ReadAllText("$projectRoot/src/test/resources/sql/grades-browser-fixture.sql")
        $command.ExecuteNonQuery() | Out-Null
    } finally { $gradesSeed.Dispose() }
    & node scripts/grades-browser-check.mjs
    if ($LASTEXITCODE -ne 0) { throw 'Teacher roster and grades browser checks failed.' }
    if ($Final) {
        # A new JVM starts from the packaged JAR; the final journey creates its own data through UI.
        $env:COURSE_AUTH_BASE_URL = Start-TestServer 'final' "jdbc:sqlserver://$server;databaseName=$database$options"
        & node scripts/final-journey-check.mjs
        if ($LASTEXITCODE -ne 0) { throw 'Final cross-module demonstration failed.' }
    }
} finally {
    foreach ($process in $processes) {
        if (-not $process.HasExited) { Stop-Process -Id $process.Id -Force; $process.WaitForExit() }
        $process.Dispose()
    }
    foreach ($key in $previous.Keys) { [Environment]::SetEnvironmentVariable($key, $previous[$key], 'Process') }
    foreach ($ownedDatabase in $createdDatabases) {
        if ($ownedDatabase -notmatch '^course_website_test_(browser|catalog)_[a-f0-9]{32}$') { throw 'Unsafe cleanup target.' }
        $cleanupServer = $server -replace ':(\d+)$', ',$1'
        $cleanup = [System.Data.SqlClient.SqlConnection]::new("Server=$cleanupServer;Database=master;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=5")
        try {
            $cleanup.Open()
            $command = $cleanup.CreateCommand()
            $command.CommandText = "ALTER DATABASE [$ownedDatabase] SET SINGLE_USER WITH ROLLBACK IMMEDIATE; DROP DATABASE [$ownedDatabase]"
            $command.ExecuteNonQuery() | Out-Null
        } finally { $cleanup.Dispose() }
    }
    Pop-Location
}
