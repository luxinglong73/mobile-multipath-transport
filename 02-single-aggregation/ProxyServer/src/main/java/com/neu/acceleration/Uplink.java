/**
 * 1.创建socket，接收数据包
 * 2.根据Hon头部的设备连接标识，遍历路径映射表，查找匹配的表项，若没有则分配一个空闲的端口进行映射，并将新的映射作为表项添加到映射表中，同时创建两条新队列
 * 3.将数据包写入tun
 */

package com.neu.acceleration;

import com.neu.acceleration.debug.ProxyUplinkTrafficMonitor;
import com.neu.entities.HonHdr;
import com.neu.entities.MappingTable;
import com.neu.entities.node.ProxyServer;
import com.neu.acceleration.thread.UplinkRecvRunnable;

import java.io.IOException;
import java.net.InetAddress;
import java.net.SocketException;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicInteger;

public class Uplink {
    public static Uplink instance = null;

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

    public void run(){
        ProxyUplinkTrafficMonitor.getInstance().start();
        try {
            ProxyServer.getTun().open();//启动tun端口
            //地址池前两项保留
        } catch (SocketException e) {
            e.printStackTrace();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        //启动两个接收线程
        Thread wifiRecvThread = new Thread(new UplinkRecvRunnable(HonHdr.PATH_WIFI));
        Thread lteRecvThread = new Thread(new UplinkRecvRunnable(HonHdr.PATH_LTE));

        wifiRecvThread.start();
        lteRecvThread.start();
    }




}
