# Mobile Multipath Transport & D2D Cooperative Mesh

**面向移动异构网络的用户态端云多路径传输与多机 D2D 协同组网工程**

[English Documentation](README_EN.md) · [系统架构与协议规范](docs/architecture-and-protocol.md) · [D2D 三机协同组网](docs/d2d-mesh-networking.md) · [多路径调度算法详解](docs/scheduling-algorithms.md) · [实验复现与评测指南](docs/reproduction-and-evaluation.md)

[![License: LGPL v3](https://img.shields.io/badge/License-LGPL_v3-blue.svg)](LICENSE)
[![Platform: Android & Linux](https://img.shields.io/badge/Platform-Android_7.0%2B_%7C_Linux_TUN-success.svg)](#快速开始)
[![CI](https://github.com/luxinglong73/mobile-multipath-transport/actions/workflows/ci.yml/badge.svg)](.github/workflows/ci.yml)

## AI 一键安装

将下面整段复制给能操作终端的 AI 助手。准备好实验服务器和手机后，它可以按[安装指南](AI_INSTALL.md)完成部署。没有设备也可以只编译和测试。

```text
请安装 https://github.com/luxinglong73/mobile-multipath-transport 。先阅读仓库根目录的 AGENTS.md、AI_INSTALL.md 和 SECURITY.md。请集中确认实验模式、Linux 主机、手机可达的代理 IPv4 和目标 ADB 设备。使用仓库脚本检查依赖、编译测试、部署代理并安装客户端。管理员操作、修改网络或覆盖应用前先说明影响并取得授权。没有设备就只做构建。分别报告代理就绪、APK 安装和真机流量验证结果，并告诉我如何停止和回滚。
```

[Linux 安装脚本](scripts/install.sh) · [Android 安装脚本](scripts/install_android.py) · [环境要求和排错](AI_INSTALL.md)

---

## 1. 项目简介

在移动无线场景下，单一 Wi-Fi 或单一蜂窝链路极易受穿墙衰减、基站切换、共享信道竞争与突发抖动影响；而主流内核态多路径协议（如 MPTCP）依赖终端操作系统内核与业务服务端双边改造，普通移动终端与商业应用难以在不获取 Root 权限的前提下直接部署。

本项目实现了一套**免 Root、应用层透明的用户态端云虚拟网卡多路径传输系统**，并完整呈现了从**单机双路冗余**、**单机双路上行聚合**到**多机 Wi-Fi Direct D2D 协同组网与自适应调度**的三阶段工程演进：

1. **阶段一 · 单机双路全冗余（`01-single-redundancy`）**：基于 Android `VpnService` 拦截目标应用 IPv4 流量，封装 26 字节 `HonHdr` 隧道头，通过 Wi-Fi 与蜂窝双物理网卡同步复制发送，云端 Linux `ProxyServer` 基于 65,536 包滑动窗口先到先交付（First-Arrival Delivery）并注入 `tun0` 转发，显著降低无线弱网下的尾部时延与视频卡顿。
2. **阶段二 · 单机双路上行聚合（`02-single-aggregation`）**：将单机多路径从“同包双发抗抖动”演进为“分包并发提吞吐”，上行基于逐包 ACK 维护在途包数（In-flight Backlog）动态分流至 Wi-Fi 与蜂窝链路，代理端通过 20 ms / 256 包单调时钟有界重排缓冲区（Bounded Reorder Buffer）吸收异构路径时延差。
3. **阶段三 · 多机 D2D 协同组网与调度（`03-d2d-mesh`）**：突破单台手机蜂窝出口瓶颈，基于 Wi-Fi Direct 构建三机星型近场协同网络，扩展 30 字节 `HonHdr`（含 `groupId` 与逻辑中继通道），用同一套角色解耦框架同时支持 **一助二（出口共享与终端隔离）** 与 **二助一（纯借网 / 本机+双助力机多出口聚合）**，并实现了 **Legacy 积压加权、Adaptive EDPF、ETA V1 八包滚动虚拟队列、分组轮询（Grouped RR）与周期探测最小 RTT（Grouped mRTT）** 等多种多路径调度器。

---

## 2. 系统架构与三阶段演进对照

### 2.1 数据平面架构

```mermaid
flowchart LR
    subgraph Mobile["移动终端侧 (Android VpnService / 免 Root)"]
        App["目标业务 App<br/>(TCP / UDP 原生流量)"]
        TUN_C["Android VpnService<br/>虚拟网卡 TUN"]
        Sched["隧道封装与多路径调度器<br/>(冗余 / 在途选路 / EDPF / ETA V1 / mRTT)"]
        WiFi["本机 Wi-Fi Socket"]
        Cell["本机蜂窝 LTE/5G Socket"]
        Helper["邻近助力机 (阶段三 D2D)<br/>Wi-Fi Direct TCP -> 助力机蜂窝 UDP"]
        App <--> TUN_C <--> Sched
        Sched <--> WiFi
        Sched <--> Cell
        Sched <--> Helper
    end

    subgraph Cloud["云端代理侧 (Linux ProxyServer)"]
        UDP_W["UDP 18881 (Wi-Fi 通道)"]
        UDP_L["UDP 18882 (蜂窝/D2D 通道)"]
        Core["会话映射 / 65536包滑动去重<br/>单调时钟有界重排"]
        TUN_S["Linux tun0 (10.0.0.1/24)<br/>+ iptables MASQUERADE NAT"]
        UDP_W <--> Core
        UDP_L <--> Core
        Core <--> TUN_S
    end

    Target["公网业务服务器 / 测速服务端"]

    WiFi <== "外层 UDP 隧道" ==> UDP_W
    Cell <== "外层 UDP 隧道" ==> UDP_L
    Helper <== "外层 UDP 隧道" ==> UDP_L
    TUN_S <== "还原原始 IPv4 报文" ==> Target
```

### 2.2 三阶段模块能力矩阵

| 维度 | `01-single-redundancy`<br/>单机双路全冗余 | `02-single-aggregation`<br/>单机双路上行聚合 | `03-d2d-mesh`<br/>多机 D2D 协同组网与调度 |
| --- | --- | --- | --- |
| **适用场景** | 实时游戏、音视频会议、弱网流媒体抗抖动与抗丢包 | 移动终端大文件/实时流上行带宽汇聚 | 单机无网借网、多手机蜂窝出口协同汇聚 |
| **设备拓扑** | 1 台双网手机 + 1 台 Linux 代理 | 1 台双网手机 + 1 台 Linux 代理 | 2～3 台 Android 手机（一助二 / 二助一）+ 1 台 Linux 代理 |
| **隧道头 `HonHdr`** | **26 字节**（32 位连续 `dataSeq` + `connSeq` 会话隔离） | **26 字节**（逐包路径/时间戳回显 ACK） | **30 字节**（扩展 4 字节 `groupId`，支持 `PEERHELLO` / `PATHCTRL` / `PROBEPKG`） |
| **上行传输策略** | 同序号双路复制并发（Wi-Fi + 蜂窝） | 按路径未确认在途包数（`sent - acked`）动态分包 | 支持 **Legacy 加权 / Adaptive EDPF / ETA V1 / 分组 RR / 分组 mRTT** |
| **下行传输策略** | 代理端同序号双路复制下发 + 终端首包交付 | 蜂窝单路低乱序回传（需 LTE 握手就绪后建链） | 按会话映射与 `PATHCTRL` 支持本机直连及 D2D 中继回传 |
| **去重与重排机制** | 65,536 包滑动位图窗口去重，无重排阻塞 | 65,536 包去重 + **20 ms / 256 包**有界重排器 | 多终端会话隔离 + **120 ms / 512 包**序列重排（另含 Bitmap/ETA V2 实验扩展） |
| **推荐 TUN MTU** | `1320`（外层 IPv4 总长 ≤ 1374 B，防分片） | `1320`（外层 IPv4 总长 ≤ 1374 B，防分片） | 默认适配标准隧道帧（可按链路 PMTU 调整） |
| **构建工具链** | Client: JDK 11 + Gradle 7.0.2<br/>Proxy: JDK 8/11+ + Maven | Client: JDK 11 + Gradle 7.0.2<br/>Proxy: JDK 8/11+ + Maven | Client: JDK 17 + Gradle 7.5 (含 `lib-mesh`)<br/>Proxy: JDK 8/11/17 + Maven |

> [!IMPORTANT]
> **版本配套原则**：三个阶段的客户端 APK `applicationId` 均为 `com.neu.acceleration`，但隧道头长度（26B vs. 30B）与 ACK/会话语义各自独立。部署实验时**必须成对使用同一阶段目录下的 `Client` 与 `ProxyServer`**，切勿跨阶段混连。

---

## 3. 核心工程特性

- **零内核侵入与应用透明**：移动终端基于 `VpnService` 按应用白名单（或全局 `allApp`）捕获 IPv4 数据包，通过 `VpnService.protect()` 保护外层多网卡绑定 Socket 免受路由环路影响；服务端基于 JNI 操作 `/dev/net/tun` 并配合 Linux `conntrack/MASQUERADE` 完成双向地址映射。
- **高鲁棒会话与去重/重排引擎**：
  - 采用 65,536 包滑动窗口（支持 32 位序号回绕）替代早期定长数组清零方案，彻底消除百万包边界抖动与迟到副本误重置问题；
  - 发送队列与 VPN/TUN 写入队列均设为非阻塞有界队列（满队列淘汰最旧包），防止单一劣化链路阻塞健康链路或挂死接收循环；
  - 异常短包、非法包类型、跨会话旧包、IPv4 头部截断包均在边界过滤且不中断工作线程。
- **物理拓扑与业务角色解耦的 D2D 四层组网**：
  - 将 Wi-Fi Direct `Group Owner / Station` 物理身份与 `BENEFICIARY（被助力机）/ RELAY_PROVIDER（供网机）` 业务身份解耦，扫码自动完成 **L1 Wi-Fi Direct 建组 → L2 虚拟 IP 与邻居发现 → L3 D2D 持久 TCP 长连接 → L4 `PEERHELLO` 会话注册**；
  - 供网机采用纯用户态中继转发（Relay-Only），无需开启自身 VPN 即可同时为多台终端提供相互隔离的蜂窝出口。
- **可复现实验工具链与脱敏可移植配置**：
  - `TunDevice` 支持 `-Dtun.lib.path`、`TUN_LIB_PATH` 与相对路径自动查找 `.so`，并在首次打开 TUN 时按需加载，支持在 Windows / macOS / Linux CI 无 TUN 环境下直接运行全量 Java 单元测试；
  - 客户端支持通过 `-PproxyHost=YOUR_IP` 或 `local.properties` 注入代理服务器地址，无需硬编码修改 Java 源码；
  - 随附独立高吞吐测速工具 **`tools/speedtest-app`**（支持绑定默认网络 / 蜂窝 / Wi-Fi 或 D2D，服务端每 250 ms 自动采样输出 CSV 与速率曲线 PNG）以及时延分解测试集 **`tools/echo-testbench`**。

---

## 4. 实验验证摘要与证据边界

在真实移动弱网场景下，采用同一终端、固定位置与未缓存视频流，对**阶段一（单机双路全冗余 R2）**进行了三组“单蜂窝路径 vs. 蜂窝 + Wi-Fi 双路全冗余”对照测试，基于原始录像逐帧显示时间戳（PTS）统计累计卡顿时长：

| 实验组 | 单路（仅蜂窝）卡顿帧数 | 单路卡顿时长 (s) | 双路（蜂窝 + Wi-Fi）卡顿帧数 | 双路卡顿时长 (s) | 卡顿减少时长 (s) | 卡顿减少比例 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 第 1 组 | 483 | 16.121 | 331 | 11.056 | 5.065 | **31.42%** |
| 第 2 组 | 1239 | 41.382 | 699 | 23.344 | 18.037 | **43.59%** |
| 第 3 组 | 770 | 27.146 | 339 | 11.323 | 15.823 | **58.29%** |
| **三组合计** | **2492** | **84.648** | **1369** | **45.723** | **38.925** | **45.98%** |

- **指标口径说明**：$\text{减少比例} = (\text{单路累计卡顿时间} - \text{双路累计卡顿时间}) / \text{单路累计卡顿时间}$；合计比例按三组累计卡顿总时长计算（六位小数精确核算见 [实验复现与评测指南](docs/reproduction-and-evaluation.md)）。
- **适用边界说明**：全冗余双发会在云代理侧产生约双倍外层下行带宽消耗，适合云端出口带宽充足而终端最后一公里无线链路存在突发丢包/抖动的场景；当云服务器公网出口带宽本身成为瓶颈，或两台 D2D 供网手机共享同一拥塞基站扇区时，多路径收益将受限于公共瓶颈。

---

## 5. 仓库目录结构

```text
mobile-multipath-transport/
├── 01-single-redundancy/          # 阶段一：单机 Wi-Fi + 蜂窝全冗余传输 (26B HonHdr)
│   ├── Client/                    #   Android VpnService 客户端 (Gradle 7.0.2 / JDK 11)
│   └── ProxyServer/               #   Linux TUN 全冗余代理服务端 (Maven / 18 项回归单测)
├── 02-single-aggregation/         # 阶段二：单机双路上行在途聚合传输 (26B HonHdr)
│   ├── Client/                    #   Android VpnService 客户端 (16 项回归单测)
│   └── ProxyServer/               #   Linux TUN 聚合与 20ms 有界重排服务端 (17 项回归单测)
├── 03-d2d-mesh/                   # 阶段三：多机 Wi-Fi Direct D2D 协同组网与调度 (30B HonHdr)
│   ├── lib-mesh/                  #   Wi-Fi Direct 虚拟组网底层库 (Kotlin/Java 17, LGPL-3.0)
│   └── Mesh/
│       ├── Client/                #   三机协同客户端 (一助二/二助一 + EDPF/ETA V1/RR/mRTT)
│       └── ProxyServer/           #   多终端映射、PROBEPKG 探测与重排代理服务端
├── tools/
│   ├── speedtest-app/             # SPT2 移动链路 TCP/UDP 吞吐测速 App + 无头 Java 测速服务端
│   └── echo-testbench/            # 隧道处理开销与端到端 RTT 分解测试工具 (Server + TestGame)
├── scripts/
│   ├── build-jni.sh               # Linux 下自动定位 JDK 头文件并编译 tunDevice.so
│   ├── setup-tun-nat.sh           # 一键配置持久化 tun0 (10.0.0.1/24, MTU 1320) 与 iptables NAT
│   ├── teardown-tun-nat.sh        # 按状态记录精确回滚本次新增的 tun0 与 NAT 规则
│   └── tc-netem-emulation.sh      # 基于 Linux tc HTB + netem 的双路径带宽比例与弱网仿真脚本
├── docs/
│   ├── architecture-and-protocol.md
│   ├── d2d-mesh-networking.md
│   ├── scheduling-algorithms.md
│   └── reproduction-and-evaluation.md
└── .github/workflows/ci.yml       # Ubuntu 自动化编译、JNI 构建与 JUnit 回归测试流水线
```

---

## 6. 快速开始

### 6.1 部署 Linux 云端代理（以阶段一单机全冗余为例）

准备一台具备公网 IP、开放 `UDP 18881/18882` 防火墙/安全组、支持 `/dev/net/tun` 的 Linux 主机（安装了 JDK 8/11+、`maven`、`g++`、`iproute2`、`iptables`）：

```bash
# 1. 编译三个代理模块（或指定单个模块）的 Linux JNI 动态库 tunDevice.so
bash scripts/build-jni.sh 01-single-redundancy/ProxyServer

# 2. 编译 Java 代码、运行单元测试并拉取运行时依赖
cd 01-single-redundancy/ProxyServer
mvn test
mvn package dependency:copy-dependencies -DincludeScope=runtime
cd ../..

# 3. 初始化 tun0 (10.0.0.1/24, MTU 1320)、开启 IPv4 转发并配置出口 NAT
sudo TUN_MTU=1320 bash scripts/setup-tun-nat.sh

# 4. 启动代理服务（前台运行，Ctrl+C 停止）
sudo bash 01-single-redundancy/ProxyServer/start-redundant.sh
```

> 测试结束后，可执行 `sudo bash scripts/teardown-tun-nat.sh` 仅撤销 `setup-tun-nat.sh` 新增的网卡与转发规则。阶段二与阶段三服务端只需将路径替换为 `02-single-aggregation/ProxyServer` 或 `03-d2d-mesh/Mesh/ProxyServer`。

### 6.2 编译 Android 客户端

无需修改任何 Java 源码，直接通过 Gradle 参数 `-PproxyHost=<你的代理公网IP>`（或复制 `local.properties.example` 为 `local.properties` 并填写 `sdk.dir` 与 `proxy.host`）构建 APK：

```bash
# 阶段一 / 阶段二客户端：需使用 JDK 11 运行 Gradle 7.0.2（Windows PowerShell 下建议对 -P 参数加双引号）
cd 01-single-redundancy/Client
./gradlew :app:testDebugUnitTest :app:assembleDebug "-PproxyHost=YOUR_PROXY_PUBLIC_IP"

# 阶段三 D2D Mesh 客户端：需使用 JDK 17 运行 Gradle 7.5（自动关联 ../../lib-mesh）
cd ../../03-d2d-mesh/Mesh/Client
./gradlew :app:testDebugUnitTest :app:assembleDebug "-PproxyHost=YOUR_PROXY_PUBLIC_IP"
```

安装对应目录下的 `app/build/outputs/apk/debug/*.apk` 至 Android 真机，同时开启 Wi-Fi 与移动数据（D2D 模式需准备 2～3 台支持 Wi-Fi Direct 的手机并授予附近设备/定位/相机权限），选择目标应用并点击 `START` 授权 VPN 即可建立多路径隧道。

---

## 7. 自动化测试验证

仓库内置覆盖协议编解码、32 位序号回绕、65,536 包滑动窗口去重、有界重排缓冲区、会话切换隔离、异常短包防护、周期 `PROBEPKG` 探测以及 ETA/EDPF/mRTT 调度器的单元测试：

```bash
# 运行全部三个阶段 ProxyServer 的 Maven JUnit 单元测试（支持 Windows / macOS / Linux）
mvn -B -f 01-single-redundancy/ProxyServer/pom.xml test
mvn -B -f 02-single-aggregation/ProxyServer/pom.xml test
mvn -B -f 03-d2d-mesh/Mesh/ProxyServer/pom.xml test
```

---

## 8. 开源许可证

本仓库基于 **[GNU Lesser General Public License v3.0 (LGPL-3.0)](LICENSE)** 协议开源（与 `03-d2d-mesh/lib-mesh` 基于 Meshrabiya 演进的 Wi-Fi Direct 虚拟组网库许可证保持一致）。详细安全与配置规范参见 [SECURITY.md](SECURITY.md)，贡献指南参见 [CONTRIBUTING.md](CONTRIBUTING.md)。

[第三方代码与许可](THIRD_PARTY.md)
