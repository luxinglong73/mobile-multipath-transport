# Acceleration_ProxyServer
* 存放代理端代码

* Uplink：上行流程的抽象类，负责启动双路的接收线程
    * UplinkRecvRunnable类：从客户端处接收数据的Runnable类。调用MappingTable类进行映射表的更新，并将数据写入虚拟设备tun

* Downlink：下行流程的抽象类，负责启动双路的发送线程与一个从虚拟设备tun中读取数据的接收线程
    * RecvThread线程：负责从虚拟设备Tun中读取数据，根据包的目的地址匹配映射表项，将包送往对应的队列（对应一个Socket往客户端回送），并启动一个监听线程DownlinkListenerRunnable负责后续工作
    * DownlinkListenerRunnable：监听映射表项并负责启动发送线程DownlinkSendRunnable类。在映射表项只有其中一路的情况下，该线程会一直监听映射表项，直到发现同设备的来自另一路的连接。
    * DownlinkSendRunnable类：往客户端发送数据的Runnable类。

* MappingTable类：映射表类。有一个静态的链表mapList，用于存放代理服务器当前所有的表项

## ETA V2 实验路径

ETA V2 使用 `HonHdr` 中的 `probeSeq=0x45544132`、`pathSeq=2` 作为显式版本标识。
代理先返回一个带 ETA V2 标识的 `ACKPKG`，表示外层 UDP 数据已收到；数据经过
V2 独立重排队列并成功写入 `tun0` 后，再返回 `DELIVERY_ACK`。交付反馈载荷为三个
大端序 `int`：`nextExpectedSeq`、重排队列长度和最老缺口等待毫秒数。

V2 默认使用 2048 包重排窗口和 300 ms 缺口等待时间。旧策略及 ETA V1 继续使用
原来的 `SequenceReorderBuffer`（512 包、120 ms）和单 ACK，不会被 V2 参数影响。
