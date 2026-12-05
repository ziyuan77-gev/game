@echo off
chcp 65001 >nul
setlocal EnableExtensions
cd /d "%~dp0"

set "JAVAC=javac"
set "JAR=jar"
if defined JAVA_HOME (
    if exist "%JAVA_HOME%\bin\javac.exe" set "JAVAC=%JAVA_HOME%\bin\javac.exe"
    if exist "%JAVA_HOME%\bin\jar.exe" set "JAR=%JAVA_HOME%\bin\jar.exe"
)
if exist "%JAR%" goto :start_build

for /f "tokens=1,* delims==" %%A in ('java -XshowSettings:properties -version 2^>^&1 ^| findstr /C:"java.home ="') do set "JAVA_HOME_DETECTED=%%B"
for /f "tokens=*" %%H in ("%JAVA_HOME_DETECTED%") do set "JAVA_HOME_DETECTED=%%H"
if defined JAVA_HOME_DETECTED (
    if exist "%JAVA_HOME_DETECTED%\bin\javac.exe" set "JAVAC=%JAVA_HOME_DETECTED%\bin\javac.exe"
    if exist "%JAVA_HOME_DETECTED%\bin\jar.exe" set "JAR=%JAVA_HOME_DETECTED%\bin\jar.exe"
)

:start_build
if not exist "%JAR%" (
    echo 未找到 jar 工具，请安装 JDK 17 或更高版本，或设置 JAVA_HOME。
    pause
    exit /b 1
)
if exist "%JAVAC%" goto :have_javac
where javac >nul 2>nul
if errorlevel 1 (
    echo 未找到 javac，请安装 JDK 17 或更高版本。
    pause
    exit /b 1
)
set "JAVAC=javac"

:have_javac

if exist build rmdir /s /q build
if exist dist rmdir /s /q dist
mkdir build\classes
mkdir dist
dir /s /b src\main\java\*.java > build\sources.txt

echo 正在编译源码...
"%JAVAC%" --release 17 -encoding UTF-8 -d build\classes @build\sources.txt
if errorlevel 1 goto :failed

echo 正在打包 jar...
"%JAR%" --create --file dist\CasualGames.jar --main-class com.game.Main -C build\classes .
if errorlevel 1 goto :failed

(
    echo @echo off
    echo cd /d "%%~dp0"
    echo start "" javaw -jar "CasualGames.jar"
) > dist\run.bat

(
    echo 休闲小游戏合集 v3.7.1
    echo.
    echo 双击 run.bat 启动，或执行：
    echo java -jar CasualGames.jar
) > dist\说明.txt

echo.
echo 完成：dist\CasualGames.jar
echo 运行：java -jar dist\CasualGames.jar  或双击 dist\run.bat
pause
exit /b 0

:failed
echo.
echo 构建失败，请检查上面的错误信息。
pause
exit /b 1
