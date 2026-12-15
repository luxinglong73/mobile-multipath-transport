package com.neu.acceleration.thread;

import android.util.Log;
import com.neu.acceleration.controller.NetworkScheduling;
import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.components.ChartActivity;
import com.neu.entities.*;
import com.neu.entities.components.SplbVpnService;
import com.neu.acceleration.debug.Output;
import com.neu.utils.Util;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.DatagramChannel;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingDeque;

public class DownlinkRecvRunnable implements Runnable{
    DatagramChannel recvChannel; //接收信道
    LinkedBlockingDeque<HonData> queue; //下行接收队列
    String pathName; //路径名
    long time_downlinkRecv=0; //记录接收数据的时刻，用于计算下行程序时延开销
    float pathDelay; //该路径时延
    float lossRate=0; //丢包率
    LinkMsg linkMsg=LinkMsg.getInstance();
    final Object lock;

    public static int wifiCountPkg = 0;
    public static int lteCountPkg = 0;
    private static long wifiBytes = 0;
    private static long lteBytes = 0;
    private static long wifiLastBytes = 0;
    private static long lteLastBytes = 0;
    private static long wifiLastTime = 0;
    private static long lteLastTime = 0;
    public DownlinkRecvRunnable(byte pathNum, LinkedBlockingDeque<HonData> queue,Object lock) {
        if (pathNum==HonHdr.PATH_WIFI)
        {
            pathName="wifi";
        }
        else
        {
            pathName="lte";
        }
        this.queue=queue;
        this.lock=lock;
    }

    @Override
    public void run(){
        //初始化信道
        //初始化信道
        if (pathName.equals("wifi")){
            this.recvChannel = MyClientSocket.getWifiChannel();
            if (!MyClientSocket.isWifiReady)
                waitForNetwork();
//            while(!MyClientSocket.isWifiReady); //等待网络绑定成功
        }
        else{
            this.recvChannel = MyClientSocket.getLteChannel();
            if (!MyClientSocket.isLteReady)
                waitForNetwork();
//            while(!MyClientSocket.isLteReady); //等待网络绑定成功
        }

        if (Output.showThreadMsg)
            Log.i("Thread_Msg","running " + pathName + " recvThread in Port:" + recvChannel.socket().getLocalPort());
        //构建一个buffer用来接收数据
        ByteBuffer byteBuffer=ByteBuffer.allocate(PacketAttribute.BUF_LENGTH);
        while (!Thread.currentThread().isInterrupted()){
            byteBuffer.clear();
            try {
                java.net.SocketAddress source = recvChannel.receive(byteBuffer);
                java.net.InetSocketAddress expected = pathName.equals("wifi")
                        ? com.neu.entities.node.ProxyServer.getProxyWifiAddr()
                        : com.neu.entities.node.ProxyServer.getProxyLteAddr();
                if (!expected.equals(source)) continue;
                byteBuffer.flip();
                if (byteBuffer.remaining() < 26) continue;

                if (Output.showPacketDelay){
                    //分解时延
                    time_downlinkRecv=System.nanoTime();
                }

                if (Output.showPacketDetail)
                    System.out.println("Downlink_Msg: "+ SplbVpnService.toHexString(Util.buffer2byte(byteBuffer)));//调试
                HonData honData=new HonData(Util.buffer2byte(byteBuffer));

                handlePacket(honData);

            }catch (ClosedByInterruptException e){
                Log.i("Thread_Msg","chaanel interrupted on "+pathName+" recvThread !");
            }
            catch (IOException | RuntimeException e) {
                if (!recvChannel.isOpen()) break;
                Log.w("Network_Msg", pathName + " packet rejected", e);
            }
        }
        Log.i("Thread_Msg",pathName+" recvThread closed!!");
    }

    void handlePacket(HonData honData) {
        Uplink uplink = Uplink.getInstance();
        synchronized (uplink) {
            byte path = pathName.equals("wifi") ? HonHdr.PATH_WIFI : HonHdr.PATH_LTE;
            if (honData.getHdr().getType() == null || honData.getHdr().getPathNum() != path) return;
            if (uplink.getConnSeq() == 0 || honData.getHdr().getConnSeq() != uplink.getConnSeq()) return;
            if (linkMsg.getStartTime() == 0) linkMsg.setStartTime(honData.getHdr().getTimeStamp());
            switch (honData.getHdr().getType()) {
                case LINK: if (honData.getData().length == 4) handleLink(honData); break;
                case ACKPKG: handleAck(honData); break;
                case RELINK: handleRequestLink(honData); break;
                case DATAPKG:
                case RETRANS: handleData(honData); break;
                default: break;
            }
        }
    }

