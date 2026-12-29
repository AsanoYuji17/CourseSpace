[CmdletBinding()]
param([ValidateRange(1, 65535)][int]$Port = 8080)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$baseUrl = "http://127.0.0.1:$Port"

function Test-PortListening {
    $client = [System.Net.Sockets.TcpClient]::new()
    try {
        $connection = $client.ConnectAsync('127.0.0.1', $Port)
        return ($connection.Wait(500) -and $client.Connected)
    } catch { return $false }
    finally { $client.Dispose() }
}

function Test-CourseWebsite {
    try {
        $page = Invoke-WebRequest -UseBasicParsing -Uri "$baseUrl/login" -TimeoutSec 2
        return ($page.StatusCode -eq 200 -and
            $page.Content -match '<title>登录 · 课程教学网站</title>' -and
            $page.Content -match 'name="username"')
    } catch { return $false }
}

function Open-CourseWebsite {
    # Check a database-backed page before claiming the website is ready.
    try {
        $page = Invoke-WebRequest -UseBasicParsing -Uri "$baseUrl/courses" -TimeoutSec 10
        if ($page.StatusCode -ne 200) { throw '课程目录未就绪。' }
    } catch {
        throw '网站已响应，但课程数据无法读取。请确认 SQL Server 正在运行，并查看网站运行窗口中的报错。'
    }
    Start-Process -FilePath "$baseUrl/courses"
    Write-Host "已打开 $baseUrl/courses" -ForegroundColor Green
}

# A second double-click during startup should not create another Java process.
$mutex = [System.Threading.Mutex]::new($false, "Local\CourseSpace-Launcher-$Port")
$ownsMutex = $false
try {
    try { $ownsMutex = $mutex.WaitOne(0) }
    catch [System.Threading.AbandonedMutexException] { $ownsMutex = $true }
    if (-not $ownsMutex) {
        Write-Host '网站正在启动，准备好后会自动打开页面。'
        exit 0
    }

    if (Test-PortListening) {
        if (-not (Test-CourseWebsite)) {
            throw "端口 $Port 已被占用，且未检测到就绪的课程网站。请检查原运行窗口，或先关闭占用该端口的程序。"
        }
        Write-Host '课程网站已在运行，直接打开页面。'
        Open-CourseWebsite
        exit 0
    }

    if (-not (Get-Command java -ErrorAction SilentlyContinue)) {
        throw '找不到 Java。请先安装 JDK 21，并将 java 加入 PATH。'
    }

    $startScript = Join-Path $PSScriptRoot 'Start-Local.ps1'
    $powershell = Join-Path $PSHOME 'powershell.exe'
    # Keep this interactive window open for logs, startup errors and Ctrl+C.
    $server = Start-Process -FilePath $powershell -ArgumentList @(
        '-NoLogo', '-NoProfile', '-NoExit', '-ExecutionPolicy', 'Bypass',
        '-File', "`"$startScript`"", '-Port', $Port
    ) -WorkingDirectory $projectRoot -WindowStyle Normal -PassThru

    Write-Host '正在启动课程网站，首次构建可能需要几分钟……'
    Write-Host '请保留新打开的网站运行窗口；停止网站时在该窗口按 Ctrl+C。'
    $deadline = [DateTime]::UtcNow.AddMinutes(3)
    while ([DateTime]::UtcNow -lt $deadline) {
        if ($server.HasExited) { throw '网站运行窗口已关闭，启动已取消。' }
        if (Test-CourseWebsite) {
            Open-CourseWebsite
            exit 0
        }
        Start-Sleep -Milliseconds 750
    }
    throw '等待网站启动超时。请查看网站运行窗口；如果仍在下载依赖，完成后再次双击启动文件。'
} catch {
    Write-Host "启动失败：$($_.Exception.Message)" -ForegroundColor Red
    exit 1
} finally {
    if ($ownsMutex) { $mutex.ReleaseMutex() }
    $mutex.Dispose()
}
