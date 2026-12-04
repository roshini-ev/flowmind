@echo off
setlocal
cd /d "%~dp0"

echo ============================================================
echo   FLOWMIND - Windows Laptop Serial Gateway
echo ============================================================
echo.

if not exist ".env" (
    echo [WARNING] .env file not found in %cd%.
    echo           Copy .env.example to .env and set FLOWMIND_BACKEND_URL and FLOWMIND_DEVICE_API_KEY.
    echo.
)

if not exist "gateway\target\flowmind-gateway.jar" (
    echo [INFO] Building gateway JAR with Maven...
    pushd gateway
    call mvn -q package -DskipTests
    if errorlevel 1 (
        popd
        echo [ERROR] Failed to build gateway JAR. Ensure Java 21 and Maven are installed.
        pause
        exit /b 1
    )
    popd
)

echo [INFO] Starting FLOWMIND Gateway (press Ctrl+C or run "Stop FLOWMIND Gateway.bat" to stop)...
echo.
java -jar "gateway\target\flowmind-gateway.jar" %*
endlocal
