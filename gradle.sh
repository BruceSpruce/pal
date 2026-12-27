#!/usr/bin/env bash
# Gradle on Java 25 in a container, e.g. ./gradle.sh build
set -euo pipefail
cd "$(dirname "$0")"
CACHE="${GRADLE_CACHE:-$HOME/.cache/pal-gradle}"
mkdir -p "$CACHE"
exec docker run --rm --user "$(id -u):$(id -g)" -e GRADLE_USER_HOME=/cache -e HOME=/cache \
  -v "$CACHE:/cache" -v "$PWD:/work" -w /work gradle:9.9.4-jdk25-noble gradle --no-daemon "$@"
