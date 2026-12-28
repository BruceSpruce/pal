#!/usr/bin/env bash
# Throwaway Paper server for trying the plugin out: no open ports, data in .test-server/.
#   EULA=TRUE ./test-server.sh start    builds the plugin and (re)starts the server
#   ./test-server.sh cmd "pal spawn"    runs a console command
#   ./test-server.sh stop
#   EULA=TRUE ./test-server.sh upgrade  checks that an update from 0.5.0 and from the latest release
#                                       keeps the bot; other versions: upgrade <version>...
# EULA=TRUE means that you accept https://aka.ms/MinecraftEULA
set -euo pipefail
cd "$(dirname "$0")"
NAME=pal-test
RELEASES=https://github.com/BruceSpruce/pal/releases
UPGRADE=.test-server-upgrade

# Prints pal.yml with one "path: value" per line, so that a lost line names its value. /pal remove changes "active".
flat() {
  awk '
    /^ *#/ || /^ *$/ { next }
    /^ *- / { sub(/^ *- /, ""); print path "[" n++ "]: " $0; next }
    {
      depth = (match($0, /[^ ]/) - 1) / 2; line = substr($0, RSTART); colon = index(line, ":")
      if (substr(line, 1, 2) == "==") colon = 3
      if (!colon) { print path " (continued): " line; next }
      key[depth] = substr(line, 1, colon - 1); value = substr(line, colon + 2)
      path = key[0]; for (i = 1; i <= depth; i++) path = path "." key[i]
      n = 0
      if (path == "active" || value == "") next
      if (path != "mine.cells") { print path ": " value; next }
      count = split(value, cells, " "); for (i = 1; i <= count; i++) print path ": " cells[i]
    }' "$1" | sort
}

# upgrade_errors <version>: saves the log of the server and prints what Pal reported as broken
upgrade_errors() {
  docker logs "pal-upgrade-$1" >"$UPGRADE/$1/server.log" 2>&1
  grep -m 5 -E 'io\.github\.brucespruce|while enabling Pal|\[Pal\] Could not' "$UPGRADE/$1/server.log"
}

# upgrade_start <version> <jar>: starts the server of this version with the JAR and waits for the bot
upgrade_start() {
  local name="pal-upgrade-$1" dir="$UPGRADE/$1"
  rm -f "$dir"/plugins/pal-*.jar
  cp "$2" "$dir/plugins/" || return 1
  docker run -d --rm --name "$name" -v "$PWD/$dir:/data" -e UID="$(id -u)" -e GID="$(id -g)" \
    -e EULA="$EULA" -e TYPE=PAPER -e VERSION=26.3 -e PAPER_BUILD=278 -e MEMORY=2G -e DIFFICULTY=easy \
    -e LEVEL_TYPE=FLAT itzg/minecraft-server:2026.12.1-java25 >/dev/null || return 1
  for _ in $(seq 1 180); do
    docker logs "$name" >"$dir/server.log" 2>&1 || break
    if grep -q 'Done (' "$dir/server.log"; then
      sleep 1 # the bot comes back in the first tick
      if upgrade_errors "$1"; then return 1; fi
      grep -q 'Back after restart' "$dir/server.log" || { echo "  no \"Back after restart\" with ${2##*/}"; return 1; }
      return
    fi
    sleep 1
  done
  echo "  the server did not start with ${2##*/}, see $dir/server.log"
  return 1
}

# upgrade_check <old version> <old jar> <new jar>: prints what got lost, fails if anything did
upgrade_check() {
  trap 'exit 1' TERM # after the running docker command, so that the clean-up finds its container
  local name="pal-upgrade-$1" dir="$UPGRADE/$1" failed=0 bot lost
  local state="$dir/plugins/Pal/pal.yml"
  rcon() { docker exec "$name" rcon-cli -- "$*"; }
  expect() { # <text in the answer> <command>
    local answer
    answer=$(rcon "$2" 2>&1) || true
    [[ "$answer" == *"$1"* ]] || { echo "  /$2: expected \"$1\", got: $answer"; failed=1; }
  }
  mkdir -p "$dir/plugins/Pal"
  cp test-data/upgrade-pal.yml "$state"

  upgrade_start "$1" "$2" || return 1
  rcon gamerule spawn_monsters false >/dev/null
  rcon gamerule advance_time false >/dev/null
  rcon time set day >/dev/null
  docker stop "$name" >/dev/null
  while docker container inspect "$name" >/dev/null 2>&1; do sleep 0.2; done
  flat "$state" >"$dir/before.txt"
  for key in items mine.cells "mine.below: true" station.x; do
    grep -q "^$key" "$dir/before.txt" || { echo "  $1 itself did not keep $key, the check proves nothing"; return 1; }
  done
  bot=$(sed -n 's/^name: //p' "$dir/before.txt")

  upgrade_start "$1" "$3" || return 1
  # read everything before a command changes a setting
  expect "$bot: staying [STAY]" "pal status"
  expect "online: off." "pal idle"
  expect "$bot left" "pal remove"
  grep -q '^active: false' "$state" || { echo "  /pal remove did not save pal.yml"; failed=1; }
  flat "$state" >"$dir/after.txt"
  lost=$(comm -23 "$dir/before.txt" "$dir/after.txt" | cut -c1-200)
  [ -z "$lost" ] || { echo "  lost or changed:"; sed 's/^/    /' <<<"$lost"; failed=1; }

  expect "[AUTO]" "pal spawn $bot"
  expect "[FOLLOW]" "pal follow"
  sleep 2 # errors in a tick show up only in the log
  expect "[STAY]" "pal stay"
  expect "[AUTO]" "pal auto"
  sleep 2
  expect "online: on." "pal idle on"
  expect "online: off." "pal idle off"
  expect "$bot: " "pal status"
  expect "$bot left" "pal remove"

  # another bot must not replace the first one
  flat "$state" >"$dir/before-switch.txt"
  expect "Other: " "pal spawn Other"
  expect "Other left" "pal remove"
  expect "$bot: " "pal spawn $bot"
  expect "iron_pickaxe" "pal status"
  expect "$bot left" "pal remove"
  flat "$state" >"$dir/after-switch.txt"
  lost=$(comm -23 "$dir/before-switch.txt" "$dir/after-switch.txt" | grep -E '^(name|idle|experience|mine\.(den|cells))' || true)
  [ -z "$lost" ] || { echo "  lost after another bot:"; sed 's/^/    /' <<<"$lost"; failed=1; }
  expect "$bot: " "pal spawn"
  expect "$bot left" "pal remove"
  if upgrade_errors "$1"; then failed=1; fi
  return "$failed"
}

