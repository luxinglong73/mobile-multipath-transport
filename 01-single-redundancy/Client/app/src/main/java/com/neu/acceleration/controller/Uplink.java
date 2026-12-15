/**
 * 1.接收拦截到的数据包,放入队列
 * 2.从队列中取出数据，通过splb程序与代理服务器建立UDP连接，将数据包以双路双发方式发送至代理服务器
 */

package com.neu.acceleration.controller;

import android.os.Handler;
import com.neu.acceleration.thread.PingRunnable;
import com.neu.entities.components.LoadingDialog;
import com.neu.entities.components.MainActivity;
import com.neu.entities.*;
import com.neu.acceleration.thread.UplinkSendRunnable;
import com.neu.entities.node.ProxyServer;
import com.neu.utils.Util;

import java.io.IOException;
import java.security.SecureRandom;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.concurrent.LinkedBlockingQueue;

public class Uplink {
    public static volatile Uplink instance = null;
//    public String mappedIP=null;
    public static final int MAX_QUEUED_PACKETS = 256;
    public LinkedBlockingQueue<HonData> wifiQueue=new LinkedBlockingQueue<>(MAX_QUEUED_PACKETS);
    public LinkedBlockingQueue<HonData> lteQueue=new LinkedBlockingQueue<>(MAX_QUEUED_PACKETS);
    Thread sendWiFiThread=null;
    Thread sendLTEThread=null;
    public Thread pingThread;
    public String serverAddr=null;
    public byte[] ANDROID_ID;
    LinkMsg linkMsg=LinkMsg.getInstance();
    private final SecureRandom sessionRandom = new SecureRandom();
    private volatile int connSeq = 0;

    public int getConnSeq() { return connSeq; }

    public synchronized int beginSession() {
        int next;
        do { next = sessionRandom.nextInt(Integer.MAX_VALUE - 1) + 1; }
        while (next == connSeq || next == 1001);
        connSeq = next;
        wifiQueue.clear();
        lteQueue.clear();
        Downlink.getInstance().queue.clear();
        linkMsg.setMappedIP(null);
        linkMsg.resetReceiveState();
        return connSeq;
    }

    public synchronized void endSession() {
        connSeq = 0;
        wifiQueue.clear();
        lteQueue.clear();
        Downlink.getInstance().queue.clear();
    }


    //获取SocketService类实例
    public static Uplink getInstance(){
        if (instance == null) {
            synchronized (Uplink.class) {
                if (instance == null) {
                    instance = new Uplink();
                }
            }
        }
        return instance;
    }


    //TODO 从队列中取出数据，通过splb程序与代理服务器建立UDP连接，将数据包发送至代理服务器
    public void run() throws UnknownHostException, SocketException, InterruptedException{
        //向客户端发送wifi数据包（socket）
        //启动线程
        if (sendWiFiThread==null)
            sendWiFiThread=new Thread(new UplinkSendRunnable(HonHdr.PATH_WIFI, wifiQueue,linkMsg.getWifiLock()));
        if (sendLTEThread==null)
            sendLTEThread=new Thread(new UplinkSendRunnable(HonHdr.PATH_LTE, lteQueue,linkMsg.getLteLock()));
        if (!sendWiFiThread.isAlive())
            sendWiFiThread.start();
        if (!sendLTEThread.isAlive())
            sendLTEThread.start();
    }


    public void runWifi() throws UnknownHostException, SocketException, InterruptedException{
        if (sendWiFiThread==null||sendWiFiThread.isInterrupted()||!sendWiFiThread.isAlive()) //线程不能被多次start
            sendWiFiThread=new Thread(new UplinkSendRunnable(HonHdr.PATH_WIFI, wifiQueue,linkMsg.getWifiLock()));
        if (!sendWiFiThread.isAlive())
            sendWiFiThread.start();
    }
    public void stopWifi() throws UnknownHostException, SocketException, InterruptedException{
        if (sendWiFiThread!=null &&!sendWiFiThread.isInterrupted())
            sendWiFiThread.interrupt();
    }
    public void runLte() throws UnknownHostException, SocketException, InterruptedException{
        if (sendLTEThread==null||sendLTEThread.isInterrupted()||!sendLTEThread.isAlive())
            sendLTEThread=new Thread(new UplinkSendRunnable(HonHdr.PATH_LTE, lteQueue,linkMsg.getLteLock()));
        if (!sendLTEThread.isAlive())
            sendLTEThread.start();
    }
    public void stopLte() throws UnknownHostException, SocketException, InterruptedException{
        if (sendLTEThread!=null &&!sendLTEThread.isInterrupted())
            sendLTEThread.interrupt();
    }
    public void runPing(){
        if (pingThread==null ||pingThread.isInterrupted()|| !pingThread.isAlive()){
            pingThread=new Thread(new PingRunnable());
            if (!pingThread.isAlive())
                pingThread.start();
        }
    }

