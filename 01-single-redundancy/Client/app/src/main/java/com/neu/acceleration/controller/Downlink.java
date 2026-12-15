/**
 *
 */

package com.neu.acceleration.controller;

import com.neu.entities.*;
import com.neu.acceleration.thread.DownlinkRecvRunnable;

import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.atomic.AtomicInteger;

public class Downlink {
    public static volatile Downlink instance = null;
    public LinkedBlockingDeque<HonData> queue=new LinkedBlockingDeque<>(256);      //下行接收队列

    private Thread RecvWiFiThread =null;                        //从代理端接收wifi数据包（socket）
    private Thread RecvLTEThread =null;                      //从代理端接收lte数据包（socket）
    LinkMsg linkMsg=LinkMsg.getInstance();

    //获取SocketService类实例
    public static Downlink getInstance(){
        if (instance == null) {
            synchronized (Downlink.class) {
                if (instance == null) {
                    instance = new Downlink();
                }
            }
        }
        return instance;
    }


    public void run() throws UnknownHostException, SocketException, InterruptedException{
        if (RecvWiFiThread==null)
            RecvWiFiThread = new Thread(new DownlinkRecvRunnable(HonHdr.PATH_WIFI,queue,linkMsg.getWifiLock()));//从代理端接收wifi数据包（socket）
        if (RecvLTEThread==null)
            RecvLTEThread =new Thread(new DownlinkRecvRunnable(HonHdr.PATH_LTE,queue,linkMsg.getLteLock())); //从代理端接收lte数据包（socket）
        if (!RecvWiFiThread.isAlive())
            RecvWiFiThread.start();
        if (!RecvLTEThread.isAlive())
            RecvLTEThread.start();
    }

    public void runWifi() throws UnknownHostException, SocketException, InterruptedException{
        if (RecvWiFiThread==null||RecvWiFiThread.isInterrupted()||!RecvWiFiThread.isAlive())
            RecvWiFiThread = new Thread(new DownlinkRecvRunnable(HonHdr.PATH_WIFI,queue,linkMsg.getWifiLock()));
        if (!RecvWiFiThread.isAlive())
            RecvWiFiThread.start();
    }
    public void stopWifi() throws UnknownHostException, SocketException, InterruptedException{
        if (RecvWiFiThread!=null && !RecvWiFiThread.isInterrupted())
            RecvWiFiThread.interrupt();
    }

    public void runLte() throws UnknownHostException, SocketException, InterruptedException{
        if (RecvLTEThread==null||RecvLTEThread.isInterrupted()||!RecvLTEThread.isAlive()){
            RecvLTEThread =new Thread(new DownlinkRecvRunnable(HonHdr.PATH_LTE,queue,linkMsg.getLteLock()));
        }
        if (!RecvLTEThread.isAlive())
            RecvLTEThread.start();
    }
    public void stopLte() throws UnknownHostException, SocketException, InterruptedException{
        if (RecvLTEThread!=null && !RecvLTEThread.isInterrupted())
            RecvLTEThread.interrupt();
    }

    public void stop(){
        queue.clear();
        if(RecvWiFiThread!=null)
            RecvWiFiThread.interrupt();
        if(RecvLTEThread!=null)
            RecvLTEThread.interrupt();
    }



}
