#!/usr/bin/env bash
# Builds the plugin and copies the JAR to the server; active after the next server restart.
set -euo pipefail
cd "$(dirname "$0")"
. ./.env
./gradle.sh -q build
rm -f "$MC_DATA"/plugins/pal-*.jar
# build/libs also keeps older versions
cp "$(ls -t build/libs/pal-*.jar | head -1)" "$MC_DATA/plugins/"
ls -l "$MC_DATA"/plugins/pal-*.jar
