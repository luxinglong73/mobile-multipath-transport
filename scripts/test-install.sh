#!/usr/bin/env bash
# Run from repo root on a disposable Linux CI runner, after all three builds.
set -euo pipefail
if [[ $(readlink /proc/self/ns/net) == "$(readlink /proc/1/ns/net)" ]]; then
    echo "Run inside a separate network namespace: sudo unshare --net bash scripts/test-install.sh" >&2
    exit 1
fi
ip link set lo up
ip link add lab0 type dummy
ip addr add 192.0.2.1/24 dev lab0
ip link set lab0 up
ip route add default dev lab0
sysctl -w net.ipv4.ip_forward=0
iptables -t nat -A POSTROUTING -s 10.0.0.0/24 -o lab0 -j MASQUERADE
ip route add 10.0.0.0/16 dev lab0
if bash scripts/install.sh redundancy --check; then echo "Missed subnet conflict"; exit 1; fi
ip route del 10.0.0.0/16 dev lab0
for mode in redundancy aggregation mesh; do
    bash scripts/install.sh "$mode" --check
    log=$(mktemp)
    bash scripts/install.sh "$mode" --start >"$log" 2>&1 &
    child=$!
    trap 'cat "$log"; kill -TERM "$child" 2>/dev/null || true; wait "$child" || true' EXIT
    for ((i=0; i<45; i++)); do
        if grep -q "^READY $mode:" "$log"; then break; fi
        kill -0 "$child"
        sleep 1
    done
    grep "^READY $mode:" "$log"
    ip -4 addr show tun0 | grep -F '10.0.0.1/24'
    [[ $(sysctl -n net.ipv4.ip_forward) == 1 ]]
    iptables -C FORWARD -i tun0 -o lab0 -s 10.0.0.0/24 -j ACCEPT
    kill -TERM "$child"
    rc=0
    wait "$child" || rc=$?
    trap - EXIT
    [[ $rc == 143 && ! -e /run/multipath-install ]]
    if ip link show tun0 2>/dev/null; then exit 1; fi
    [[ $(sysctl -n net.ipv4.ip_forward) == 0 ]]
    [[ -z $(iptables -S FORWARD | grep 'tun0' || true) ]]
    iptables -t nat -C POSTROUTING -s 10.0.0.0/24 -o lab0 -j MASQUERADE
    echo "$mode: startup and rollback passed"
done
