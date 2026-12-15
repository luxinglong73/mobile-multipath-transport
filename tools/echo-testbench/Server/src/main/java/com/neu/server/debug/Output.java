package com.neu.server.debug;

public class Output {
    //上行发送输出
    static public boolean showUplinkSendMsg =true;
    //下行接收输出
    static public boolean showDownlinkRecvMsg =true;
    //tun收发输出
    static public boolean showTunMsg =true;
    //线程信息输出
    static public boolean showThreadMsg =false;
    //数据包具体数据输出
    static public boolean showPacketDetail=false;
    //数据包时延输出
    static public boolean showPacketDelay=true;
    //时延分解测试专用
    static public boolean showKernelDelay=true;
}
