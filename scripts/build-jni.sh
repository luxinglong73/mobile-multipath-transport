#!/usr/bin/env bash
# Compile Linux TUN JNI library (tunDevice.so) for one or all ProxyServer modules.
# Usage:
#   bash scripts/build-jni.sh                        # builds all 3 ProxyServer modules
#   bash scripts/build-jni.sh 01-single-redundancy/ProxyServer
set -euo pipefail

REPO_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)"

resolve_java_home() {
    if [[ -n "${JAVA_HOME:-}" && -f "${JAVA_HOME}/include/jni.h" ]]; then
        echo "$JAVA_HOME"
        return
    fi
    local javac_bin
    javac_bin="$(command -v javac || true)"
    if [[ -n "$javac_bin" ]]; then
        local resolved
        resolved="$(readlink -f "$javac_bin")"
        local candidate
        candidate="$(cd -- "$(dirname -- "$resolved")/.." && pwd -P)"
        if [[ -f "${candidate}/include/jni.h" ]]; then
            echo "$candidate"
            return
        fi
    fi
    echo "Error: Could not locate JAVA_HOME with include/jni.h. Export JAVA_HOME pointing to a Linux JDK." >&2
    exit 1
}

JDK_HOME="$(resolve_java_home)"
echo "[JNI] Using JDK headers from: $JDK_HOME"

build_one() {
    local proxy_dir="$1"
    local src_cpp="${proxy_dir}/src/main/jni/c/tunDevice.cpp"
    local inc_dir="${proxy_dir}/src/main/jni/c"
    local out_dir="${proxy_dir}/src/main/jni/lib"
    local out_so="${out_dir}/tunDevice.so"

    if [[ ! -f "$src_cpp" ]]; then
        echo "Error: Missing JNI source $src_cpp" >&2
        exit 1
    fi
    mkdir -p "$out_dir"
    g++ -shared -fPIC -O2 \
        -I "${JDK_HOME}/include" \
        -I "${JDK_HOME}/include/linux" \
        -I "${inc_dir}" \
        "$src_cpp" \
        -o "$out_so"
    echo "[JNI] Built: $out_so"
}

if [[ $# -ge 1 ]]; then
    for target in "$@"; do
        if [[ "$target" = /* ]]; then
            build_one "$target"
        else
            build_one "${REPO_ROOT}/${target}"
        fi
    done
else
    build_one "${REPO_ROOT}/01-single-redundancy/ProxyServer"
    build_one "${REPO_ROOT}/02-single-aggregation/ProxyServer"
    build_one "${REPO_ROOT}/03-d2d-mesh/Mesh/ProxyServer"
fi
