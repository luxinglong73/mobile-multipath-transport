#!/usr/bin/env bash
# Roll back only the TUN and iptables rules recorded by scripts/setup-tun-nat.sh.
# Usage:
#   sudo bash scripts/teardown-tun-nat.sh
set -euo pipefail

if [[ "$EUID" -ne 0 ]]; then
    echo "Error: Run as root (sudo)." >&2
    exit 1
fi

STATE_FILE="${STATE_FILE:-/var/run/multipath-tun-nat.state}"
if [[ ! -f "$STATE_FILE" ]]; then
    echo "Error: State file $STATE_FILE not found. Refusing blind teardown to protect pre-existing host rules." >&2
    exit 1
fi

# shellcheck disable=SC1090
ADDED_IN=0 ADDED_OUT=0 ADDED_NAT=0 CREATED_TUN=0
source "$STATE_FILE"

if [[ "$ADDED_NAT" == 1 ]]; then
    iptables -t nat -D POSTROUTING -s "$TUN_SUBNET" -o "$WAN_IF" -j MASQUERADE
    echo ADDED_NAT=0 >> "$STATE_FILE"
fi
if [[ "$ADDED_OUT" == 1 ]]; then
    iptables -D FORWARD -i "$TUN_DEV" -o "$WAN_IF" -s "$TUN_SUBNET" -j ACCEPT
    echo ADDED_OUT=0 >> "$STATE_FILE"
fi
if [[ "$ADDED_IN" == 1 ]]; then
    iptables -D FORWARD -i "$WAN_IF" -o "$TUN_DEV" -d "$TUN_SUBNET" -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT
    echo ADDED_IN=0 >> "$STATE_FILE"
fi

if [[ "${CREATED_TUN:-0}" == "1" ]] && ip link show dev "$TUN_DEV" >/dev/null 2>&1; then
    ip tuntap del dev "$TUN_DEV" mode tun
fi

if [[ -n "${OLD_FORWARD:-}" ]]; then
    sysctl -w "net.ipv4.ip_forward=${OLD_FORWARD}" >/dev/null
fi

rm -f "$STATE_FILE"
echo "[OK] Rolled back multipath TUN/NAT setup (${TUN_DEV} / ${WAN_IF})."
