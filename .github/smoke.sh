#!/bin/bash
# Запускает настоящий сервер Fabric с модом и проверяет, что он загрузился и отвечает на команды.
# smoke.sh <jar мода> <версия игры> <fabric-loader> <fabric-api> [порт]
set -euo pipefail
jar=$(realpath "$1") game=$2 loader=$3 api=$4 port=${5:-25599}
dir=$(mktemp -d); trap 'kill ${pid:-} 2>/dev/null || true; rm -rf "$dir"' EXIT
cd "$dir"; mkdir mods; cp "$jar" mods/
get() { curl -fsSL --retry 3 -m 120 -o "$1" "$2"; }
get server.jar "https://meta.fabricmc.net/v2/versions/loader/$game/$loader/2.0.1/server/jar"
get mods/fabric-api.jar "https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/$api/fabric-api-$api.jar"
echo eula=true > eula.txt
printf '%s\n' "server-port=$port" server-ip=127.0.0.1 online-mode=false view-distance=4 pause-when-empty-seconds=-1 sync-chunk-writes=false > server.properties
mkfifo in; java -Xmx2G -jar server.jar nogui < in > log 2>&1 & pid=$!
exec 3> in
fail() { echo "ОШИБКА $game: $1"; tail -60 log; exit 1; }
await() { for _ in $(seq "$2"); do grep -qF -- "$1" log && return; kill -0 $pid 2>/dev/null || break; sleep 1; done; fail "нет в логе: $1"; }
await 'Done (' 180
# мобы нужны, чтобы загрузились их классы и применились миксины
printf '%s\n' 'forceload add 0 0' 'utils reload' 'warps' 'seen nobody' 'summon creeper 0 100 0' 'summon enderman 0 100 0' >&3
await 'Настройки перечитаны' 20; await 'Варпов пока нет' 20; await 'Такого игрока ещё не было' 20
await 'Summoned new Creeper' 20; await 'Summoned new Enderman' 20
echo stop >&3
for _ in $(seq 120); do kill -0 $pid 2>/dev/null || break; sleep 1; done
kill -0 $pid 2>/dev/null && fail "сервер не остановился"
wait $pid || fail "сервер завершился с ошибкой"
if grep -E 'Mixin apply.*failed|InvalidInjection|/(ERROR|FATAL)\]' log; then fail "ошибки в логе"; fi
echo "Сервер $game с модом работает"
