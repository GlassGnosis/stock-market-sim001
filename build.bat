@echo off
chcp 65001 >nul
setlocal enabledelayedexpansion
rem Compile all sources. GUI parts need JavaFX on the module path.
cd /d "%~dp0"

if not exist target\classes mkdir target\classes
if not exist lib\javafx (
    echo [ERROR] lib\javafx not found - GUI cannot be compiled.
    echo         Make sure lib\javafx exists and contains javafx-*.jar
    exit /b 1
)

rem javac's @argfile has two traps:
rem   1) it splits on spaces, so every path must be quoted
rem   2) it treats backslash as escape, so C:\Users becomes C:Users
rem With a project path like "...\1.xxx (Maven)\stock-sim" both traps fire and
rem javac reports "invalid flag" or "file not found". Hence quotes + forward slashes.
(
    for /f "delims=" %%f in ('dir /s /b src\main\java\*.java') do (
        set "P=%%f"
        echo "!P:\=/!"
    )
) > target\sources.txt

rem DiagramGenerator needs PlantUML. That jar is not in the repo, so when it is
rem missing we drop just that one class and compile everything else.
set "SRC_LIST=target\sources.txt"
if not exist docs\uml\tools\plantuml.jar (
    echo [NOTE] plantuml.jar not found, skipping DiagramGenerator
    findstr /v /c:"DiagramGenerator" target\sources.txt > target\sources-nopuml.txt
    set "SRC_LIST=target\sources-nopuml.txt"
)

javac --release 17 -encoding UTF-8 --module-path lib\javafx --add-modules javafx.controls,javafx.swing -cp "target\junit-console.jar;docs\uml\tools\plantuml.jar" -d target\classes @%SRC_LIST%
if errorlevel 1 exit /b 1

rem javac does not copy resources, so the config file is copied separately
xcopy src\main\resources\config.properties target\classes\ /Y >nul
exit /b 0
