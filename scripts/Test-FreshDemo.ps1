[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$evidence = Join-Path $root ('docs/evidence/fresh-demo/' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $evidence -Force | Out-Null
$checks = [System.Collections.Generic.List[string]]::new()
$runs = [System.Collections.Generic.List[object]]::new()
$previousPassword = $env:COURSE_DEMO_PASSWORD
$previousServer = $env:COURSE_DB_SERVER
$env:COURSE_DB_SERVER = '127.0.0.1:1433'
. "$PSScriptRoot/DemoData-Tools.ps1"
$result = [ordered]@{ passed=$false; checks=$checks; limitation='CMD invoked directly; physical mouse double-click, forced-window-close cleanup and first-time tool download not tested.' }

function Assert-Check([bool]$Condition, [string]$Message) {
    if (-not $Condition) { throw $Message }
    $checks.Add($Message)
    Write-Host "PASS: $Message"
}
function Snapshot-Database([string]$Name) {
    if ($Name -ne 'course_website_demo' -and $Name -notmatch '^course_website_fresh_demo_[a-f0-9]{32}$') { throw 'Unexpected snapshot target.' }
    $connection = [System.Data.SqlClient.SqlConnection]::new("Server=127.0.0.1,1433;Database=$Name;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Pooling=False")
    try { $connection.Open(); return Demo-Snapshot $connection } finally { $connection.Dispose() }
}
function Start-Run([string]$Label, [string]$ExtraArguments = '', [bool]$ExpectedFailure = $false, [hashtable]$ExtraEnvironment = @{}) {
    $info = [System.Diagnostics.ProcessStartInfo]::new()
    $info.WorkingDirectory = 'C:\'
    if ($ExpectedFailure) {
        $info.FileName = Join-Path $PSHOME 'powershell.exe'
        $info.Arguments = '-NoProfile -ExecutionPolicy Bypass -File "' + (Join-Path $PSScriptRoot 'Start-FreshDemo.ps1') + '" ' + $ExtraArguments
    } else {
        $info.FileName = $env:ComSpec
        $info.Arguments = '/d /s /c ""' + (Join-Path $root '全新测试演示.cmd') + '" ' + $ExtraArguments + '"'
    }
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.WindowStyle = [System.Diagnostics.ProcessWindowStyle]::Hidden
    $info.RedirectStandardInput = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $info.StandardOutputEncoding = [System.Text.Encoding]::UTF8
    $info.StandardErrorEncoding = [System.Text.Encoding]::UTF8
    # Hostile inherited defaults must not redirect a new copy to the source.
    $info.EnvironmentVariables['COURSE_DB_NAME'] = 'course_website_demo'
    $info.EnvironmentVariables['COURSE_DB_SERVER'] = 'unreachable.invalid:1'
    $info.EnvironmentVariables['COURSE_PORT'] = '8080'
    $info.EnvironmentVariables['SPRING_DATASOURCE_URL'] = 'jdbc:sqlserver://127.0.0.1:1433;databaseName=course_website_demo;integratedSecurity=true;encrypt=true;trustServerCertificate=true'
    foreach ($key in $ExtraEnvironment.Keys) { $info.EnvironmentVariables[$key] = $ExtraEnvironment[$key] }
    $process = [System.Diagnostics.Process]::Start($info)
    $run = [pscustomobject]@{ label=$Label; process=$process; stdout=$process.StandardOutput.ReadToEndAsync(); stderr=$process.StandardError.ReadToEndAsync(); session=$null; path=$null }
    $runs.Add($run)
    if ($ExpectedFailure) {
        if (-not $process.WaitForExit(30000)) { throw "Failure test $Label timed out." }
        foreach ($file in @(Get-ChildItem -Path (Join-Path $root '.tools/fresh-demo/*/session.json') -ErrorAction SilentlyContinue)) {
            $session = Get-Content -LiteralPath $file.FullName -Raw -Encoding UTF8 | ConvertFrom-Json
            if ($session.launcherProcessId -eq $process.Id) { $run.session = $session; $run.path = $file.FullName; break }
        }
        return $run
    }
    $childIds = [System.Collections.Generic.HashSet[int]]::new()
    [void]$childIds.Add($process.Id)
    $deadline = [DateTime]::UtcNow.AddSeconds(120)
    while ([DateTime]::UtcNow -lt $deadline) {
        Get-CimInstance Win32_Process -Filter "ParentProcessId = $($process.Id)" | ForEach-Object { [void]$childIds.Add($_.ProcessId) }
        foreach ($file in @(Get-ChildItem -Path (Join-Path $root '.tools/fresh-demo/*/session.json') -ErrorAction SilentlyContinue)) {
            try { $session = Get-Content -LiteralPath $file.FullName -Raw -Encoding UTF8 | ConvertFrom-Json } catch { continue }
            if ($childIds.Contains([int]$session.launcherProcessId) -or $session.launcherParentProcessId -eq $process.Id) {
                $run.session = $session; $run.path = $file.FullName
                if ($session.status -eq 'ready') { return $run }
                if ($session.status -eq 'failed') { throw "Launcher $Label failed: $($session.error)" }
            }
        }
        if ($process.HasExited) { throw "Launcher $Label exited: $($run.stdout.Result) $($run.stderr.Result)" }
        Start-Sleep -Milliseconds 400
    }
    throw "Launcher $Label timed out."
}
function Stop-Run($Run) {
    if (-not $Run.process.HasExited) {
        $Run.process.StandardInput.WriteLine('')
        $Run.process.StandardInput.Flush()
        if (-not $Run.process.WaitForExit(30000)) { throw "Run $($Run.label) failed to stop normally." }
    }
    [System.IO.File]::WriteAllText((Join-Path $evidence ($Run.label + '.out.log')), $Run.stdout.Result)
    [System.IO.File]::WriteAllText((Join-Path $evidence ($Run.label + '.err.log')), $Run.stderr.Result)
}

try {
    $sourceBefore = Snapshot-Database 'course_website_demo'
    $receipt = Get-Content -LiteralPath (Join-Path $root 'docs/evidence/demo-expansion/39f2d76dbe7449778be3d33d783b71f6/result.json') -Raw -Encoding UTF8 | ConvertFrom-Json
    $tokens = $null; $parseErrors = $null
    [System.Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot 'Start-FreshDemo.ps1'), [ref]$tokens, [ref]$parseErrors) | Out-Null
    Assert-Check ($parseErrors.Count -eq 0) 'Launcher parses in Windows PowerShell 5.1'

    $first = Start-Run 'first'
    Assert-Check (Demo-Same (Snapshot-Database $first.session.database) $receipt.after.snapshot) 'First CMD launch restores the exact expanded backup, despite inherited source DB overrides'
    $env:COURSE_DEMO_PASSWORD = 'Demo@2026'
    & node "$PSScriptRoot/fresh-demo-browser-check.mjs" delete ($first.session.url -replace '/courses$', '') '-' $evidence
    if ($LASTEXITCODE -ne 0) { throw 'Deletion browser check failed.' }
    $firstAfterDelete = Snapshot-Database $first.session.database
    Assert-Check ($firstAfterDelete.chapters.count -eq 29) 'A real browser chapter deletion persists only in the first copy'

    $second = Start-Run 'second' '-NoBrowser'
    Assert-Check ($first.session.database -ne $second.session.database -and $first.session.port -ne $second.session.port) 'Repeated launch creates another database and port while the first copy remains running'
    Assert-Check (Demo-Same (Snapshot-Database $second.session.database) $receipt.after.snapshot) 'Second copy returns all eight tables to the complete original backup state'
    Assert-Check ((Snapshot-Database $first.session.database).chapters.count -eq 29) 'Creating the second copy does not overwrite the first copy or its changes'
    & node "$PSScriptRoot/fresh-demo-browser-check.mjs" compare ($first.session.url -replace '/courses$', '') ($second.session.url -replace '/courses$', '') $evidence
    if ($LASTEXITCODE -ne 0) { throw 'Independent-session browser check failed.' }
    Assert-Check $true 'Browser confirms restored chapters, independent same-host logins and zero console/page/HTTP errors'

    $invalidBackup = Join-Path $evidence 'invalid-backup.bak'
    [System.IO.File]::WriteAllText($invalidBackup, 'Not the approved SQL Server backup')
    $invalid = Start-Run 'invalid-backup' ('-NoBrowser -BackupPath "' + $invalidBackup + '"') $true
    Assert-Check ($invalid.process.ExitCode -eq 1 -and $invalid.session.error -match '备份校验失败' -and -not $invalid.session.snapshotVerified) 'An altered backup is refused before restoring a database'
    Stop-Run $invalid

    $missing = Start-Run 'missing-backup' ('-NoBrowser -BackupPath "' + (Join-Path $evidence 'missing-backup.bak') + '"') $true
    Assert-Check ($missing.process.ExitCode -eq 1 -and $missing.session.status -eq 'failed' -and -not $missing.session.snapshotVerified) 'A missing backup fails without falling back to the source database'
    Stop-Run $missing

    $broken = Start-Run 'startup-failure' '-NoBrowser' $true @{'SPRING_DATASOURCE_DRIVER_CLASS_NAME'='missing.driver.Class'}
    Assert-Check ($broken.process.ExitCode -eq 1 -and $broken.session.snapshotVerified -and $broken.session.databaseCleaned) 'A real application startup failure cleans the restored copy'
    Stop-Run $broken

    Stop-Run $first
    $firstStopped = Get-Content -LiteralPath $first.path -Raw -Encoding UTF8 | ConvertFrom-Json
    Assert-Check ($first.process.ExitCode -eq 0 -and $firstStopped.databaseCleaned) 'Pressing Enter stops and cleans only the first run'
    Assert-Check ((Invoke-WebRequest -UseBasicParsing $second.session.url -TimeoutSec 10).StatusCode -eq 200) 'Stopping the first run leaves the second website available'
    Stop-Run $second
    $secondStopped = Get-Content -LiteralPath $second.path -Raw -Encoding UTF8 | ConvertFrom-Json
    Assert-Check ($second.process.ExitCode -eq 0 -and $secondStopped.databaseCleaned) 'Pressing Enter also stops and cleans the second run'
    $master = Demo-Connect 'master'
    try {
        $leftovers = Demo-Query $master 'SELECT COUNT(*) FROM sys.databases WHERE name IN(@a,@b)' $null @{'@a'=$first.session.database;'@b'=$second.session.database}
        Assert-Check ($leftovers.Rows[0][0] -eq 0) 'Both databases created by this test are absent after normal stop'
    } finally { $master.Dispose() }
    Assert-Check (Demo-Same $sourceBefore (Snapshot-Database 'course_website_demo')) 'Source database data and schema snapshots are unchanged'
    Assert-Check (((Get-FileHash -LiteralPath $receipt.backupAfter.path -Algorithm SHA256).Hash.ToLowerInvariant()) -ceq $receipt.backupAfter.sha256) 'The complete baseline backup remains unchanged'
    $result.passed = $true
    $result['count'] = $checks.Count
} catch {
    $result['error'] = $_.Exception.Message
    throw
} finally {
    foreach ($run in $runs) { try { Stop-Run $run } catch { $result['stopError'] = $_.Exception.Message } }
    $env:COURSE_DEMO_PASSWORD = $previousPassword
    $env:COURSE_DB_SERVER = $previousServer
    $result | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath (Join-Path $evidence 'result.json') -Encoding UTF8
}
Write-Host "RESULT: $($checks.Count) passed, 0 failed. Evidence: $evidence"
