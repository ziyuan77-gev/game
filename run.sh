#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if [ ! -f dist/CasualGames.jar ]; then
    echo "未找到 dist/CasualGames.jar，请先运行 ./build.sh" >&2
    exit 1
fi
exec java -jar dist/CasualGames.jar
