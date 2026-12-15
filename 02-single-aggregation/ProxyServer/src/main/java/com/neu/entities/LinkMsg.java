package com.neu.entities;

import com.neu.acceleration.thread.DownlinkListenerRunnable;
import com.neu.acceleration.thread.DownlinkSendRunnable;
import com.neu.acceleration.thread.PingRunnable;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 一条连接的双路所共用的信息
 */
public class LinkMsg {
    public final ReorderBuffer reorderBuffer = new ReorderBuffer();
    private final ReceiveWindow receiveWindow = new ReceiveWindow();
    private volatile int activeSession = 0;
    private final java.util.HashSet<Integer> retiredSessions = new java.util.HashSet<>();

    public int getSession() { return activeSession; }

    public synchronized boolean activateSession(int session) {
        if (session <= 0 || retiredSessions.contains(session)) return false;
        if (session == activeSession) return true;
        if (activeSession != 0) {
            retiredSessions.add(activeSession);
            recreate();
        }
        activeSession = session;
        return true;
    }

    public boolean[] receeNum = new boolean[1000001];                        //上行数据序号记录
    public long startTime=0;                                                 //连接的开始时间
//    public long ackTime=0;                                                   //上次发送回传包的时间
    public AtomicInteger dataCount = new AtomicInteger(0);         //收到数据包数（保证不重复收包）
    public volatile InetAddress dstIP= null;                                 //上行目的地址
    public volatile float delay=0;                                          //代理-服务器延迟
    private PingRunnable pingTask;
    Thread pingThread;                                                       //ping线程
    public AtomicInteger dataSeq = new AtomicInteger(1);           //下行数据序号（保证不重复收包）
    public long time_receive=0;                                              //最后一次收到数据包的时间
    public long time_accpeted=0;                                             //最后一次接收数据包的时间（去重之后）

    public LinkMsg(){
        pingTask = new PingRunnable(this);
        pingThread=new Thread(pingTask);
        pingThread.start();
    }

    public synchronized boolean publishPingDelay(PingRunnable source, int session,
            InetAddress target, float measured) {
        if (source != pingTask || session != activeSession || !target.equals(dstIP)) return false;
        delay = measured;
        return true;
    }

    public synchronized boolean markReceived(int seq) {
        return receiveWindow.duplicate(seq);
    }

    public synchronized void destroy(){
        pingTask.cancel();
        pingThread.interrupt();
        reorderBuffer.shutdown();
    }
    public synchronized void recreate(){
        receiveWindow.clear();
        reorderBuffer.reset();
        this.receeNum = new boolean[1000001];
        this.startTime=0;
        this.dataCount = new AtomicInteger(0);
        this.dstIP= null;
        this.delay=0;
        this.pingTask.cancel();
        this.pingThread.interrupt();
        this.pingTask = new PingRunnable(this);
        this.pingThread=new Thread(pingTask);
        pingThread.start();
        this.dataSeq = new AtomicInteger(1);
        System.out.println("重置连接信息");
    }
    public synchronized void refreshRcvNum(){
        this.receeNum = new boolean[1000001];
        System.out.println("重置接收数组");
    }
}
