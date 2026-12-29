#!/usr/bin/env bash
# Puts the plugin on the local server in Docker: build, stop, replace the JAR, start, check the log.
#   ./deploy.sh            builds and installs the current code
#   ./deploy.sh <pal.jar>  installs this JAR instead, e.g. a release to go back to
# Refuses to stop the server while anybody but the bot is online; FORCE=1 skips that check.
# MC_DATA and MC_CONTAINER come from .env, see .env.example.
set -euo pipefail
cd "$(dirname "$0")"
. ./.env
: "${MC_DATA:?set MC_DATA in .env}" "${MC_CONTAINER:?set MC_CONTAINER in .env}"
[ -d "$MC_DATA/plugins" ] || { echo "no plugins directory in $MC_DATA" >&2; exit 1; }

# everything that can fail without the server goes first, so that it is down only briefly
jar=${1:-}
if [ -z "$jar" ]; then
  ./gradle.sh -q build
  jar="build/libs/pal-$(sed -n 's/^version = "\(.*\)"$/\1/p' build.gradle.kts).jar"
fi
[ -f "$jar" ] || { echo "no such file: $jar" >&2; exit 1; }
new=$(mktemp "$MC_DATA/plugins/.pal-XXXXXX")
trap 'rm -f "$new"' EXIT
cp "$jar" "$new"
chmod 644 "$new"

if [ "$(docker container inspect -f '{{.State.Running}}' "$MC_CONTAINER")" = true ]; then
  if [ "${FORCE:-}" != 1 ]; then
    list=$(docker exec "$MC_CONTAINER" rcon-cli list | sed 's/\x1b\[[0-9;]*m//g')
    [[ "$list" == *"players online:"* ]] || { echo "cannot tell who is online: $list" >&2; exit 1; }
    bot=$(sed -n 's/^name: *//p' "$MC_DATA/plugins/Pal/pal.yml" 2>/dev/null || true)
    others=$(tr ',' '\n' <<<"${list##*players online:}" | tr -d ' \r' | grep -v '^$' | grep -vxF -- "${bot:-Jeff}" || true)
    [ -z "$others" ] || { echo "not stopping the server, online:" $others >&2; exit 1; }
  fi
  echo "stopping $MC_CONTAINER"
  docker stop "$MC_CONTAINER" >/dev/null
fi

rm -f "$MC_DATA"/plugins/pal-*.jar
mv "$new" "$MC_DATA/plugins/${jar##*/}"
since=$(date -u +%Y-%m-%dT%H:%M:%SZ)
echo "starting $MC_CONTAINER with ${jar##*/}"
docker start "$MC_CONTAINER" >/dev/null

for _ in $(seq 1 180); do
  log=$(docker logs --since "$since" "$MC_CONTAINER" 2>&1)
  if grep -q 'Done (' <<<"$log"; then
    sleep 2 # the bot comes back in the first tick
    log=$(docker logs --since "$since" "$MC_CONTAINER" 2>&1)
    if grep -m 5 -E 'io\.github\.brucespruce|while enabling Pal|\[Pal\] Could not' <<<"$log"; then
      echo "Pal reported errors, see: docker logs $MC_CONTAINER" >&2
      exit 1
    fi
    docker exec "$MC_CONTAINER" rcon-cli pal status
    exit
  fi
  [ "$(docker container inspect -f '{{.State.Running}}' "$MC_CONTAINER")" = true ] || break
  sleep 1
done
echo "the server did not start, see: docker logs $MC_CONTAINER" >&2
exit 1
