@echo off
chcp 65001 >nul
setlocal enabledelayedexpansion
cd /d "%~dp0"

echo ========================================
echo   Matching Engine Unit Tests
echo ========================================
echo.

echo [1/3] Compiling main sources ...
if not exist target\classes mkdir target\classes
if not exist target\junit-console.jar (
    echo ERROR: target\junit-console.jar not found
    goto fail
)
if not exist lib\javafx (
    echo ERROR: JavaFX runtime not found: lib\javafx
    echo        The GUI classes need it to compile. See the docs folder.
    goto fail
)
rem quoted + forward slashes, see the note in build.bat
(
    for /f "delims=" %%f in ('dir /s /b src\main\java\*.java') do (
        set "P=%%f"
        echo "!P:\=/!"
    )
) > target\sources.txt
set "SRC_LIST=target\sources.txt"
if not exist docs\uml\tools\plantuml.jar (
    echo       note: plantuml.jar missing, skipping DiagramGenerator
    findstr /v /c:"DiagramGenerator" target\sources.txt > target\sources-nopuml.txt
    set "SRC_LIST=target\sources-nopuml.txt"
)
javac --release 17 -encoding UTF-8 --module-path lib\javafx --add-modules javafx.controls,javafx.swing -cp "target\junit-console.jar;docs\uml\tools\plantuml.jar" -d target\classes @%SRC_LIST%
if errorlevel 1 goto fail
rem config.properties must also land in target\classes, or Config cannot find it
xcopy src\main\resources\config.properties target\classes\ /Y >nul
echo       OK

echo [2/3] Compiling test sources ...
if not exist target\test-classes mkdir target\test-classes
(
    for /f "delims=" %%f in ('dir /s /b src\test\java\*.java') do (
        set "P=%%f"
        echo "!P:\=/!"
    )
) > target\test-sources.txt
javac --release 17 -encoding UTF-8 -cp "target\classes;target\junit-console.jar" -d target\test-classes @target\test-sources.txt
if errorlevel 1 goto fail
echo       OK

echo [3/3] Running tests ...
echo.
java -Dfile.encoding=UTF-8 -jar target\junit-console.jar execute --class-path "target\classes;target\test-classes;src\main\resources" --scan-class-path target\test-classes --details=tree --disable-ansi-colors

echo.
echo ========================================
echo   Check "tests failed" above: 0 = all passed
echo ========================================
goto end

:fail
echo.
echo FAILED - see the error message above

:end
echo.
pause