upgrade_cleanup() {
  trap '' INT TERM # a second Ctrl+C must not stop the clean-up
  local jobs
  jobs=$(jobs -p)
  [ -z "$jobs" ] || kill $jobs 2>/dev/null || true
  wait || true
  for v in "${versions[@]}"; do docker rm -f "pal-upgrade-$v" >/dev/null 2>&1 || true; done
}

case "${1:-}" in
  start)
    : "${EULA:?set EULA=TRUE to accept the Minecraft EULA}"
    ./gradle.sh -q build
    docker stop "$NAME" >/dev/null 2>&1 || true
    mkdir -p .test-server/plugins
    rm -f .test-server/plugins/pal-*.jar
    cp "$(ls -t build/libs/pal-*.jar | head -1)" .test-server/plugins/
    docker run -d --rm --name "$NAME" -v "$PWD/.test-server:/data" -e UID="$(id -u)" -e GID="$(id -g)" \
      -e EULA="$EULA" -e TYPE=PAPER -e VERSION=26.3 -e PAPER_BUILD=278 -e MEMORY=3G -e DIFFICULTY=easy \
      itzg/minecraft-server:2026.12.1-java25 >/dev/null
    for _ in $(seq 1 120); do
      docker logs "$NAME" 2>&1 | grep -q 'Done (' && { echo "ready"; exit 0; }
      sleep 1
    done
    echo "the server did not start, see: docker logs $NAME" >&2
    exit 1 ;;
  cmd) shift; docker exec "$NAME" rcon-cli -- "$*" ;;
  stop) docker stop "$NAME" ;;
  upgrade)
    : "${EULA:?set EULA=TRUE to accept the Minecraft EULA}"
    shift
    new=$(sed -n 's/^version = "\(.*\)"$/\1/p' build.gradle.kts)
    versions=("$@")
    if [ $# -eq 0 ]; then
      latest=$(curl -sSfL -o /dev/null -w '%{url_effective}' "$RELEASES/latest")
      versions=(0.5.0)
      [ "${latest##*/v}" = 0.5.0 ] || versions+=("${latest##*/v}")
    fi
    trap upgrade_cleanup EXIT
    trap 'exit 130' INT TERM
    ./gradle.sh -q build
    mkdir -p "$UPGRADE/jars"
    for v in "${versions[@]}"; do
      [[ "$v" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "not a version: $v" >&2; exit 1; }
      jar="$UPGRADE/jars/pal-$v.jar"
      if [ ! -f "$jar" ]; then
        curl -sSfL -o "$jar.part" "$RELEASES/download/v$v/pal-$v.jar"
        mv "$jar.part" "$jar"
      fi
    done
    pids=()
    for v in "${versions[@]}"; do
      docker rm -f "pal-upgrade-$v" >/dev/null 2>&1 || true
      mkdir -p "$UPGRADE/$v"
      upgrade_check "$v" "$UPGRADE/jars/pal-$v.jar" "build/libs/pal-$new.jar" >"$UPGRADE/$v/result.txt" 2>&1 &
      pids+=($!)
    done
    code=0
    for i in "${!versions[@]}"; do
      v=${versions[$i]}
      if wait "${pids[$i]}"; then echo "$v -> $new: OK"; else echo "$v -> $new: FAILED"; cat "$UPGRADE/$v/result.txt"; code=1; fi
    done
    exit "$code" ;;
  *) grep '^#  ' "$0"; exit 1 ;;
esac
