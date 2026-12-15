# Acceleration_ProxyServer
* 存放代理端代码

* Uplink：上行流程的抽象类，负责启动双路的接收线程
    * UplinkRecvRunnable类：从客户端处接收数据的Runnable类。调用MappingTable类进行映射表的更新，并将数据写入虚拟设备tun

* Downlink：下行流程的抽象类，负责启动双路的发送线程与一个从虚拟设备tun中读取数据的接收线程
    * RecvThread线程：负责从虚拟设备Tun中读取数据，根据包的目的地址匹配映射表项，将包送往对应的队列（对应一个Socket往客户端回送），并启动一个监听线程DownlinkListenerRunnable负责后续工作
    * DownlinkListenerRunnable：监听映射表项并负责启动发送线程DownlinkSendRunnable类。在映射表项只有其中一路的情况下，该线程会一直监听映射表项，直到发现同设备的来自另一路的连接。
    * DownlinkSendRunnable类：往客户端发送数据的Runnable类。

* MappingTable类：映射表类。有一个静态的链表mapList，用于存放代理服务器当前所有的表项
