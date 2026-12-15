# 阶段一：单机双路全冗余传输 (`01-single-redundancy`)

本目录包含面向实时低时延与弱网抗抖动场景的**单机 Wi-Fi + 蜂窝全冗余传输系统**（26 字节 `HonHdr` 协议，客户端基于 R2 稳定版，代理服务端包含 R2.1 `PingRunnable` 重连竞态修复与 18 项 JUnit 回归测试）。

## 核心机制

- **上下行同序号双发**：客户端 `VpnReadRunnable` 与代理端 `Downlink.enqueueRedundant` 为每个 IPv4 业务报文分配单一 `dataSeq` 与 `connSeq`，向 Wi-Fi（UDP `18881`）与蜂窝（UDP `18882`）队列各投递一份副本；任一单路不可用时自动无缝降级为单路传输。
- **65,536 包滑动接收窗口**：双端 `ReceiveWindow` 支持 32 位序号回绕，首份到达报文立即交付 `TUN`，迟到重复副本直接丢弃，零重排等待延迟。
- **有界非阻塞队列与 MTU 对齐**：发送队列与 TUN 写入队列容量均为 `256` 包（满时丢弃最旧包防慢路径阻塞），默认 TUN MTU 为 `1320` 字节。

## 构建与运行

### 1. 代理服务端 (`ProxyServer`)

```bash
# Linux 下编译 JNI 动态库
bash ../scripts/build-jni.sh 01-single-redundancy/ProxyServer

# 运行单元测试并打包运行时依赖
cd ProxyServer
mvn -B test package dependency:copy-dependencies -DincludeScope=runtime

# 初始化 tun0 (MTU 1320) 与 NAT 后启动
sudo TUN_MTU=1320 bash ../../scripts/setup-tun-nat.sh
sudo bash start-redundant.sh
```

### 2. Android 客户端 (`Client`)

需使用 **JDK 11** 与 Android SDK 30：

```bash
cd Client
./gradlew :app:testDebugUnitTest :app:assembleDebug -PproxyHost=YOUR_PROXY_PUBLIC_IP
```
