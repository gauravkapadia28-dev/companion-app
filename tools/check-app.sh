#!/usr/bin/env bash
# Compiles core and type-checks app/ without an Android SDK. See tools/app-typecheck/README.md.
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew :core:compileKotlin --console=plain -q
./gradlew -p tools/app-typecheck compileKotlin --console=plain -q
echo "The app sources compile."
