package com.neu.entities;

import android.net.ConnectivityManager;
import android.net.Network;
import com.neu.acceleration.controller.NetworkManager;
import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.components.App;

import java.util.concurrent.atomic.AtomicInteger;

public class LinkMsg {
    static volatile LinkMsg instance = null;

    private final ReceiveWindow received = new ReceiveWindow();
    private final ReceiveWindow wifiReceived = new ReceiveWindow();
    public synchronized boolean markReceived(int seq) {
        boolean duplicate = received.duplicate(seq);
        if (seq >= 0 && seq < receeNum.length) receeNum[seq] = true;
        return duplicate;
    }
    public synchronized boolean markWifiReceived(int seq) {
        boolean duplicate = wifiReceived.duplicate(seq);
        if (seq >= 0 && seq < wifiReceeNum.length) wifiReceeNum[seq] = true;
        return duplicate;
    }
    public synchronized boolean hasReceived(int seq, boolean wifi) {
        return (wifi ? wifiReceived : received).contains(seq);
    }
    long startTime=0;                                           //下行传输开始时间
    boolean[] receeNum = new boolean[1000001];                  //重复收包判断
    boolean[] wifiReceeNum = new boolean[1000001];                  //wifi收包统计
    AtomicInteger dataCount = new AtomicInteger(0);     //总收包计数
    private int lastDataSeq=0;                                  //最后一个收到的包序号(重启软件时可能会收到上一次连接的大序号包，所以在link阶段需要重置该值)
    volatile String mappedIP=null;                                       //映射地址
    long time_receive=0;                                       //最后一次收到数据包的时间
    long time_accpeted=0;                                       //最后一次接收数据包的时间（去重之后）
    private volatile long wifiRttUpdatedNs, lteRttUpdatedNs;
    public float getFreshWifiDelay() { return RttSample.fresh(wifiDelay,wifiRttUpdatedNs,System.nanoTime()); }
    public float getFreshLteDelay() { return RttSample.fresh(lteDelay,lteRttUpdatedNs,System.nanoTime()); }
    public volatile float wifiDelay=0;                                      //传输段时延（wifi）
    public volatile float lteDelay=0;                                      //传输段时延（蜂窝）
    public float dualDelay=0;                                       //传输段时延（双路）
    public float accDelay =0;                                       //全段时延（加速后）
    public float pingDelay=0;                                      //全段时延（加速前）
    ConnectivityManager.NetworkCallback lteCallback=null;        //lte申请网络的callback
    ConnectivityManager.NetworkCallback wifiCallback=null;       //wifi申请网络的callback
    Network lteNetwork=null;                                    //申请到的lte网络
    Network wifiNetwork=null;                                    //申请到的wifi网络
    DelayCount wifiCount=new DelayCount();                       //wifi时延统计
    DelayCount formerCount=new DelayCount();                     //加速前时延统计
    DelayCount latterCount=new DelayCount();                     //加速后时延统计
    DelayCount wifiLoss=new DelayCount();                        //wifi单路丢包统计
    DelayCount totalLoss=new DelayCount();                       //双路丢包统计
    App app = null;                                              //被加速应用
    Thread subThread = null;                                               //子线程

    final Object wifiLock=new Object();
    final Object lteLock=new Object();

    public long getStartTime() {
        return startTime;
    }

    public void setStartTime(long startTime) {
        this.startTime = startTime;
    }

    public boolean[] getReceeNum() {
        return receeNum;
    }

    public void setReceeNum(boolean[] receeNum) {this.receeNum = receeNum; received.clear();}

    public boolean[] getWifiReceeNum() {
        return wifiReceeNum;
    }

    public void setWifiReceeNum(boolean[] wifiReceeNum) {
        this.wifiReceeNum = wifiReceeNum; wifiReceived.clear();
    }

    public AtomicInteger getDataCount() {
        return dataCount;
    }

    public int getLastDataSeq() {return lastDataSeq;}

    public void setLastDataSeq(int lastDataSeq) {this.lastDataSeq = lastDataSeq;}

    public String getMappedIP() {
        return mappedIP;
    }

    public void setMappedIP(String mappedIP) {
        this.mappedIP = mappedIP;
    }

    public long getTime_receive() {
        return time_receive;
    }

    public void setTime_receive(long time_receive) {
        this.time_receive = time_receive;
    }

    public long getTime_accpeted() {
        return time_accpeted;
    }

    public void setTime_accpeted(long time_accpeted) {
        this.time_accpeted = time_accpeted;
    }

    public float getWifiDelay() {
        return wifiDelay;
    }

    public void setWifiDelay(float wifiDelay) {
        this.wifiDelay = wifiDelay;
        wifiRttUpdatedNs = System.nanoTime();
    }