    public void stopPing(){
        if (pingThread!=null&&!pingThread.isInterrupted())
            pingThread.interrupt();
    }

    public void initLink(LoadingDialog dialog) throws InterruptedException {
        final int session = beginSession();
        HonHdr wifihdr=new HonHdr(PacketAttribute.packetType.LINK, HonHdr.PATH_WIFI, 1, 1, 0,session);
        HonHdr ltehdr=new HonHdr(PacketAttribute.packetType.LINK, HonHdr.PATH_LTE, 1, 1, 0,session);
        HonData wifiData=new HonData(wifihdr,ANDROID_ID);
        HonData lteData=new HonData(ltehdr,ANDROID_ID);

        Handler handler=new Handler();
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (session != connSeq) return;
                if (MyClientSocket.isWifiReady)
                    sendPacket(wifiData);
                if (MyClientSocket.isLteReady)
                    sendPacket(lteData);
                if (linkMsg.getMappedIP()!=null){
                    handler.removeCallbacks(this); //停止callback
                    MainActivity.sendMsg(0,linkMsg.getMappedIP());//通知主线程
                    dialog.dismiss();
                }
                else {
                    handler.postDelayed(this,1000);
                }
            }
        }, 0);

    }

    public void sendPacket(HonData honData){
        enqueue(honData);
    }

    public void enqueueRedundant(HonHdr wifiHdr, HonHdr lteHdr, byte[] data) {
        enqueue(new HonData(wifiHdr, data));
        enqueue(new HonData(lteHdr, data));
    }

    public boolean enqueue(HonData honData) {
        boolean wifi = honData.getHdr().getPathNum()==HonHdr.PATH_WIFI;
        Object lock = wifi ? linkMsg.getWifiLock() : linkMsg.getLteLock();
        LinkedBlockingQueue<HonData> queue = wifi ? wifiQueue : lteQueue;
        synchronized (lock) {
            if (connSeq == 0 || honData.getHdr().getConnSeq() != connSeq) return false;
            if (!(wifi ? MyClientSocket.isWifiReady : MyClientSocket.isLteReady))
                return false;
            // A stalled path must not block the other redundant copy or retain old traffic forever.
            if (!queue.offer(honData)) {
                queue.poll();
                queue.offer(honData);
            }
            return true;
        }
    }


    public void runLink(byte pathNum){
        DatagramChannel channel;
        InetSocketAddress dstAddr;
        if (pathNum==HonHdr.PATH_WIFI)
        {
            channel=MyClientSocket.getWifiChannel();
            dstAddr = ProxyServer.getProxyWifiAddr();
        }
        else
        {
            channel=MyClientSocket.getLteChannel();
            dstAddr =ProxyServer.getProxyLteAddr();
        }

        Thread linkSendThread=new Thread(() -> {
            HonHdr hdr=new HonHdr(PacketAttribute.packetType.LINK, pathNum, 1, 1, 0,getConnSeq());
            HonData honData=new HonData(hdr,Uplink.getInstance().ANDROID_ID);
            ByteBuffer sendBuffer=ByteBuffer.wrap(honData.toByteArray());
            try {
                channel.send(sendBuffer, dstAddr);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }

        });

        Thread linkRecvThread=new Thread(() -> {

            ByteBuffer byteBuffer=ByteBuffer.allocate(PacketAttribute.BUF_LENGTH);
            while (!Thread.currentThread().isInterrupted()) {
                byteBuffer.clear();
                try {
                    channel.receive(byteBuffer);
                    byteBuffer.flip();
                    HonData honData=new HonData(Util.buffer2byte(byteBuffer));
                    if (honData.getHdr().getType()== PacketAttribute.packetType.LINK){
                        InetAddress mappedIP=InetAddress.getByAddress(honData.getData());
                        System.out.println(mappedIP);
                    }
                    else {
                        System.out.println("Receive wrong packet in linkRecvThread!");
                    }
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            }


//            ByteBuffer sendBuffer=ByteBuffer.wrap(honData.toByteArray());

        });
        linkSendThread.start();
        linkRecvThread.start();
    }


    public void stop(){
        endSession();
        if(sendLTEThread!=null)
            sendLTEThread.interrupt();
        if(sendWiFiThread!=null)
            sendWiFiThread.interrupt();
        stopPing();
        wifiQueue.clear();
        lteQueue.clear();
    }
}
