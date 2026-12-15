#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)"
TUN_DEV="${TUN_DEVICE:-tun0}"
EXPECTED_MTU="${EXPECTED_MTU:-1320}"
WIFI_PORT="${WIFI_PORT:-18881}"
LTE_PORT="${LTE_PORT:-18882}"
TUN_SO="${TUN_LIB_PATH:-$ROOT/src/main/jni/lib/tunDevice.so}"

if [[ "$EUID" -ne 0 ]]; then
    echo "Error: Run as root (sudo) to open $TUN_DEV and inspect active sockets." >&2
    exit 1
fi
for command_name in java ip ss grep; do
    command -v "$command_name" >/dev/null
done

listeners="$(ss -H -lun)"
if grep -Eq ":($WIFI_PORT|$LTE_PORT)([[:space:]]|\$)" <<< "$listeners"; then
    echo "Error: UDP port $WIFI_PORT or $LTE_PORT is already occupied. Stop existing proxy first." >&2
    exit 1
fi
for info in /proc/[0-9]*/fdinfo/*; do
    if grep -sqE "^iff:[[:space:]]*${TUN_DEV}[[:space:]]*\$" "$info"; then
        echo "Error: $TUN_DEV is still owned ($info). Do not start a second proxy instance." >&2
        exit 1
    fi
done

ip link show dev "$TUN_DEV" >/dev/null
if [[ "$(cat "/sys/class/net/${TUN_DEV}/mtu")" != "$EXPECTED_MTU" ]]; then
    echo "Error: $TUN_DEV MTU must be $EXPECTED_MTU (override with EXPECTED_MTU=...). Run ../../scripts/setup-tun-nat.sh first." >&2
    exit 1
fi
if ! ip -o -4 addr show dev "$TUN_DEV" | grep -qE 'inet 10\.0\.0\.1/24([[:space:]]|$)'; then
    echo "Error: $TUN_DEV must be configured with 10.0.0.1/24." >&2
    exit 1
fi
if [[ "$(cat /proc/sys/net/ipv4/ip_forward)" != 1 ]]; then
    echo "Error: net.ipv4.ip_forward is disabled." >&2
    exit 1
fi
if [[ ! -f "$TUN_SO" ]]; then
    echo "Error: JNI library not found at $TUN_SO. Build it first: bash ../../scripts/build-jni.sh \"$ROOT\"" >&2
    exit 1
fi

if [[ -d "$ROOT/target/classes" ]]; then
    CP="$ROOT/target/classes:$ROOT/target/dependency/*"
elif [[ -d "$ROOT/classes" ]]; then
    CP="$ROOT/classes:$ROOT/lib/*"
else
    echo "Error: Compiled classes not found. Run: mvn package dependency:copy-dependencies -DincludeScope=runtime" >&2
    exit 1
fi

echo "Starting Stage-2 Uplink-Aggregation ProxyServer: UDP ${WIFI_PORT}/${LTE_PORT}, ${TUN_DEV} (MTU ${EXPECTED_MTU}), 26-byte HonHdr."
cd -- "$ROOT"
exec java \
    -Dtun.lib.path="$TUN_SO" \
    -Dtun.device="$TUN_DEV" \
    -Dproxy.wifi.port="$WIFI_PORT" \
    -Dproxy.lte.port="$LTE_PORT" \
    -cp "$CP" \
    com.neu.acceleration.RunWithOutput
