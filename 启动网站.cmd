@echo off
setlocal
cd /d "%~dp0"
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\Open-Local.ps1" %*
if errorlevel 1 (
    echo.
    echo Website startup failed. Please review the message above.
    pause
    exit /b 1
)
endlocal