    public float getLteDelay() {
        return lteDelay;
    }

    public void setLteDelay(float lteDelay) {
        this.lteDelay = lteDelay;
        lteRttUpdatedNs = System.nanoTime();
    }

    public float getDualDelay() {
        return dualDelay;
    }

    public void setDualDelay(float dualDelay) {
        this.dualDelay = dualDelay;
    }

    public float getAccDelay() {
        return accDelay;
    }

    public void setAccDelay(float accDelay) {
        this.accDelay = accDelay;
    }

    public float getPingDelay() {
        return pingDelay;
    }

    public void setPingDelay(float pingDelay) {
        this.pingDelay = pingDelay;
    }

    public DelayCount getWifiCount() {
        return wifiCount;
    }
    public DelayCount getFormerCount() {
        return formerCount;
    }

    public DelayCount getLatterCount() {
        return latterCount;
    }

    public DelayCount getWifiLoss() {
        return wifiLoss;
    }

    public DelayCount getTotalLoss() {
        return totalLoss;
    }

    public ConnectivityManager.NetworkCallback getLteCallback() {
        return lteCallback;
    }
    public void setLteCallback(ConnectivityManager.NetworkCallback lteCallback) {
        this.lteCallback = lteCallback;
    }

    public ConnectivityManager.NetworkCallback getWifiCallback() {
        return wifiCallback;
    }

    public void setWifiCallback(ConnectivityManager.NetworkCallback wifiCallback) {
        this.wifiCallback = wifiCallback;
    }

    public Network getLteNetwork() {
        return lteNetwork;
    }

    public void setLteNetwork(Network lteNetwork) {
        this.lteNetwork = lteNetwork;
    }

    public Network getWifiNetwork() {
        return wifiNetwork;
    }

    public void setWifiNetwork(Network wifiNetwork) {
        this.wifiNetwork = wifiNetwork;
    }
    public App getApp() {
        return app;
    }

    public void setApp(App app) {
        this.app = app;
    }

    public Thread getSubThread() {
        return subThread;
    }

    public void setSubThread(Thread subThread) {
        this.subThread = subThread;
    }

    public Object getWifiLock() {
        return wifiLock;
    }

    public Object getLteLock() {
        return lteLock;
    }

    public synchronized void updateLastDataSeq(int seq) {
        if (seq-lastDataSeq>0)
            this.lastDataSeq = seq;
    }

    public static LinkMsg getInstance(){
        if (instance == null) {
            synchronized (LinkMsg.class) {
                if (instance == null) {
                    instance = new LinkMsg();
                }
            }
        }
        return instance;
    }

    public synchronized void resetReceiveState() {
        com.neu.acceleration.thread.DownlinkRecvRunnable.resetStatistics();
        wifiRttUpdatedNs=lteRttUpdatedNs=0;
        received.clear(); wifiReceived.clear();
        startTime=0;
        receeNum=new boolean[1000001];
        wifiReceeNum=new boolean[1000001];
        dataCount=new AtomicInteger(0);
        lastDataSeq=0;
        time_receive=0;
        time_accpeted=0;
    }

    public synchronized void refresh(){
        com.neu.acceleration.thread.DownlinkRecvRunnable.resetStatistics();
        wifiRttUpdatedNs=lteRttUpdatedNs=0;
        received.clear(); wifiReceived.clear();
        startTime=0;                                           //下行传输开始时间
        receeNum = new boolean[1000001];                  //重复收包判断
        wifiReceeNum = new boolean[1000001];               //wifi收包统计
        dataCount = new AtomicInteger(0);     //总收包计数
        lastDataSeq=0;                                  //最后一个收到的包序号
        mappedIP=null;                                     //映射地址
        time_receive=0;                                       //最后一次收到数据包的时间
        time_accpeted=0;                                       //最后一次接收数据包的时间（去重之后）
        wifiDelay=0;                                      //传输段时延（wifi）
        lteDelay=0;                                      //传输段时延（蜂窝）
        dualDelay=0;                                       //传输段时延（双路）
        accDelay =0;                                       //全段时延（加速后）
        pingDelay=0;                                      //全段时延（加速前）
//        lteCallback=null;                                 //lte申请网络的callback
//        wifiCallback=null;                                  //wifi申请网络的callback
//        lteNetwork=null;                                    //申请到的lte网络
//        wifiNetwork=null;                                    //申请到的wifi网络
        formerCount=new DelayCount();                     //加速前时延统计
        latterCount=new DelayCount();                     //加速后时延统计
        wifiLoss=new DelayCount();                        //wifi单路丢包统计
        totalLoss=new DelayCount();                       //双路丢包统计
        app=null;                                         //被加速应用
        NetworkManager.releaseLTE();
        NetworkManager.releaseWifi();
    }

}
