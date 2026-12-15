package com.neu.acceleration.debug;


public class Output {
    static boolean[] mode = new boolean[7];
    static boolean[] mode1 = {true, true, false, true, false, true, false};
    static boolean[] uplink = {true, false, false, false, true, false, false};
    static boolean[] downlink = {false, true, false, true, false, false, false};
    static boolean[] simple = {false, false, false, true, false, false, false};
    static boolean[] delay = {false, false, false, true, false, true, false};
    static boolean[] ping = {false, false, false, true, false, false, true};

    static {
        mode = simple;
    }


    //上行发送输出
    static public boolean showUplinkSendMsg = mode[0];
    //下行接收输出
    static public boolean showDownlinkRecvMsg = mode[1];
    //tun收发输出
    static public boolean showTunMsg = mode[2];
    //线程信息输出
    static public boolean showThreadMsg = mode[3];
    //数据包具体数据输出
    static public boolean showPacketDetail = mode[4];
    //数据包时延输出
    static public boolean showPacketDelay = mode[5];
    //数据传输时延输出
    static public boolean showPingDelay = mode[6];
    //时延分解测试专用
    static public boolean showKernelDelay = false;
    // 上行各环节每秒速率统计
    static public boolean showUplinkRate = true;

}
