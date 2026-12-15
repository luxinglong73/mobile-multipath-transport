# 实验复现、弱网构造与评测报告指南

本文档提供从零搭建端云多路径与三机 D2D 实验环境的完整核验步骤、受控弱网构造方法、单机冗余逐帧视频卡顿实测结果，以及常见排障清单。

---

## 1. 实验硬件与软件矩阵

### 1.1 单机多路径实验（阶段一 & 阶段二）

| 组件 | 规格要求 | 用途说明 |
| --- | --- | --- |
| **Android 真机** | 1 台（Android 7.0+，`minSdk 24`） | 需支持 Wi-Fi 与移动数据同时保持连接并绑定 Socket（无须 Root） |
| **移动数据 SIM 卡** | 1 张 | 提供蜂窝上/下行物理链路 |
| **独立 Wi-Fi AP / PC 热点** | 1 个 | 提供 Wi-Fi 物理链路（使用 PC 共享热点便于在 PC 侧抓取 Wi-Fi 外层隧道包） |
| **Linux 云端代理主机** | 1 台（推荐 Ubuntu/Debian/CentOS x86-64） | 具备公网 IP、`/dev/net/tun`、`root` 权限，安全组放行 `UDP 18881/18882` |
| **业务测试服务器** | 1 台（独立主机更佳） | 运行 `iperf3 -s`、`tools/speedtest-app` 测速服务端或 `tools/echo-testbench/Server` |
| **开发构建环境** | JDK 11、Maven 3.6+、Android SDK 30 | 阶段一与阶段二客户端 Gradle Wrapper 为 `7.0.2`（需使用 **JDK 11** 执行 Gradle） |

### 1.2 三机 D2D 协同实验（阶段三 `03-d2d-mesh`）

- **Android 真机**：2～3 台（Android 8.0+，`minSdk 26`，支持 Wi-Fi Direct，Group Owner 需能同时接入 2 台 Station 并维持蜂窝并发；授予相机、附近设备/定位权限）。
  - *一助二*：供网机 `H` 具备可用 SIM 卡移动数据；被助力机 `A`、`B` 可关闭自身移动数据。
  - *二助一（纯借网）*：供网机 `B`、`C` 各具备可用移动数据；被助力机 `A` 关闭自身移动数据。
  - *二助一（三出口聚合）*：`A`、`B`、`C` 三台均开启可用移动数据（两台供网机出口若分属不同运营商或独立基站扇区，汇聚增益更显著）。
- **开发构建环境**：`03-d2d-mesh/Mesh/Client` 依赖 `lib-mesh`（Java/Kotlin 17 字节码，Gradle `7.5`，`compileSdk 34`），构建阶段三客户端需使用 **JDK 17**。

---

## 2. 端到端闭环验证与三点抓包核验

首次部署建议按以下顺序验证“封装 → 转发 → 去重/重排 → 回程 NAT”完整闭环：

1. **启动 Linux 代理与业务测试端**：
   ```bash
   # 在代理主机编译 JNI 与 Java 代码并初始化 tun0 + NAT
   bash scripts/build-jni.sh
   mvn -B -f 01-single-redundancy/ProxyServer/pom.xml test package dependency:copy-dependencies -DincludeScope=runtime
   sudo TUN_MTU=1320 bash scripts/setup-tun-nat.sh
   sudo bash 01-single-redundancy/ProxyServer/start-redundant.sh
   ```
2. **三点同步抓包取证**：
   ```bash
   # (1) 代理公网网卡：核验 UDP 18881 (Wi-Fi) 与 18882 (蜂窝) 双路外层隧道流量均到达
   sudo tcpdump -ni <WAN_IF> 'udp port 18881 or udp port 18882' -s 0 -w outer.pcap

   # (2) 代理 tun0 接口：核验解封装与去重后的内层原始 IPv4 报文（源 IP 为 10.0.0.x）
   sudo tcpdump -ni tun0 -s 0 -w inner_tun0.pcap

   # (3) 独立业务测试服务器：核验经 NAT 转发后业务端仅收到唯一一份无重复业务报文
   sudo tcpdump -ni <SERVER_IF> 'port 18883' -s 0 -w target_receiver.pcap
   ```
3. **报文长度核验基准**：
   - 当发送 `1000` 字节无选项 IPv4 UDP 业务净荷时，内层 IPv4 包长为 `1000 + 8 + 20 = 1028` 字节；
   - 阶段一/二（26 字节 `HonHdr`）外层 UDP 净荷应精确为 `1028 + 26 = 1054` 字节，外层 IPv4 总长为 `1054 + 8 + 20 = 1082` 字节；
   - 阶段三（30 字节 `HonHdr`）外层 UDP 净荷为 `1058` 字节，外层 IPv4 总长为 `1086` 字节。

---

## 3. 受控弱网与带宽比例仿真 (`tc-netem-emulation.sh`)

除真实移动穿墙测试外，可使用仓库提供的 `scripts/tc-netem-emulation.sh` 在代理公网网卡出口按 UDP 源端口（`18881` 对应 Wi-Fi 隧道、`18882` 对应蜂窝隧道）构造可重复的带宽比例与弱网损伤：

```bash
# 示例 1：固定总下行预算 40 Mbps（Wi-Fi 20 Mbps + 蜂窝 20 Mbps, 5:5 比例）
sudo WAN_IF=eth0 WIFI_MBIT=20 LTE_MBIT=20 bash scripts/tc-netem-emulation.sh apply

# 示例 2：在 Wi-Fi 下行通道注入 80 ms 附加时延与 1% 随机丢包，蜂窝保持正常
sudo WAN_IF=eth0 WIFI_MBIT=20 LTE_MBIT=20 WIFI_DELAY=80ms WIFI_LOSS=1% bash scripts/tc-netem-emulation.sh apply

# 查看分类命中统计 / 实验后清理本次创建的根队列
sudo WAN_IF=eth0 bash scripts/tc-netem-emulation.sh status
sudo WAN_IF=eth0 bash scripts/tc-netem-emulation.sh clear
```

