#!/usr/bin/env bash
# Throwaway Paper server for trying the plugin out: no open ports, data in .test-server/.
#   EULA=TRUE ./test-server.sh start    builds the plugin and (re)starts the server
#   ./test-server.sh cmd "pal spawn"    runs a console command
#   ./test-server.sh stop
#   EULA=TRUE ./test-server.sh upgrade  checks that an update from 0.5.0 and from the latest release
#                                       keeps the bot; other versions: upgrade <version>...
#   EULA=TRUE ./test-server.sh protection [pal.jar]
#                                       checks that the bot gets out of a hole in the spawn protection
#                                       and digs its shelter outside it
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

# protection_rcon <command>
protection_rcon() { docker exec "$PROTECTION" rcon-cli -- "$*" 2>&1; }

# protection_block <x> <y> <z> <block>: whether this block is there
protection_block() { [[ "$(protection_rcon "execute if block $*")" == *passed* ]]; }

# protection_height: prints the height of the bot's feet
protection_height() {
  local status
  status=$(protection_rcon pal status) || true
  [[ "$status" =~ \ at\ (-?[0-9]+)\ (-?[0-9]+)\ (-?[0-9]+) ]] && echo "${BASH_REMATCH[2]}"
}

# protection_start <data directory> <jar>: starts a fresh flat world, grass at -61 and bedrock at -64
protection_start() {
  mkdir "$1/plugins"
  cp "$2" "$1/plugins/"
  # the protection works only on a server with an operator
  echo '[{"uuid":"00000000-0000-4000-8000-000000000001","name":"Operator","level":4,"bypassesPlayerLimit":false}]' >"$1/ops.json"
  docker run -d --rm --name "$PROTECTION" -v "$1:/data" -e UID="$(id -u)" -e GID="$(id -g)" \
    -e EULA="$EULA" -e TYPE=PAPER -e VERSION=26.3 -e PAPER_BUILD=278 -e MEMORY=2G -e DIFFICULTY=easy \
    -e LEVEL_TYPE=FLAT -e GENERATE_STRUCTURES=false -e SPAWN_PROTECTION=16 \
    itzg/minecraft-server:2026.12.1-java25 >/dev/null || return 1
  for _ in $(seq 1 180); do
    docker logs "$PROTECTION" >"$1/server.log" 2>&1 || break
    if grep -q 'Done (' "$1/server.log"; then
      sleep 1
      protection_rcon gamerule spawn_monsters false >/dev/null
      protection_rcon gamerule advance_time false >/dev/null
      protection_rcon setworldspawn 0 -60 0 >/dev/null
      return
    fi
    sleep 1
  done
  echo "the server did not start, see $1/server.log" >&2
  return 1
}

# protection_bot <x> <z> <range>: puts a new bot without items at the world spawn, on STAY, and repairs the ground around x z
protection_bot() {
  local x=$1 z=$2 range=$3
  layer() { protection_rcon "fill $((x - range)) $1 $((z - range)) $((x + range)) $2 $((z + range)) $3"; }
  protection_rcon pal remove >/dev/null || true
  protection_rcon pal spawn Jeff >/dev/null
  protection_rcon pal stay >/dev/null
  sleep 2 # the chunks around it have to be loaded
  {
    layer -63 -62 dirt
    layer -61 -61 grass_block
    layer -60 -57 air
    protection_rcon clear Jeff
    protection_rcon "tp Jeff 0.5 -60 0.5"
  } >/dev/null
}

# protection_hole <x> <z> [width]: puts a new bot with some dirt into a hole 3 deep and 1 x 1 or wider, on STAY
protection_hole() {
  local x=$1 z=$2 more=$((${3:-1} - 1))
  protection_bot "$x" "$z" 20
  {
    protection_rcon "fill $x -63 $z $((x + more)) -61 $((z + more)) air"
    protection_rcon give Jeff dirt 16
    protection_rcon "tp Jeff $x.5 -63 $z.5"
  } >/dev/null
  sleep 1
  protection_block "$x" -61 "$z" air && protection_block "$((x + more + 1))" -61 "$z" grass_block && [ "$(protection_height)" = -63 ] && return
  echo "  could not put the bot into a hole: $(protection_rcon pal status)"
  return 1
}

# protection_closes <x> <z>: whether the bot closes a hole here over its head within 10 seconds
protection_closes() {
  protection_rcon pal idle on >/dev/null
  protection_rcon pal auto >/dev/null
  for _ in $(seq 1 10); do
    sleep 1
    protection_block "$1" -61 "$2" air || return 0
  done
  return 1
}

# protection_active: the bot can close a hole outside the area, but not inside. This holds for every version: an old one
# is refused, a new one asks the server first, and without the protection both would close the hole inside too.
protection_active() {
  protection_hole 40 40 || return 1
  protection_closes 40 40 || { echo "  the bot does not close a hole outside the area either"; return 1; }
  protection_hole 5 5 || return 1
  if protection_closes 5 5; then echo "  the bot can place blocks inside the area"; return 1; fi
}

