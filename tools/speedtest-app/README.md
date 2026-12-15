# NetworkSpeedTest (`tools/speedtest-app`)

配套独立 Android TCP/UDP 吞吐测速客户端与无头（Headless）Java 测速服务端，采用 `SPT2` 协议，用于评估单路径、双路聚合及三机 D2D 协同场景下的真实应用层有效吞吐（Goodput）、网卡 UID 发送速率与 UDP 丢包率。

## 功能特性

- **双协议精准测速**：
  - **TCP SPT2**：固定总字节数真实上传/下载（默认服务端端口 `17779`），自动报告总耗时、平均吞吐率以及 Android 应用 UID 网卡侧实际发送字节数（含协议头与重传开销）。
  - **UDP SPT2**：固定数据量可配置包长测试（默认服务端端口 `17778`），接收端精确统计丢包数量与丢包率。
- **可选发送限速与网卡绑定**：支持设置上行速率上限（Mbps，`0` 表示不限速），并支持绑定系统默认网络、蜂窝网络或 Wi-Fi/D2D 网络。
- **服务端 250 ms 时间序列采样**：每次上传测速完成后，服务端自动在 `speed-results/` 目录下输出：
  - `*.csv`：经过时间、区间字节、区间速率 (Mbps)、累计平均速率 (Mbps) 与累计字节；
  - `*.png`：基于 Java Headless AWT 自动绘制的瞬时/平均接收吞吐曲线图（无需额外安装 Python 绘图库），并自动清理临时上传负载文件。

## 构建与启动

### 1. 启动测速服务端

构建或打包 `server` 模块后，在业务测试服务器上运行（需在防火墙/安全组放行 `17779/tcp` 与 `17778/udp`）：

```bash
java -Djava.awt.headless=true -jar speedtest-server.jar 17779 17778
```

启动成功后终端将输出：
```text
SpeedTestServer listening on 0.0.0.0: TCP=17779, UDP=17778
```

### 2. 构建 Android 测速 App

使用 **JDK 17** 构建：

```bash
cd tools/speedtest-app
./gradlew :app:assembleDebug
```

在手机安装后输入你的测速服务器公网 IP（例如 `203.0.113.20`）与端口即可开始测试；配合多路径客户端测试时，请在多路径客户端中选择 `com.neu.speedtest`（或 `allApp`）使其流量进入 VPN 隧道。
