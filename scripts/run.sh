#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"

"$ROOT_DIR/scripts/compile.sh"

java -cp "$ROOT_DIR/build/classes" com.qinwei.devicemanager.Main