# protection_scenario <name> <day|night> <idle on|off> <order> [width of the hole]: the bot has to stand on the surface within a minute
protection_scenario() {
  local up=0
  if protection_hole 5 5 "${5:-1}"; then
    protection_rcon time set "$2" >/dev/null
    protection_rcon pal idle "$3" >/dev/null
    protection_rcon pal "$4" >/dev/null
    for _ in $(seq 1 60); do
      sleep 1
      # twice in a row, so that a jump does not count
      if [ "$(protection_height)" = -60 ]; then up=$((up + 1)); else up=0; fi
      if [ "$up" -ge 2 ]; then echo "$1: OK"; return; fi
    done
    echo "  $(protection_rcon pal status)"
  fi
  echo "$1: FAILED"
  return 1
}

# protection_sheltered: the bot sits in a closed shelter outside the area
protection_sheltered() {
  local status x y z walls="" side
  status=$(protection_rcon pal status) || return 1
  [[ "$status" == *": sheltering"* && "$status" =~ \ at\ (-?[0-9]+)\ (-?[0-9]+)\ (-?[0-9]+) ]] || return 1
  x=${BASH_REMATCH[1]} y=${BASH_REMATCH[2]} z=${BASH_REMATCH[3]}
  [ "${x#-}" -gt 16 ] || [ "${z#-}" -gt 16 ] || return 1
  [ "$y" = -63 ] || return 1
  for side in "$((x + 1)) $y $z" "$((x - 1)) $y $z" "$x $y $((z + 1))" "$x $y $((z - 1))"; do
    walls+=" if block $side dirt"
  done
  for side in "$((x + 1)) $((y + 1)) $z" "$((x - 1)) $((y + 1)) $z" "$x $((y + 1)) $((z + 1))" "$x $((y + 1)) $((z - 1))"; do
    walls+=" if block $side dirt"
  done
  # the roof is the block it has placed itself
  protection_block "$x" "$((y + 2))" "$z" "dirt$walls"
}

# protection_area <name> <day|night> <idle on|off>: from the world spawn the bot has to get into a closed shelter
# outside the area within a minute, without a hole in the ground inside it
protection_area() {
  local missing
  protection_bot 0 0 30
  protection_rcon time set "$2" >/dev/null
  protection_rcon pal idle "$3" >/dev/null
  protection_rcon pal auto >/dev/null
  for _ in $(seq 1 60); do
    sleep 1
    protection_sheltered || continue
    # fills only what is missing, so the answer tells whether anything was
    missing=$(protection_rcon "fill -16 -61 -16 16 -61 16 grass_block replace air") || true
    if [[ "$missing" == *"No blocks were filled"* ]]; then echo "$1: OK"; return; fi
    echo "  blocks missing inside the area: $missing"
    echo "$1: FAILED"
    return 1
  done
  echo "  $(protection_rcon pal status)"
  echo "$1: FAILED"
  return 1
}

# protection_run <1|2> <directory> <jar>: runs one half of the scenarios on its own server
protection_run() {
  trap 'exit 1' TERM # after the running docker command, so that the clean-up finds its container
  local code=0
  PROTECTION="${2##*/}-$1" # container; the random name of the directory lets several checks run at once
  protection_start "$2/$1" "$3" || return 1
  protection_active || { echo "spawn protection not confirmed, the check proves nothing"; return 1; }
  echo "spawn protection is active"
  if [ "$1" = 1 ]; then
    protection_scenario "by day, AUTO" day off auto || code=1
    protection_scenario "at night, AUTO" night off auto || code=1
    protection_scenario "FOLLOW" day off follow || code=1
    protection_scenario "wide hole at night, AUTO" night off auto 2 || code=1
  else
    protection_scenario "idle, nobody online" day on auto || code=1
    protection_scenario "wide hole, idle, nobody online" day on auto 2 || code=1
    protection_area "from the spawn at night, AUTO" night off || code=1
    protection_area "from the spawn, idle, nobody online" day on || code=1
  fi
  docker logs "$PROTECTION" >"$2/$1/server.log" 2>&1
  if grep -m 5 -E 'io\.github\.brucespruce|while enabling Pal|\[Pal\] Could not' "$2/$1/server.log"; then code=1; fi
  return "$code"
}

protection_cleanup() {
  trap '' INT TERM
  local jobs i
  jobs=$(jobs -p)
  [ -z "$jobs" ] || kill $jobs 2>/dev/null || true
  wait || true
  for i in 1 2; do
    docker logs "${data##*/}-$i" >"$data/$i/server.log" 2>&1 || true
    docker rm -f "${data##*/}-$i" >/dev/null 2>&1 || true
  done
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
  protection)
    : "${EULA:?set EULA=TRUE to accept the Minecraft EULA}"
    jar=${2:-}
    if [ -z "$jar" ]; then
      ./gradle.sh -q build
      jar="build/libs/pal-$(sed -n 's/^version = "\(.*\)"$/\1/p' build.gradle.kts).jar"
    fi
    [ -f "$jar" ] || { echo "no such file: $jar" >&2; exit 1; }
    data=$(mktemp -d "${TMPDIR:-/tmp}/pal-protection-XXXXXX")
    trap protection_cleanup EXIT
    trap 'exit 130' INT TERM
    echo "${jar##*/}, data and logs in $data"
    pids=()
    for i in 1 2; do
      mkdir "$data/$i"
      protection_run "$i" "$data" "$jar" >"$data/$i.txt" 2>&1 &
      pids+=($!)
    done
    code=0
    for i in 1 2; do
      wait "${pids[$((i - 1))]}" || code=1
      cat "$data/$i.txt"
    done
    exit "$code" ;;
  *) grep '^#  ' "$0"; exit 1 ;;
esac
