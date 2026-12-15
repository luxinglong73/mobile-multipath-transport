# 阶段二：单机双路上行聚合传输 (`02-single-aggregation`)

本目录包含面向移动上行带宽汇聚场景的**单机双路上行聚合系统**（26 字节 `HonHdr` 协议，Aggregate R2 稳定版，服务端 17 项 + 客户端 16 项 JUnit 回归测试）。

## 核心机制

- **在途积压驱动上行选路**：客户端 `UplinkPathScheduler` 基于逐包 `ACKPKG`（携带物理路径回显与时间戳）及超时释放，实时比较 Wi-Fi 与蜂窝的未确认在途包数 `sent - acked`，将每个业务包分配至负载更轻的路径。
- **20 ms / 256 包单调时钟有界重排**：服务端 `ReorderBuffer` 采用单调时钟限制缺口等待上界（`20 ms` 或 `256` 包），抑制异构路径时延差引发的内层 TCP 乱序快重传，同时避免慢路径丢包造成无限队头阻塞。
- **低乱序蜂窝下行与握手门控**：客户端双路并发发起握手，但仅在确认当前会话 LTE 返回通道就绪后才激活 `VpnService`，下行采用单路连续序号回传。

## 构建与运行

### 1. 代理服务端 (`ProxyServer`)

```bash
bash ../scripts/build-jni.sh 02-single-aggregation/ProxyServer
cd ProxyServer
mvn -B test package dependency:copy-dependencies -DincludeScope=runtime
sudo TUN_MTU=1320 bash ../../scripts/setup-tun-nat.sh
sudo bash start-aggregate.sh
```

### 2. Android 客户端 (`Client`)

需使用 **JDK 11** 与 Android SDK 30：

```bash
cd Client
./gradlew :app:testDebugUnitTest :app:assembleDebug -PproxyHost=YOUR_PROXY_PUBLIC_IP
```
