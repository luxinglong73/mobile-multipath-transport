# D2D 三机 Wi-Fi Direct 协同组网架构

本文档说明 `03-d2d-mesh` 模块如何在无需 Root 权限的商业 Android 手机之间建立三机星型近场网络，并用同一套代码同时支撑 **一助二（出口共享与多终端隔离）** 与 **二助一（纯借网与三出口带宽汇聚）** 两种协同传输模式。

---

## 1. 物理拓扑与业务角色解耦

系统底层基于 `lib-mesh` 建立单个 Wi-Fi Direct Group，最多接入两台 Station，构成三机星型物理局域网：

```text
                Wi-Fi Direct 星型组网

                     Group Owner
                     /         \
                    /           \
               Station 1     Station 2
```

核心设计原则是 **物理建组身份（Group Owner / Station）与业务流量角色（被助力机 / 供网机）完全解耦**：

| 协同场景 | 枚举标识 | Wi-Fi Direct Group Owner | Wi-Fi Direct Station | 业务拓扑含义 |
| --- | --- | --- | --- | --- |
| **一助二** | `ONE_HELP_TWO` | 供网机 `H`（创建热点并出码） | 被助力机 `A`、`B`（扫码入组） | 1 台有蜂窝网络的供网机同时向 2 台无网/弱网终端提供相互隔离的互联网接入 |
| **二助一** | `TWO_HELP_ONE` | 被助力机 `A`（创建热点并出码） | 供网机 `B`、`C`（扫码入组） | 1 台主终端同时汇聚 2 台邻近供网机的蜂窝出口（可叠加主终端自身 LTE 形成三出口聚合，或开启纯借网模式） |

代码中仅定义两种正交业务角色（`D2dTrafficRole`），彻底消除“热点创建者必然是主机”或“扫码者必然是助力机”的耦合假设：

| 业务角色 | 枚举值 | 是否开启本机 `VpnService` | 是否主动发起 `18898` TCP 连接 | 是否监听并注册 `RelaySession` | 最大对端数 (`maxPeers`) |
| --- | --- | --- | --- | --- | ---: |
| **被助力机** | `BENEFICIARY` | **是**（拦截业务 App 流量） | **是**（主动连接供网机） | 否 | 一助二为 `1`；二助一为 `2` |
| **供网机** | `RELAY_PROVIDER` | **否**（纯用户态中继转发） | 否 | **是**（校验 `PEERHELLO` 并转发） | 二助一为 `1`；一助二为 `2` |

---

## 2. 二维码会话协商与四层组网状态机

热点创建者生成的二维码承载 `D2dSessionDescriptor`（包含本轮唯一 `sessionId`、`scenario` 场景枚举以及 Wi-Fi Direct `meshUri` 连接凭证）。扫码端解析二维码后，由 `D2dSessionController` 自动推导本机角色、`maxPeers` 与会话隔离标识。

物理 Wi-Fi Direct 连接成功并不代表业务通道可用。`MeshTransferManager` 必须连续推进并通过 **L1–L4 四层状态机** 后，才允许承载业务数据包：

```mermaid
stateDiagram-v2
    [*] --> L1_WiFiDirect: 创建 Group 或扫码连接 meshUri
    L1_WiFiDirect --> L2_VirtualMesh: lib-mesh 分配虚拟地址并广播直连邻居
    L2_VirtualMesh --> L3_TcpChainSocket: 被助力机主动向供网机 18898 端口建立持久 TCP 连接
    L3_TcpChainSocket --> L4_RelaySession: 发送 PEERHELLO 校验 sessionId / connSeq / 角色匹配
    L4_RelaySession --> ActiveRelay: 注册 D2D_1 / D2D_2 通道与 RelaySessionRegistry，开始双向转发
```

- **L1（物理连接层）**：`WifiDirectHotspotManager` 驱动 `AndroidVirtualNode` 建立 Wi-Fi Direct P2P 连接。
- **L2（虚拟网格与邻居发现层）**：`MeshNeighborDiscovery` 识别直连邻居虚拟 IP；在“二助一”场景下，`D2dLaneRegistry` 将先后发现的两台供网机稳定绑定至逻辑通道 `PATH_D2D_1 (4)` 与 `PATH_D2D_2 (6)`。
- **L3（设备间可靠传输层）**：手机与手机之间采用持久 TCP 长连接（`Chain Socket`）承载带长度前缀的 30 字节 `HonHdr` 隧道帧，利用 Wi-Fi Direct 局域网高带宽与 TCP 流控避免近场无线丢包；供网机到云端 `ProxyServer` 仍采用绑定在供网机蜂窝网卡上的无连接外层 UDP（`18882`），避免 TCP-over-TCP 跨公网队头阻塞。
- **L4（会话认证与隔离层）**：通过 `PEERHELLO` 验证同一轮 `sessionId`、期望角色与唯一终端身份后，供网机在 `RelaySessionRegistry` 中为被助力机创建独立中继会话，防止局域网内残留旧连接或非法邻居混入当前业务流。

---

## 3. 供网机中继机制与多终端隔离

1. **免 VPN 中继模式（Relay-Only）**：
   - 供网机不启动 Android `VpnService`，因此不影响供网机本机正常前台应用联网；供网机界面点击“开始”仅打开四段中继实时统计面板（`D2D 上行接收`、`LTE 上行发送`、`LTE 下行接收`、`D2D 下行发送`）。
2. **一助二多终端严格隔离**：
   - 在一助二模式下，被助力机 `A` 与 `B` 各自持有独立的 `connSeq`，`ProxyServer` 为 `A`、`B` 分别分配不同的虚拟 IP（如 `10.0.0.2` 与 `10.0.0.3`）。
   - 供网机 `H` 在 `RelaySessionRegistry` 中按各被助力机的独立会话和外层蜂窝 UDP Socket（或会话映射）分别转发，`ProxyServer` 回包能够精确路由回对应的 `A` 或 `B` TCP 通道，互不串包；当 `A` 断开退出时，`B` 的数据流不受干扰。
3. **保活、故障退化与重入**：
   - D2D 通道内置周期保活探测与超时失效检测；在“二助一”模式下，当某一台供网机蜂窝断网或离开热点范围时，调度器将该 D2D lane 标记失效并在分组边界（或组内故障重选点）自动切回剩余健康出口（如另一台供网机或主手机自身 LTE）；当供网机恢复后可重新接入会话。
