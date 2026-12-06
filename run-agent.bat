@echo off
chcp 65001 >nul
cd /d "%~dp0"

echo ========================================
echo   Multi-Agent Stock Market - Console
echo ========================================
echo.

call build.bat
if errorlevel 1 (
    echo.
    echo Build failed, check the messages above.
    pause
    exit /b 1
)

rem No argument means 30 seconds by default; pass a number to change it, e.g. 60
java -Dfile.encoding=UTF-8 -cp target\classes com.stockmarket.presentation.AgentDemo %1

echo.
pause
