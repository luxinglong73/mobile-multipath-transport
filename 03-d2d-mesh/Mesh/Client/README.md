# Acceleration_Client
* 存放client端代码
* 主活动MainActivity：对应视图为activity_main，包含一个Spinner控件和一个Button控件
  * Spinner控件：通过适配器获取应用信息，通过onItemSelected事件将选中的应用包名传给SplbVpnService类
  * Button控件：启动vpn服务和双路收发线程，并跳转至ChartActivity

* 页面活动ChartActivity：对应视图为activity_chart，包含一个LineChart控件和两个Button控件
    * LineChart控件：通过适配器获取应用信息，通过onItemSelected事件将选中的应用包名传给SplbVpnService类
    * Button控件stopButton：停止vpn服务（还没写好）
    * Button控件startGame:开启游戏

* SplbVpnService类：启动vpn服务，将指定了包名的应用数据拦截，并通过虚拟网络设备tun将数据重新交由用户层处理，回程的处理则相反。会启动两个线程分别对tun进行读写操作
    * VpnReadRunnable类：从虚拟设备tun中将数据读取出来的Runnable类。将数据封装上自定义头部HonHdr后放入队列中，交由发送线程UplinkSendRunnable处理
    * VpnWriteRunnable类：将数据写入虚拟设备tun中的Runnable类。数据经接收线程DownlinkRecvRunnable处理后从队列中获得

* Uplink：上行流程的抽象类，负责启动双路的发送线程
    * UplinkSendRunnable类：往代理发送数据的Runnable类。数据经VpnReadRunnable类处理后从队列中获得

* Downlink：下行流程的抽象类，负责启动双路的接收线程
    * DownlinkSendRunnable类：从代理处接收数据的Runnable类。放入队列交由VpnWriteRunnable类处理

* Downlink：下行流程的抽象类，负责启动双路的接收线程
  * DownlinkSendRunnable类：从代理处接收数据的Runnable类。放入队列交由VpnWriteRunnable类处理
