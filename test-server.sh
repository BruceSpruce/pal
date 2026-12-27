#!/usr/bin/env bash
# Throwaway Paper server for trying the plugin out: no open ports, data in .test-server/.
#   EULA=TRUE ./test-server.sh start    builds the plugin and (re)starts the server
#   ./test-server.sh cmd "pal spawn"    runs a console command
#   ./test-server.sh stop
# EULA=TRUE means that you accept https://aka.ms/MinecraftEULA
set -euo pipefail
cd "$(dirname "$0")"
NAME=pal-test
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
  *) grep '^#  ' "$0"; exit 1 ;;
esac
