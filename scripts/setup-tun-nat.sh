#!/usr/bin/env bash
# Configure Linux persistent TUN device (tun0), IP forwarding, and iptables NAT for Multipath ProxyServer.
# Run ONLY on a dedicated Linux proxy server as root:
#   sudo WAN_IF=eth0 TUN_MTU=1320 bash scripts/setup-tun-nat.sh
set -euo pipefail

if [[ "$EUID" -ne 0 ]]; then
    echo "Error: Run as root (sudo)." >&2
    exit 1
fi

TUN_DEV="${TUN_DEVICE:-tun0}"
TUN_CIDR="${TUN_CIDR:-10.0.0.1/24}"
TUN_SUBNET="${TUN_SUBNET:-10.0.0.0/24}"
TUN_MTU="${TUN_MTU:-1320}"
STATE_FILE="${STATE_FILE:-/var/run/multipath-tun-nat.state}"

detect_wan_if() {
    ip route get 1.1.1.1 2>/dev/null | awk '{for(i=1;i<=NF;i++) if($i=="dev") {print $(i+1); exit}}'
}

WAN_IF="${WAN_IF:-$(detect_wan_if)}"
if [[ -z "$WAN_IF" ]]; then
    echo "Error: Could not auto-detect outbound WAN interface. Set WAN_IF=<iface> explicitly." >&2
    exit 1
fi

if [[ ! -c /dev/net/tun ]]; then
    echo "Error: /dev/net/tun character device is unavailable on this host." >&2
    exit 1
fi

OLD_FORWARD="$(sysctl -n net.ipv4.ip_forward)"
if ip link show dev "$TUN_DEV" >/dev/null 2>&1; then
    echo "Refusing to modify an existing interface: $TUN_DEV" >&2
    exit 1
fi

umask 077
set -C
printf 'TUN_DEV=%q\nTUN_SUBNET=%q\nWAN_IF=%q\nOLD_FORWARD=%q\n' \
    "$TUN_DEV" "$TUN_SUBNET" "$WAN_IF" "$OLD_FORWARD" > "$STATE_FILE"
set +C
trap 'echo "Setup incomplete. Use teardown-tun-nat.sh with the same state file." >&2' ERR
ip tuntap add dev "$TUN_DEV" mode tun
echo CREATED_TUN=1 >> "$STATE_FILE"
ip addr add "$TUN_CIDR" dev "$TUN_DEV"
ip link set dev "$TUN_DEV" mtu "$TUN_MTU" up
sysctl -w net.ipv4.ip_forward=1 >/dev/null

if ! iptables -C FORWARD -i "$TUN_DEV" -o "$WAN_IF" -s "$TUN_SUBNET" -j ACCEPT 2>/dev/null; then
    iptables -I FORWARD 1 -i "$TUN_DEV" -o "$WAN_IF" -s "$TUN_SUBNET" -j ACCEPT
    echo ADDED_OUT=1 >> "$STATE_FILE"
fi
if ! iptables -C FORWARD -i "$WAN_IF" -o "$TUN_DEV" -d "$TUN_SUBNET" -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT 2>/dev/null; then
    iptables -I FORWARD 1 -i "$WAN_IF" -o "$TUN_DEV" -d "$TUN_SUBNET" -m conntrack --ctstate ESTABLISHED,RELATED -j ACCEPT
    echo ADDED_IN=1 >> "$STATE_FILE"
fi
if ! iptables -t nat -C POSTROUTING -s "$TUN_SUBNET" -o "$WAN_IF" -j MASQUERADE 2>/dev/null; then
    iptables -t nat -A POSTROUTING -s "$TUN_SUBNET" -o "$WAN_IF" -j MASQUERADE
    echo ADDED_NAT=1 >> "$STATE_FILE"
fi

echo "[OK] Configured ${TUN_DEV} (${TUN_CIDR}, MTU=${TUN_MTU}) -> WAN ${WAN_IF} with MASQUERADE NAT."
echo "     Saved rollback state to ${STATE_FILE}. Remember to open UDP 18881/18882 in cloud firewall/security group."
