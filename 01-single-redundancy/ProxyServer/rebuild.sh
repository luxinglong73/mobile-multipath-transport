#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)"
cd -- "$ROOT"
mvn -B package dependency:copy-dependencies -DincludeScope=runtime -DskipTests
echo "Build complete. Compile JNI if needed via ../../scripts/build-jni.sh \"$ROOT\"."
