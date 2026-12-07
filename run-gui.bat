@echo off
chcp 65001 >nul
cd /d "%~dp0"

echo ========================================
echo   Multi-Agent Stock Market - GUI
echo ========================================
echo.

call build.bat
if errorlevel 1 (
    echo.
    echo Build failed, check the messages above.
    pause
    exit /b 1
)

rem Extra arguments are passed through, e.g. --snapshot to save a PNG and exit
java -Dfile.encoding=UTF-8 --module-path lib\javafx --add-modules javafx.controls,javafx.swing -cp target\classes com.stockmarket.presentation.gui.GuiLauncher %*

echo.
pause
