# 阶段三：多机 Wi-Fi Direct D2D 协同组网与多链路调度 (`03-d2d-mesh`)

本目录包含基于 Wi-Fi Direct 的**三机近场协同组网与多出口聚合系统**（30 字节 `HonHdr` 协议，含 `groupId` 分组标识）。

## 目录组成

- `lib-mesh/`：基于 Meshrabiya 演进的 Android Wi-Fi Direct 虚拟网格组网底层库（Kotlin/Java 17，LGPL-3.0），负责 P2P 建组、二维码连接 URI 解析、虚拟 IP 分配与直连邻居发现。
- `Mesh/Client/`：三机协同 Android 客户端，支持 **一助二（`ONE_HELP_TWO`）** 与 **二助一（`TWO_HELP_ONE`）** 两种拓扑、**纯借网 / 自动聚合** 两种流量模式，以及 **Legacy 积压加权、Adaptive EDPF、ETA V1 八包滚动虚拟队列、分组轮询（Grouped RR）、分组最小 RTT（Grouped mRTT + 1s `PROBEPKG` 主动探测）** 等多种调度策略。
- `Mesh/ProxyServer/`：多终端映射隔离、序列重排、`PATHCTRL` 联动、`PROBEPKG` 原路探测回显及实验性 Bitmap/ETA V2 交付反馈代理服务端。

> [!IMPORTANT]
> 请保持 `lib-mesh` 与 `Mesh/Client` 的相对目录层级不变（`Mesh/Client/settings.gradle` 通过 `../../lib-mesh` 引用底层库）。

## 构建与运行

### 1. 代理服务端 (`Mesh/ProxyServer`)

```bash
bash ../scripts/build-jni.sh 03-d2d-mesh/Mesh/ProxyServer
cd Mesh/ProxyServer
mvn -B test package dependency:copy-dependencies -DincludeScope=runtime
sudo bash ../../../scripts/setup-tun-nat.sh
sudo bash start-d2d-proxy.sh
```

### 2. Android 协同客户端 (`Mesh/Client`)

需使用 **JDK 17** 与 Android SDK 34：

```bash
cd Mesh/Client
./gradlew :app:testDebugUnitTest :app:assembleDebug -PproxyHost=YOUR_PROXY_PUBLIC_IP
```

详细组网状态机与调度公式推导参见 [`../docs/d2d-mesh-networking.md`](../docs/d2d-mesh-networking.md) 与 [`../docs/scheduling-algorithms.md`](../docs/scheduling-algorithms.md)。