    void handleData(HonData honData){
        if (!Ipv4Packet.valid(honData.getData())) return;
        linkMsg.setTime_receive(System.currentTimeMillis()); //更新收到数据的时间
        if (pathName.equals("wifi")) isWifiRepeat(honData.getHdr().getDataSeq()); //用于计算wifi丢包率

        if (!isRepeat(honData.getHdr().getDataSeq())) {  //判断收到的包的序号
            linkMsg.getDataCount().incrementAndGet();
            linkMsg.setTime_accpeted(System.currentTimeMillis()); //更新接收(去重)数据的时间

            //放入队列
            if (Output.showPacketDelay)
                honData.getHdr().setTimeStamp(time_downlinkRecv);//将头部中的时间戳更新为刚收包时的时间
            if (Output.showPacketDetail)
                System.out.println("Downlink_realData: "+ SplbVpnService.toHexString(honData.getData()));//调试
            recordPacket(pathName, honData.getData().length + 26);
            if (!queue.offerLast(honData)) {
                queue.pollFirst();
                queue.offerLast(honData);
            }
            double totalTime=(System.nanoTime()-linkMsg.getStartTime())/1e6;
            if (Output.showDownlinkRecvMsg){
                System.out.println("收到"+pathName+"包，该包的数据序号为"+ honData.getHdr().getDataSeq() +",收到的数据包总数为：" + linkMsg.getDataCount()
                        +",总耗时为："+totalTime +",丢包率为："+lossRate);
            }
        }
    }


    void handleAck(HonData packet) {
        Uplink.getInstance().acknowledge(packet.getHdr().getPathNum(),
                packet.getHdr().getDataSeq(), packet.getHdr().getTimeStamp());
    }

    void handleLink(HonData honData){
        // This experiment requires LTE for all downlink traffic.
        if (!pathName.equals("lte")) return;
        try {
            InetAddress mappedIP=InetAddress.getByAddress(honData.getData());
            linkMsg.setMappedIP(mappedIP.getHostAddress());
            linkMsg.setLastDataSeq(0);
        } catch (UnknownHostException e) {
            throw new RuntimeException(e);
        }

    }

    void handleRequestLink(HonData honData){
        HonData sendData=new HonData(honData.getHdr(),Uplink.getInstance().ANDROID_ID);
        //将映射地址作为数据，发送RELINK包给代理端
        Uplink.getInstance().sendPacket(sendData);
        //重置连接信息
//        Downlink.getInstance().setStartTime(0);
//        Downlink.getInstance().setReceeNum(new boolean[1000001]);
//        Downlink.getInstance().setDataCount(new AtomicInteger(0));
    }
    boolean isRepeat(int dataSeq) { return linkMsg.markReceived(dataSeq); }
    boolean isWifiRepeat(int dataSeq) { return linkMsg.markWifiReceived(dataSeq); }

    private static synchronized void recordPacket(String pathName,long bytes) {
        if (pathName.equals("wifi")){
            wifiCountPkg++;
            wifiBytes+=bytes;
        }else {
            lteCountPkg++;
            lteBytes+=bytes;
        }
    }

    public static synchronized long getWifiSpeed() {
        long now=System.currentTimeMillis();
        if (wifiLastTime==0 || now==wifiLastTime){
            wifiLastTime=now;
            wifiLastBytes=wifiBytes;
            return 0;
        }
        long speed=(wifiBytes-wifiLastBytes)*1000/(now-wifiLastTime);
        wifiLastTime=now;
        wifiLastBytes=wifiBytes;
        return speed;
    }

    public static synchronized long getLteSpeed() {
        long now=System.currentTimeMillis();
        if (lteLastTime==0 || now==lteLastTime){
            lteLastTime=now;
            lteLastBytes=lteBytes;
            return 0;
        }
        long speed=(lteBytes-lteLastBytes)*1000/(now-lteLastTime);
        lteLastTime=now;
        lteLastBytes=lteBytes;
        return speed;
    }

    public static synchronized void resetStatistics() {
        wifiCountPkg=0;
        lteCountPkg=0;
        wifiBytes=0;
        lteBytes=0;
        wifiLastBytes=0;
        lteLastBytes=0;
        wifiLastTime=0;
        lteLastTime=0;
    }

    void waitForNetwork(){
        //等待网络绑定成功
        synchronized (lock) {
            Log.i("Thread_Msg",pathName + " RecvThread waiting for network request.");
            try {
                while (!(pathName.equals("wifi") ? MyClientSocket.isWifiReady : MyClientSocket.isLteReady)
                        && !Thread.currentThread().isInterrupted())
                    lock.wait();
            } catch (InterruptedException e) {
                e.printStackTrace();
                Thread.currentThread().interrupt();
            }
        }
    }

}
