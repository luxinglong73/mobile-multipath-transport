/**
 * 1.接收拦截到的数据包,放入队列
 * 2.根据两条路径的在途包数量选择路径，将数据包发送至代理服务器
 */

package com.neu.acceleration.controller;

import android.os.Handler;
import com.neu.acceleration.debug.UplinkTrafficMonitor;
import com.neu.acceleration.thread.PingRunnable;
import com.neu.entities.components.LoadingDialog;
import com.neu.entities.components.MainActivity;
import com.neu.entities.*;
import com.neu.acceleration.thread.UplinkSendRunnable;
import com.neu.entities.node.ProxyServer;
import com.neu.utils.Util;

import java.io.IOException;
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
    public LinkedBlockingQueue<HonData> wifiQueue=new LinkedBlockingQueue<>(256);
    public LinkedBlockingQueue<HonData> lteQueue=new LinkedBlockingQueue<>(256);
    Thread sendWiFiThread=null;
    Thread sendLTEThread=null;
    public Thread pingThread;
    public String serverAddr=null;
    public byte[] ANDROID_ID;
    LinkMsg linkMsg=LinkMsg.getInstance();
    private final UplinkPathScheduler pathScheduler=new UplinkPathScheduler();
    private final UplinkTrafficMonitor trafficMonitor=new UplinkTrafficMonitor(this);
    private final UplinkReliabilityManager reliabilityManager =
            new UplinkReliabilityManager(new UplinkReliabilityManager.RetransmissionHandler() {
                @Override
                public byte selectRetransmissionPath(byte previousPath) {
                    if (previousPath == HonHdr.PATH_WIFI && MyClientSocket.isLteReady) {
                        return HonHdr.PATH_LTE;
                    }
                    if (previousPath == HonHdr.PATH_LTE && MyClientSocket.isWifiReady) {
                        return HonHdr.PATH_WIFI;
                    }
                    if (previousPath == HonHdr.PATH_WIFI && MyClientSocket.isWifiReady) {
                        return HonHdr.PATH_WIFI;
                    }
                    if (previousPath == HonHdr.PATH_LTE && MyClientSocket.isLteReady) {
                        return HonHdr.PATH_LTE;
                    }
                    return 0;
                }

                @Override
                public boolean enqueueRetransmission(int seq, byte[] data, byte pathNum) {
                    pathScheduler.reservePath(pathNum);
                    HonHdr hdr = new HonHdr(
                            PacketAttribute.packetType.RETRANS,
                            pathNum,
                            1,
                            1,
                            seq,
                            getConnSeq()
                    );
                    try {
                        sendPacket(new HonData(hdr, data));
                        return true;
                    } catch (RuntimeException e) {
                        pathScheduler.sendFailed(pathNum);
                        return false;
                    }
                }

                @Override
                public void transmissionTimedOut(byte pathNum) {
                    pathScheduler.sendFailed(pathNum);
                }
            });

    private final java.security.SecureRandom sessionRandom = new java.security.SecureRandom();
    private volatile int connSeq = 0;

    public int getConnSeq() { return connSeq; }

    public synchronized int beginSession() {
        int next;
        do { next = sessionRandom.nextInt(Integer.MAX_VALUE - 1) + 1; }
        while (next == connSeq || next == 1001);
        connSeq = next;
        reliabilityManager.clear();
        pathScheduler.reset();
        wifiQueue.clear();
        lteQueue.clear();
        Downlink.getInstance().queue.clear();
        linkMsg.setMappedIP(null);
        linkMsg.resetReceiveState();
        return connSeq;
    }

    public synchronized void endSession() {
        connSeq = 0;
        reliabilityManager.clear();
        pathScheduler.reset();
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
        wifiQueue.clear();
        pathScheduler.resetPath(HonHdr.PATH_WIFI);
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
        lteQueue.clear();
        pathScheduler.resetPath(HonHdr.PATH_LTE);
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
        if (connSeq == 0 || honData.getHdr().getConnSeq() != connSeq) return;
        byte path = honData.getHdr().getPathNum();
        Object lock = path == HonHdr.PATH_WIFI ? linkMsg.getWifiLock() : linkMsg.getLteLock();
        synchronized (lock) {
            LinkedBlockingQueue<HonData> queue = path == HonHdr.PATH_WIFI ? wifiQueue : lteQueue;
            if (MyClientSocket.isReady(path) && queue.offer(honData)) {
                trafficMonitor.recordEnqueue(honData);
            } else {
                releaseQueuedPacket(honData);
                trafficMonitor.recordSendFailure(path);
            }
        }
    }

    public void discardQueuedPackets(byte path) {
        LinkedBlockingQueue<HonData> queue = path == HonHdr.PATH_WIFI ? wifiQueue : lteQueue;
        HonData packet;
        while ((packet = queue.poll()) != null) {
            releaseQueuedPacket(packet);
        }
    }

    private void releaseQueuedPacket(HonData packet) {
        PacketAttribute.packetType type = packet.getHdr().getType();
        if (type == PacketAttribute.packetType.DATAPKG || type == PacketAttribute.packetType.NAKPKG
                || type == PacketAttribute.packetType.RETRANS) {
            pathScheduler.sendFailed(packet.getHdr().getPathNum());
        }
    }

    public byte selectPath(){
        return pathScheduler.selectPath(MyClientSocket.isWifiReady,MyClientSocket.isLteReady);
    }

    public void startTrafficMonitor(){
        trafficMonitor.start();
    }

    public void recordTunRead(int bytes){
        trafficMonitor.recordTunRead(bytes);
    }

    public void recordNoPath(){
        trafficMonitor.recordNoPath();
    }

    public void recordSent(HonData honData, int wireBytes){
        trafficMonitor.recordSent(honData, wireBytes);
    }

    public void recordSendFailure(byte pathNum){
        trafficMonitor.recordSendFailure(pathNum);
    }

    public void acknowledge(byte pathNum, int seq, long echoedTimestamp){
        if (reliabilityManager.acknowledge(pathNum, seq, echoedTimestamp)) {
            pathScheduler.acknowledge(pathNum);
            float rtt = (System.nanoTime() - echoedTimestamp) / 1e6f;
            if (pathNum == HonHdr.PATH_WIFI) linkMsg.setWifiDelay(rtt);
            else linkMsg.setLteDelay(rtt);
        }
    }

    public void sendFailed(byte pathNum){
        pathScheduler.sendFailed(pathNum);
    }

    public synchronized boolean prepareSend(HonData honData, byte pathNum) {
        if (connSeq == 0 || honData.getHdr().getConnSeq() != connSeq) return false;
        return reliabilityManager.prepareSend(honData, pathNum);
    }

    public void sendSucceeded(HonData honData, byte pathNum) {
        reliabilityManager.sendSucceeded(honData, pathNum);
    }

    public synchronized void sendFailed(byte pathNum, HonData honData) {
        if (honData.getHdr().getConnSeq() != connSeq) return;
        pathScheduler.sendFailed(pathNum);
        reliabilityManager.sendFailed(honData);
    }

    public long getWifiRtoMillis() {
        return reliabilityManager.getRtoMillis(HonHdr.PATH_WIFI);
    }

    public long getLteRtoMillis() {
        return reliabilityManager.getRtoMillis(HonHdr.PATH_LTE);
    }

    public void resetPath(byte pathNum){
        pathScheduler.resetPath(pathNum);
    }

    public long getWifiInFlight(){
        return pathScheduler.getWifiInFlight();
    }

    public long getLteInFlight(){
        return pathScheduler.getLteInFlight();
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
        wifiQueue.clear();
        lteQueue.clear();
        pathScheduler.reset();
        reliabilityManager.clear();
        trafficMonitor.stop();
        stopPing();
    }
}
