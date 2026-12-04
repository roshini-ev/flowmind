@echo off
setlocal
cd /d "%~dp0"

if exist "gateway\.gateway.pid" (
    set /p GW_PID=<"gateway\.gateway.pid"
    echo [INFO] Stopping FLOWMIND Gateway process PID %GW_PID%...
    taskkill /PID %GW_PID% /T /F >nul 2>&1
    del /Q "gateway\.gateway.pid" >nul 2>&1
    echo [INFO] FLOWMIND Gateway stopped.
) else (
    echo [INFO] No .gateway.pid file found. Searching for running flowmind-gateway.jar...
    powershell -NoProfile -Command "Get-CimInstance Win32_Process | Where-Object { $_.CommandLine -like '*flowmind-gateway.jar*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force; Write-Host ('Stopped PID ' + $_.ProcessId) }"
)

endlocal