- **方向边界提示**：代理公网网卡 `egress` 整形控制的是 **Proxy → 手机下行方向**；若需受控限制 **手机 → Proxy 上行方向**，可在 Wi-Fi 接入路由器 / PC 热点侧配置限速，或在代理侧结合 `ifb` 虚拟接口做 `ingress` 整形，也可以使用 `tools/speedtest-app` 内置的客户端发送速率上限（Upload Cap）参数。
- **聚合效率评估指标**：对于固定文件大小的多路径聚合传输，设单 Wi-Fi 完成时间为 $T_{\text{wifi}}$、单蜂窝完成时间为 $T_{\text{cell}}$、双路聚合完成时间为 $T_{\text{agg}}$，则聚合效率 $\eta$ 定义为：
  $$\eta = \frac{T_{\text{wifi}} \times T_{\text{cell}}}{T_{\text{agg}} \times (T_{\text{wifi}} + T_{\text{cell}})} = \frac{1 / T_{\text{agg}}}{1 / T_{\text{wifi}} + 1 / T_{\text{cell}}}$$

---

## 4. 阶段一单机全冗余实测报告（逐帧 PTS 卡顿分析）

### 4.1 实验设置与测量口径

- **对照分组**：同一实验手机、同一测试点位，分别在 **单路代理（仅蜂窝 LTE）** 与 **双路全冗余代理（蜂窝 LTE + Wi-Fi，R2 26 字节协议，MTU 1320，65,536 包滑动去重）** 下连续播放未缓存流媒体视频。
- **卡顿判定方法**：导出原始屏幕录像，使用视频帧显示时间戳（Presentation Timestamp, PTS）逐帧核对画面停滞/缓冲区间并经两轮人工边界复核，精确累加各组卡顿帧数与卡顿持续秒数（保留 6 位小数核算）：

| 实验组 | 单路卡顿帧数 | 单路卡顿时间 (s) | 双路卡顿帧数 | 双路卡顿时间 (s) | 减少卡顿时间 (s) | 卡顿减少比例 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 第 1 组 | 483 | 16.120767 | 331 | 11.055544 | 5.065222 | **31.42%** |
| 第 2 组 | 1239 | 41.381522 | 699 | 23.344489 | 18.037033 | **43.59%** |
| 第 3 组 | 770 | 27.145789 | 339 | 11.322767 | 15.823022 | **58.29%** |
| **合计** | **2492** | **84.648078** | **1369** | **45.722800** | **38.925278** | **45.98%** |

- **严谨性说明**：表中合计减少比例 `45.98%` 按三组累计卡顿总时长 $(84.648078 - 45.722800) / 84.648078$ 计算（并非三组百分比的简单算术平均）；各组原始录像总时长略有差异，复现新实验时建议在记录表中同时保存每轮总播放时长 `play_s`、P95/P99 RTT 以及各物理网卡实际收发字节数。

---

## 5. 标准化实验记录模板与常见排障

### 5.1 推荐每轮实验记录字段 (CSV Schema)

```csv
run_id,stage,strategy,direction,client_version,proxy_version,mtu,wifi_limit_mbps,lte_limit_mbps,bytes_unique,duration_s,goodput_mbps,rtt_mean_ms,rtt_p95_ms,rtt_p99_ms,udp_loss_rate,stall_s,play_s,lte_bytes,wifi_bytes,reorder_wait_ms,recovery_s,notes
```

### 5.2 常见故障速查表

| 故障现象 | 优先排查项 |
| --- | --- |
| 客户端一直处于连接中 / 未分配 `10.0.0.x` | 核对 `-PproxyHost` 构建地址是否与代理公网 IP 一致；检查云服务器安全组与主机防火墙是否放行 **UDP** `18881` 和 `18882`（注意不是仅放行 TCP） |
| 服务端报 `UnsatisfiedLinkError` | 先在目标 Linux 主机执行 `bash scripts/build-jni.sh` 生成与当前 CPU 架构及 JDK 匹配的 `tunDevice.so` |
| 隧道有 `LINK/ACK` 包但网页/业务不通 | 检查 `tun0` 是否为 `10.0.0.1/24` 且处于 `UP`、`sysctl net.ipv4.ip_forward` 是否为 `1`、`iptables -t nat -L POSTROUTING -n -v` 是否有包命中计数 |
| 小包 Ping 正常但大流量下载/视频停滞 | 核对手机 VPN MTU 与代理 `tun0` MTU 是否一致设为 `1320`；抓包检查外层 IPv4 是否发生分片丢包 |
| 浏览器正常但命令行测试工具未走隧道 | Android 按应用分流 VPN 仅拦截白名单包名对应的 UID 流量；测试 `SpeedTestApp` 或 `TestGame` 时在客户端下拉框选中对应应用或 `allApp` |
| D2D 扫码后长期停留在 `0/2` 对端 | 检查三台手机是否授予附近设备/精确定位权限、扫描的是否为**同一轮新建会话**二维码、以及 Group Owner 机型是否支持同时连接 2 台 Wi-Fi Direct Station |
| D2D 供网机点击开始后状态栏无 VPN 图标 | **符合预期设计**：供网机运行在纯用户态 `RELAY_PROVIDER` 中继模式，本身不开启 `VpnService` |
