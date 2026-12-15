package com.neu.acceleration.thread;

import android.util.Log;
import com.neu.acceleration.DTrafficStats;
import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.MyClientSocket;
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

    public UplinkSendRunnable(byte pathNum, LinkedBlockingQueue<HonData> queue,Object lock) {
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

            //从队列中取出带有HonHdr头部的数据
            HonData honData = null;
            try {
                waitForNetwork();
                honData = queue.take();
            } catch (InterruptedException e) {
                Log.i("Thread_Msg","queue interrupted on "+pathName+" sendThread !");
                Thread.currentThread().interrupt();
            }
            if (honData != null) {
                if (!isReady() || honData.getHdr().getConnSeq() != com.neu.acceleration.controller.Uplink.getInstance().getConnSeq()) continue;
                try {
                    //创建新的头部，更新时间戳
                    HonHdr hdr = new HonHdr(honData.getHdr().toByteArray());
                    if (Output.showPacketDelay){
                        DelayCount.printDelay(DelayCount.getNanoDelay(hdr.getTimeStamp()),DelayCount.Type.uplink);
                    }
                    //更新头部的时间戳
                    hdr.setTimeStamp(System.nanoTime());
                    honData.setHdr(hdr);
                    byte[] sendData = honData.toByteArray();
                    if(Output.showPacketDetail)
                        System.out.println("Uplink_sendData: "+ SplbVpnService.toHexString(sendData)); //调试
                    ByteBuffer sendBuffer=ByteBuffer.wrap(sendData);

                    if (sendChannel.isOpen()){
                        //发送数据
                        int sentBytes = sendChannel.send(sendBuffer, dstAddr);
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
                        throw new SocketException("Channel is closed");

                    isExceptionPrinted=false; //只输出一次异常
                }catch (SocketException e){
                    if (!isExceptionPrinted){
                        Log.e("Network_Msg", pathName + " send failed", e);
                    }
                    isExceptionPrinted=true;
                }
                catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
        Log.i("Thread_Msg",pathName+" sendThread closed!!");
    }

    void waitForNetwork(){
        //等待网络绑定成功
        synchronized (lock) {
            try {
                while (!isReady() && !Thread.currentThread().isInterrupted()) {
                    Log.i("Thread_Msg",pathName + " SendThread waiting for network request.");
                    lock.wait();
                }
            } catch (InterruptedException e) {
                e.printStackTrace();
                Thread.currentThread().interrupt();
            }
        }
    }

    private boolean isReady() {
        return pathName.equals("wifi") ? MyClientSocket.isWifiReady : MyClientSocket.isLteReady;
    }

}
