#!/usr/bin/env bash
# Reproducible Linux tc (HTB + netem) downlink bandwidth-ratio and weak-network emulator
# Classifies ProxyServer->Client tunnel packets by UDP source port (18881=Wi-Fi, 18882=Cellular).
#
# Usage:
#   sudo WAN_IF=eth0 WIFI_MBIT=20 LTE_MBIT=20 WIFI_DELAY=80ms WIFI_LOSS=1% bash scripts/tc-netem-emulation.sh apply
#   sudo WAN_IF=eth0 bash scripts/tc-netem-emulation.sh status
#   sudo WAN_IF=eth0 bash scripts/tc-netem-emulation.sh clear
set -euo pipefail

if [[ "$EUID" -ne 0 ]]; then
    echo "Error: Run as root (sudo)." >&2
    exit 1
fi

ACTION="${1:-status}"
WAN_IF="${WAN_IF:-$(ip route get 1.1.1.1 2>/dev/null | awk '{for(i=1;i<=NF;i++) if($i=="dev") {print $(i+1); exit}}')}"
WIFI_PORT="${WIFI_PORT:-18881}"
LTE_PORT="${LTE_PORT:-18882}"
WIFI_MBIT="${WIFI_MBIT:-20}"
LTE_MBIT="${LTE_MBIT:-20}"
WIFI_DELAY="${WIFI_DELAY:-0ms}"
WIFI_LOSS="${WIFI_LOSS:-0%}"
LTE_DELAY="${LTE_DELAY:-0ms}"
LTE_LOSS="${LTE_LOSS:-0%}"

if [[ -z "$WAN_IF" ]]; then
    echo "Error: Set WAN_IF=<iface> explicitly." >&2
    exit 1
fi

case "$ACTION" in
    apply)
        if tc qdisc show dev "$WAN_IF" | grep -qE 'qdisc htb 1: root'; then
            echo "Error: Root HTB handle 1: already exists on $WAN_IF. Run '$0 clear' first if created by this script." >&2
            exit 1
        fi
        tc qdisc add dev "$WAN_IF" root handle 1: htb default 30
        tc class add dev "$WAN_IF" parent 1: classid 1:1 htb rate 1000mbit ceil 1000mbit
        tc class add dev "$WAN_IF" parent 1:1 classid 1:10 htb rate "${WIFI_MBIT}mbit" ceil "${WIFI_MBIT}mbit"
        tc class add dev "$WAN_IF" parent 1:1 classid 1:20 htb rate "${LTE_MBIT}mbit" ceil "${LTE_MBIT}mbit"
        tc class add dev "$WAN_IF" parent 1:1 classid 1:30 htb rate 900mbit ceil 1000mbit

        if [[ "$WIFI_DELAY" != "0ms" || "$WIFI_LOSS" != "0%" ]]; then
            tc qdisc add dev "$WAN_IF" parent 1:10 handle 10: netem delay "$WIFI_DELAY" loss "$WIFI_LOSS"
        fi
        if [[ "$LTE_DELAY" != "0ms" || "$LTE_LOSS" != "0%" ]]; then
            tc qdisc add dev "$WAN_IF" parent 1:20 handle 20: netem delay "$LTE_DELAY" loss "$LTE_LOSS"
        fi

        tc filter add dev "$WAN_IF" protocol ip parent 1: prio 10 u32 \
            match ip protocol 17 0xff match ip sport "$WIFI_PORT" 0xffff flowid 1:10
        tc filter add dev "$WAN_IF" protocol ip parent 1: prio 20 u32 \
            match ip protocol 17 0xff match ip sport "$LTE_PORT" 0xffff flowid 1:20

        echo "[OK] Applied tc shaping on $WAN_IF: Wi-Fi(UDP $WIFI_PORT)=${WIFI_MBIT}Mbit (${WIFI_DELAY}, loss ${WIFI_LOSS}), LTE(UDP $LTE_PORT)=${LTE_MBIT}Mbit (${LTE_DELAY}, loss ${LTE_LOSS})."
        ;;
    status)
        tc -s qdisc show dev "$WAN_IF"
        tc -s class show dev "$WAN_IF"
        tc -s filter show dev "$WAN_IF"
        ;;
    clear)
        tc qdisc del dev "$WAN_IF" root handle 1:
        echo "[OK] Cleared tc root handle 1: on $WAN_IF."
        ;;
    *)
        echo "Usage: $0 {apply|status|clear}" >&2
        exit 1
        ;;
esac
