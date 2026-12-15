# Mobile Multipath Transport & D2D Cooperative Mesh

**User-Space Mobile-Cloud Multipath Tunneling and Wi-Fi Direct D2D Cooperative Mesh for Android & Linux**

[简体中文文档](README.md) · [Architecture & Protocol](docs/architecture-and-protocol.md) · [D2D Mesh Networking](docs/d2d-mesh-networking.md) · [Scheduling Algorithms](docs/scheduling-algorithms.md) · [Reproduction & Evaluation](docs/reproduction-and-evaluation.md)

[![License: LGPL v3](https://img.shields.io/badge/License-LGPL_v3-blue.svg)](LICENSE)
[![Platform: Android & Linux](https://img.shields.io/badge/Platform-Android_7.0%2B_%7C_Linux_TUN-success.svg)](#quick-start)
[![CI](https://github.com/luxinglong73/mobile-multipath-transport/actions/workflows/ci.yml/badge.svg)](.github/workflows/ci.yml)

## Install with a coding assistant

Copy this prompt into an assistant with terminal access. See the [installation guide in Chinese](AI_INSTALL.md) and [agent instructions](AGENTS.md).

```text
Install https://github.com/luxinglong73/mobile-multipath-transport using AGENTS.md, AI_INSTALL.md and SECURITY.md. Confirm the mode, dedicated Linux host, reachable proxy IPv4 and ADB device. Check dependencies and use the repository installers. Explain privileged changes and get permission before changing networking or replacing an app. Build only when no targets are available. Report server readiness, APK installation, real traffic verification and rollback separately.
```

---

## 1. Overview

Mobile wireless links (Wi-Fi and cellular) suffer from sudden latency spikes, wall attenuation, base-station handovers, and contention. While kernel-level multipath protocols such as MPTCP require dual-ended OS kernel support and server-side adoption, off-the-shelf Android smartphones and commercial mobile applications cannot easily leverage heterogeneous links without root privileges.

This repository provides an **unrooted, application-transparent, user-space mobile-cloud multipath transport framework** spanning three progressive engineering stages:

1. **Stage 1 — Single-Device Full Redundancy (`01-single-redundancy`)**: Captures target Android app IPv4 packets via `VpnService`, encapsulates them with a 26-byte `HonHdr` tunnel header, duplicates each packet across Wi-Fi and cellular UDP sockets simultaneously, and performs first-arrival delivery via a 65,536-packet sliding deduplication window at the Linux `ProxyServer` (`tun0` + NAT) to cut tail latency and video stalls.
2. **Stage 2 — Single-Device Uplink Aggregation (`02-single-aggregation`)**: Evolves from packet duplication to bandwidth aggregation by dispatching uplink packets across Wi-Fi and cellular according to per-path unacknowledged in-flight packet counts (`sent - acked`), paired with a monotonic-clock **20 ms / 256-packet bounded reorder buffer** on the proxy server.
3. **Stage 3 — Multi-Device Wi-Fi Direct D2D Mesh (`03-d2d-mesh`)**: Breaks the single-phone cellular uplink bottleneck by forming a 3-phone star topology over Wi-Fi Direct (`lib-mesh`) with an extended 30-byte `HonHdr` (`groupId` + relay lane metadata). A unified role-decoupled engine supports both **1-Helper-to-2-Beneficiaries (shared cellular gateway with per-client isolation)** and **2-Helpers-to-1-Beneficiary (borrow-only or 3-uplink cooperative aggregation)**, featuring five pluggable schedulers: **Legacy Weighted Batch, Adaptive EDPF, ETA V1 (8-packet rolling virtual backlog), Grouped Round-Robin, and Grouped mRTT with active `PROBEPKG` probing**.

---

## 2. Three-Stage Comparison Matrix

| Dimension | `01-single-redundancy`<br/>Full Redundancy | `02-single-aggregation`<br/>Uplink Aggregation | `03-d2d-mesh`<br/>D2D Cooperative Mesh |
| --- | --- | --- | --- |
| **Target Goal** | Tail-latency & stall reduction under weak wireless links | Single-phone multi-NIC uplink throughput aggregation | Multi-phone cooperative cellular relaying & aggregation |
| **Topology** | 1 dual-NIC Android phone + 1 Linux Proxy | 1 dual-NIC Android phone + 1 Linux Proxy | 2–3 Android phones (1-to-2 / 2-to-1) + 1 Linux Proxy |
| **Wire Header (`HonHdr`)** | **26 bytes** (`connSeq` session ID + 32-bit `dataSeq`) | **26 bytes** (per-packet ACK with path & timestamp echo) | **30 bytes** (+4-byte `groupId`, `PEERHELLO`, `PATHCTRL`, `PROBEPKG`) |
| **Uplink Strategy** | Dual-path packet duplication (Wi-Fi + Cellular) | In-flight packet count (`sent - acked`) path selection | **Legacy / Adaptive EDPF / ETA V1 / Grouped RR / Grouped mRTT** |
| **Downlink Strategy** | Dual-path duplication + first-arrival delivery | Cellular-only low-reordering return path | Multi-client session routing across direct & D2D relay lanes |
| **Dedup & Reordering** | 65,536-packet sliding window dedup (zero reorder delay) | 65,536-packet window + **20 ms / 256-pkt** bounded reorder | Session isolation + **120 ms / 512-pkt** sequence reorder |
| **Recommended MTU** | `1320` (outer IPv4 ≤ 1374 B, avoids fragmentation) | `1320` (outer IPv4 ≤ 1374 B, avoids fragmentation) | Standard tunnel framing (configurable per PMTU) |
| **Toolchain** | Client: JDK 11 + Gradle 7.0.2<br/>Proxy: JDK 8/11+ + Maven | Client: JDK 11 + Gradle 7.0.2<br/>Proxy: JDK 8/11+ + Maven | Client: JDK 17 + Gradle 7.5 (`lib-mesh`)<br/>Proxy: JDK 8/11/17 + Maven |

> [!IMPORTANT]
> Always pair the `Client` and `ProxyServer` from the **same stage directory**. Mixing a 26-byte client with a 30-byte D2D proxy (or mixing redundancy ACKs with aggregation ACKs) is unsupported by design.

---

## 3. Real-World Evaluation Highlight (Stage 1 Full Redundancy)

In controlled weak-network tests streaming uncached mobile video on the same smartphone (comparing **Cellular-Only via Proxy** against **Cellular + Wi-Fi Full Redundancy via Proxy**), frame-accurate Presentation Timestamp (PTS) stall measurements across three test groups demonstrated:

| Group | Single-Path Stall Frames | Single-Path Stall Time (s) | Dual-Path Stall Frames | Dual-Path Stall Time (s) | Stall Reduction (s) | Reduction Ratio |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Group 1 | 483 | 16.121 | 331 | 11.056 | 5.065 | **31.42%** |
| Group 2 | 1239 | 41.382 | 699 | 23.344 | 18.037 | **43.59%** |
| Group 3 | 770 | 27.146 | 339 | 11.323 | 15.823 | **58.29%** |
| **Total** | **2492** | **84.648** | **1369** | **45.723** | **38.925** | **45.98%** |

*Scope & Boundary Note*: Reduction ratio is computed over cumulative stall duration across the three runs. Because full redundancy transmits duplicate packets on both paths, the cloud proxy requires ~2x outbound bandwidth headroom; if the cloud server's own egress link is saturated, redundancy cannot mask server-side congestion.

---

## 4. Repository Layout

- `01-single-redundancy/`: Stage-1 Android `Client` and Linux `ProxyServer` for Wi-Fi + Cellular full redundancy.
- `02-single-aggregation/`: Stage-2 Android `Client` and Linux `ProxyServer` for in-flight uplink aggregation and bounded reordering.
- `03-d2d-mesh/`: Stage-3 Wi-Fi Direct `lib-mesh` library, 3-phone cooperative `Mesh/Client`, and multi-session `Mesh/ProxyServer`.
- `tools/speedtest-app/`: Companion SPT2 Android TCP/UDP throughput benchmark app and headless Java server (outputs 250 ms interval CSV & PNG plots).
- `tools/echo-testbench/`: End-to-end RTT and kernel/tunnel processing overhead breakdown probe (`TestGame` + `Server`).
- `scripts/`: Portable Linux deployment scripts (`build-jni.sh`, `setup-tun-nat.sh`, `teardown-tun-nat.sh`, `tc-netem-emulation.sh`).
- `docs/`: Comprehensive technical documentation covering wire protocols, D2D 4-layer state machine, scheduler formulas, and reproduction procedures.

---

## 5. Quick Start

### 5.1 Build & Start Linux ProxyServer

On a dedicated Linux x86-64/ARM64 server with `/dev/net/tun`, root access, and `UDP 18881/18882` open:

```bash
# 1. Compile JNI native library (tunDevice.so) from C++ source
bash scripts/build-jni.sh

# 2. Run JUnit regression tests and package runtime dependencies (example: Stage 1)
cd 01-single-redundancy/ProxyServer
mvn -B test package dependency:copy-dependencies -DincludeScope=runtime
cd ../..

# 3. Create persistent tun0 (10.0.0.1/24, MTU 1320), enable ip_forward, and add NAT rules
sudo TUN_MTU=1320 bash scripts/setup-tun-nat.sh

# 4. Launch the proxy server
sudo bash 01-single-redundancy/ProxyServer/start-redundant.sh
```

To cleanly roll back network changes after testing:
```bash
sudo bash scripts/teardown-tun-nat.sh
```

### 5.2 Build Android Client

Inject your proxy server's public IP at build time via `-PproxyHost=...` (or copy `local.properties.example` to `local.properties` and set `sdk.dir` and `proxy.host`) — no Java code edits required:

```bash
# Stage 1 or Stage 2 Client (requires JDK 11 for Gradle 7.0.2 / AGP 7.0.3; quote -P args in Windows PowerShell)
cd 01-single-redundancy/Client
./gradlew :app:testDebugUnitTest :app:assembleDebug "-PproxyHost=YOUR_PROXY_PUBLIC_IP"

# Stage 3 D2D Mesh Client (requires JDK 17 for Gradle 7.5 / AGP 7.4.2 + lib-mesh)
cd ../../03-d2d-mesh/Mesh/Client
./gradlew :app:testDebugUnitTest :app:assembleDebug "-PproxyHost=YOUR_PROXY_PUBLIC_IP"
```

---

## 6. License

Released under the **[GNU Lesser General Public License v3.0 (LGPL-3.0)](LICENSE)**, consistent with the `lib-mesh` Wi-Fi Direct virtual networking module.

[Third-party code and licenses](THIRD_PARTY.md)
