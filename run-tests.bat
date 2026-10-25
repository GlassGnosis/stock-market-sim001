@echo off
chcp 65001 >nul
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
dir /s /b src\main\java\*.java > target\sources.txt
javac --release 17 -encoding UTF-8 -cp "target\junit-console.jar;docs\uml\tools\plantuml.jar" -d target\classes @target\sources.txt
if errorlevel 1 goto fail
rem 配置文件也要进 target\classes，否则 Config 在类路径上找不到它
xcopy src\main\resources\config.properties target\classes\ /Y >nul
echo       OK

echo [2/3] Compiling test sources ...
if not exist target\test-classes mkdir target\test-classes
javac --release 17 -encoding UTF-8 -cp "target\classes;target\junit-console.jar" -d target\test-classes src\test\java\com\stockmarket\business\MatchingEngineTest.java
if errorlevel 1 goto fail
echo       OK

echo [3/3] Running tests ...
echo.
java -Dfile.encoding=UTF-8 -jar target\junit-console.jar execute --class-path "target\classes;target\test-classes;src\main\resources" --select-class com.stockmarket.business.MatchingEngineTest --details=tree --disable-ansi-colors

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
