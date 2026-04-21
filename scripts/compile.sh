#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
BUILD_DIR="$ROOT_DIR/build/classes"
RESOURCE_DIR="$ROOT_DIR/src/main/resources"

rm -rf "$BUILD_DIR"
mkdir -p "$BUILD_DIR"

javac \
  -encoding UTF-8 \
  -d "$BUILD_DIR" \
  $(find "$ROOT_DIR/src/main/java" -name "*.java")

if [ -d "$RESOURCE_DIR" ]; then
  cp -R "$RESOURCE_DIR"/. "$BUILD_DIR"/
fi

echo "Compiled to $BUILD_DIR"
