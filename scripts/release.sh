#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
BUILD_DIR="$ROOT_DIR/build/classes"
RELEASE_DIR="$ROOT_DIR/release"
VERSION="V0.5.0"
JAR_FILE="$RELEASE_DIR/$VERSION.jar"
ICON_FILE="$ROOT_DIR/src/main/resources/icons/app-icon.png"
GENERATOR_SRC="$ROOT_DIR/scripts/IconGenerator.java"
GENERATOR_OUT="$ROOT_DIR/build/icon-generator"

mkdir -p "$GENERATOR_OUT"
javac -encoding UTF-8 -d "$GENERATOR_OUT" "$GENERATOR_SRC"
java -Djava.awt.headless=true -cp "$GENERATOR_OUT" IconGenerator "$ICON_FILE"

"$ROOT_DIR/scripts/compile.sh"

mkdir -p "$RELEASE_DIR"
rm -f "$JAR_FILE"

jar --create \
  --file "$JAR_FILE" \
  --main-class com.qinwei.devicemanager.Main \
  -C "$BUILD_DIR" .

cp "$ICON_FILE" "$RELEASE_DIR/android-device-manager-icon.png"

echo "Released:"
echo "  $JAR_FILE"
echo "  $RELEASE_DIR/android-device-manager-icon.png"
