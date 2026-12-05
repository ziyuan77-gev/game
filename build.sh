#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

JAVAC="${JAVAC:-javac}"
JAR="${JAR:-jar}"

if ! command -v "$JAR" >/dev/null 2>&1; then
    JAVA_HOME_BIN="$(java -XshowSettings:properties -version 2>&1 \
        | sed -n 's/^[[:space:]]*java.home = //p' \
        | tr -d '\r')/bin"
    JAR="$JAVA_HOME_BIN/jar"
fi
if ! command -v "$JAR" >/dev/null 2>&1; then
    echo "未找到 jar 工具，请安装 JDK 17 或更高版本。" >&2
    exit 1
fi
if ! command -v "$JAVAC" >/dev/null 2>&1; then
    echo "未找到 javac，请安装 JDK 17 或更高版本。" >&2
    exit 1
fi

rm -rf build dist
mkdir -p build/classes dist
find src/main/java -name '*.java' | sort > build/sources.txt

echo "编译源码..."
"$JAVAC" --release 17 -encoding UTF-8 -d build/classes @build/sources.txt

echo "打包 jar..."
"$JAR" --create --file dist/CasualGames.jar --main-class com.game.Main -C build/classes .

printf '@echo off\r\ncd /d "%%~dp0"\r\nstart "" javaw -jar "CasualGames.jar"\r\n' > dist/run.bat
printf '休闲小游戏合集 v3.7.1\r\n\r\n双击 run.bat 启动，或执行：\r\njava -jar CasualGames.jar\r\n' > dist/说明.txt

echo
echo "完成：dist/CasualGames.jar"
echo "运行：java -jar dist/CasualGames.jar  或双击 dist/run.bat"
