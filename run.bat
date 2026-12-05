@echo off
cd /d "%~dp0"
if not exist "dist\CasualGames.jar" (
    echo 未找到 dist\CasualGames.jar，请先运行 build.bat 构建。
    pause
    exit /b 1
)
start "" javaw -jar "dist\CasualGames.jar"
