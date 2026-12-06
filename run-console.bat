@echo off
chcp 65001 >nul
cd /d "%~dp0"

echo ========================================
echo   Multi-Agent Stock Market - Full Console Demo
echo ========================================
echo.

call build.bat
if errorlevel 1 (
    echo.
    echo Build failed, check the messages above.
    pause
    exit /b 1
)

java -Dfile.encoding=UTF-8 -cp target\classes com.stockmarket.MarketSimulation

echo.
pause
