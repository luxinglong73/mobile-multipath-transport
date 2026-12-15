#!/usr/bin/env bash
# Build as the caller. Only dependency installation and runtime need privilege.
set -euo pipefail
cd -- "$(dirname -- "$0")/.."
die() { echo "Error: $*" >&2; exit 1; }
usage() {
    echo "Usage: bash scripts/install.sh {redundancy|aggregation|mesh} [--deps] [--check|--run|--start] [--mirror]"
    echo "Default: build and test. --deps: install Debian/Ubuntu packages."
    echo "--check: read-only deployment checks. --run: build then start. --start: start existing build."
    echo "--mirror: use the CI Maven Central mirror. Ctrl+C stops the proxy and rolls back networking."
}
case "${1:-}" in
    -h|--help) usage; exit 0 ;;
    redundancy) dir=01-single-redundancy/ProxyServer; launcher=start-redundant.sh ;;
    aggregation) dir=02-single-aggregation/ProxyServer; launcher=start-aggregate.sh ;;
    mesh) dir=03-d2d-mesh/Mesh/ProxyServer; launcher=start-d2d-proxy.sh ;;
    *) usage >&2; exit 2 ;;
esac
mode=$1
shift
action=build
deps=false
maven=()
for arg in "$@"; do
    case "$arg" in
        --deps) deps=true ;;
        --mirror) maven=(-s .github/maven-settings.xml) ;;
        --check|--run|--start)
            [[ $action == build ]] || die "Choose one action"
            action=$arg ;;
        *) die "Unknown option: $arg" ;;
    esac
done
[[ $(uname -s) == Linux ]] || die "Run this script on the Linux proxy host"
admin=()
if (( EUID != 0 )); then admin=(sudo); fi
if $deps; then
    [[ $action != --check ]] || die "--check cannot install packages"
    command -v apt-get >/dev/null || die "Install dependencies manually (see AI_INSTALL.md)"
    "${admin[@]}" apt-get update
    "${admin[@]}" apt-get install -y --no-remove openjdk-17-jdk-headless maven g++ iproute2 iptables procps
fi

require() {
    local tool
    for tool in "$@"; do
        command -v "$tool" >/dev/null || die "Missing $tool (see --deps)"
    done
}
preflight() {
    require ip ss sysctl iptables java grep
    [[ -c /dev/net/tun ]] || die "Missing /dev/net/tun"
    [[ ! -e /run/multipath-install ]] || die "Active deployment or pending rollback (see AI_INSTALL.md)"
    if ip link show dev tun0 &>/dev/null; then die "tun0 already exists"; fi
    local routes sockets
    routes=$(ip -4 route show match 10.0.0.0/24; ip -4 route show root 10.0.0.0/24)
    if grep -qvE '^(default |$)' <<< "$routes"; then die "10.0.0.0/24 overlaps an existing route"; fi
    ip -4 route get 1.1.1.1 >/dev/null || die "No outbound IPv4 route"
    sockets=$(ss -H -uan)
    if grep -Eq ':(18881|18882)([[:space:]]|$)' <<< "$sockets"; then die "UDP 18881/18882 in use"; fi
    echo "Deployment checks passed for $mode. TUN privileges are checked at startup."
}
if [[ $action != --start ]]; then
    require java javac mvn g++
    if [[ $action == --check ]]; then preflight; exit 0; fi
    bash scripts/build-jni.sh "$dir"
    mvn -B "${maven[@]}" -f "$dir/pom.xml" clean package dependency:copy-dependencies -DincludeScope=runtime
    echo "Built $dir"
    if [[ $action == build ]]; then exit 0; fi
fi

if (( EUID != 0 )); then exec sudo bash scripts/install.sh "$mode" --start; fi
[[ -s $dir/src/main/jni/lib/tunDevice.so && -d $dir/target/classes && -d $dir/target/dependency ]] ||
    die "Missing build. Use --run first."
preflight
unset TUN_DEVICE TUN_CIDR TUN_SUBNET TUN_MTU TUN_LIB_PATH EXPECTED_MTU WAN_IF WIFI_PORT LTE_PORT
export STATE_FILE=/run/multipath-install/state
mkdir -m 700 /run/multipath-install
pid=
cleanup() {
    if [[ -n $pid ]]; then
        kill -TERM "$pid" 2>/dev/null || true
        wait "$pid" || true
    fi
    if [[ -f $STATE_FILE ]]; then bash scripts/teardown-tun-nat.sh; fi
    rmdir /run/multipath-install
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM HUP
bash scripts/setup-tun-nat.sh
bash "$dir/$launcher" &
pid=$!
for ((i=0; i<60; i++)); do
    kill -0 "$pid" 2>/dev/null || die "Proxy exited before startup"
    listeners=$(ss -H -lunp)
    if grep -Eq ":18881[[:space:]].*pid=$pid," <<< "$listeners" &&
       grep -Eq ":18882[[:space:]].*pid=$pid," <<< "$listeners"; then
        echo "READY $mode: tun0 + UDP 18881/18882 (local only). Ctrl+C to stop."
        wait "$pid"
        pid=
        exit 0
    fi
    sleep 0.5
done
die "Proxy startup timed out"
