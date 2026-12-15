package com.neu.acceleration.thread;

import android.util.Log;
import com.neu.acceleration.DTrafficStats;
import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.MyClientSocket;
import com.neu.entities.PacketAttribute;
import com.neu.entities.node.ProxyServer;
import com.neu.entities.components.SplbVpnService;
import com.neu.acceleration.debug.Output;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;


//TODO 从队列中取出数据，通过splb程序与代理服务器建立UDP连接，将数据包发送至代理服务器
public class UplinkSendRunnable implements Runnable{

    DatagramChannel sendChannel;
    LinkedBlockingQueue<HonData> queue;
    String pathName;
    InetSocketAddress dstAddr;
    boolean isExceptionPrinted=false;
    final Object lock;
    final byte pathNum;

    public UplinkSendRunnable(byte pathNum, LinkedBlockingQueue<HonData> queue,Object lock) {
        this.pathNum=pathNum;
        if (pathNum==HonHdr.PATH_WIFI)
        {
            pathName="wifi";
            dstAddr =ProxyServer.getProxyWifiAddr();
        }
        else
        {
            pathName="lte";
            dstAddr =ProxyServer.getProxyLteAddr();
        }

        this.queue=queue;
        this.lock=lock;
    }

    @Override
    public void run(){
        //初始化信道
        if (pathName.equals("wifi")){
            this.sendChannel = MyClientSocket.getWifiChannel();
            //等待网络绑定成功
            if (!MyClientSocket.isWifiReady)
                waitForNetwork();
//            while(!MyClientSocket.isWifiReady);
        }
        else{
            this.sendChannel = MyClientSocket.getLteChannel();
            //等待网络绑定成功
            if (!MyClientSocket.isLteReady)
                waitForNetwork();
//            while(!MyClientSocket.isLteReady);
        }

        if (Output.showThreadMsg)
            Log.i("Thread_Msg","running SendThread in " + pathName + " path, Proxy Socket : " + dstAddr);
        while (!Thread.currentThread().isInterrupted()) {
            waitForNetwork();
            if (Thread.currentThread().isInterrupted()) break;

            //从队列中取出带有HonHdr头部的数据
            HonData honData = null;
            try {
                honData = queue.take();
            } catch (InterruptedException e) {
                Log.i("Thread_Msg","queue interrupted on "+pathName+" sendThread !");
                Thread.currentThread().interrupt();
            }
            if (honData != null) {
                if (honData.getHdr().getConnSeq() != Uplink.getInstance().getConnSeq()) continue;
                if (!MyClientSocket.isReady(pathNum)) {
                    rollbackReservation(honData);
                    continue;
                }
                try {
                    //创建新的头部，更新时间戳
                    HonHdr hdr = honData.getHdr();
                    if (Output.showPacketDelay){
                        DelayCount.printDelay(DelayCount.getNanoDelay(hdr.getTimeStamp()),DelayCount.Type.uplink);
                    }
                    //更新头部的时间戳
                    hdr.setTimeStamp(System.nanoTime());
                    honData.setHdr(hdr);
                    Uplink uplink = Uplink.getInstance();
                    if (!uplink.prepareSend(honData, pathNum)) {
                        continue;
                    }
                    byte[] sendData = honData.toByteArray();
                    if(Output.showPacketDetail)
                        System.out.println("Uplink_sendData: "+ SplbVpnService.toHexString(sendData)); //调试
                    ByteBuffer sendBuffer=ByteBuffer.wrap(sendData);

                    if (sendChannel.isOpen()){
                        //发送数据
                        int sentBytes = sendChannel.send(sendBuffer, dstAddr);
                        if (sentBytes != sendData.length)
                            throw new SocketException("Incomplete UDP send");
                        uplink.sendSucceeded(honData, pathNum);
                        uplink.recordSent(honData, sentBytes);
                        //计算发送数据量
                        if (Objects.equals(pathName, "wifi"))
                            DTrafficStats.wifiTxBytes +=sentBytes;
                        else
                            DTrafficStats.lteTxBytes +=sentBytes;
                        if (Output.showUplinkSendMsg){
                            System.out.println("发送"+pathName+"包，源端口：" + sendChannel.socket().getLocalPort() + ",目的端口:" +
                                    dstAddr.getPort() + ",数据序号为:" + hdr.getDataSeq());//调试用
                        }
                    }
                    else
                        throw new SocketException();

                    isExceptionPrinted=false; //只输出一次异常
                }catch (SocketException e){
                    Uplink.getInstance().recordSendFailure(pathNum);
                    rollbackReservation(honData);
                    if (!isExceptionPrinted){
                        System.out.println(pathName+"一路socket异常，网络不可达!");
                    }
                    isExceptionPrinted=true;
                }
                catch (IOException e) {
                    Uplink.getInstance().recordSendFailure(pathNum);
                    rollbackReservation(honData);
                    e.printStackTrace();
                }
            }
        }
        Log.i("Thread_Msg",pathName+" sendThread closed!!");
    }

    private void rollbackReservation(HonData honData){
        PacketAttribute.packetType type=honData.getHdr().getType();
        if (type==PacketAttribute.packetType.DATAPKG
                || type==PacketAttribute.packetType.NAKPKG
                || type==PacketAttribute.packetType.RETRANS) {
            Uplink.getInstance().sendFailed(pathNum, honData);
        }
    }

    void waitForNetwork(){
        //等待网络绑定成功
        synchronized (lock) {
            try {
                while (!MyClientSocket.isReady(pathNum)) {
                    Log.i("Thread_Msg",pathName + " SendThread waiting for network request.");
                    lock.wait();
                }
            } catch (InterruptedException e) {
                e.printStackTrace();
                Thread.currentThread().interrupt();
            }
        }
    }

}
