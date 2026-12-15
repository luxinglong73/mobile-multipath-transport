package com.neu.acceleration.thread;

import com.neu.entities.MappingTable;
import com.neu.entities.HonHdr;
import com.neu.acceleration.Downlink;
import com.neu.acceleration.debug.Output;

import java.net.InetAddress;
import java.util.ArrayList;

public class DownlinkListenerRunnable implements Runnable {

    private final InetAddress mappedIP;
    
    // 轮询间隔常量
    private static final long POLL_INTERVAL_MS = 50;

    public DownlinkListenerRunnable(InetAddress mappedIP) {
        this.mappedIP = mappedIP;
    }

    @Override
    public void run() {
        if (Output.showThreadMsg)
            System.out.println("running Listener Thread with mappedIP: " + mappedIP);

        // 使用简单的 boolean 变量替代数组
        boolean wifiFound = false;
        boolean lteFound = false;

        while (!Thread.currentThread().isInterrupted()) {
            ArrayList<MappingTable> outputList = MappingTable.getByMappedIP(MappingTable.mapList, mappedIP);

            if (outputList.isEmpty()) {
                if (Output.showThreadMsg)
                    System.out.println("cant find map with mappedIP: " + mappedIP + ", Stop Listener Thread!");
                // 删除表项记录
                Downlink.getInstance().listenerThreadList.remove(mappedIP);
                break;
            }

            for (MappingTable map : outputList) {
                byte pathNum = map.getPathNum();

                // 若找到映射表项为 wifi 一路
                if (!wifiFound && pathNum == HonHdr.PATH_WIFI) {
                    Thread sendWiFiThread = new Thread(new DownlinkSendRunnable(map));
                    sendWiFiThread.start();
                    wifiFound = true;
                    if (Output.showThreadMsg)
                        System.out.println("Started WiFi SendThread for mappedIP: " + mappedIP);
                }

                // 若找到映射表项为 lte 一路
                if (!lteFound && pathNum == HonHdr.PATH_LTE) {
                    Thread sendLTEThread = new Thread(new DownlinkSendRunnable(map));
                    sendLTEThread.start();
                    lteFound = true;
                    if (Output.showThreadMsg)
                        System.out.println("Started LTE SendThread for mappedIP: " + mappedIP);
                }
            }

            // 若两路都已找到，中断本线程
            if (wifiFound && lteFound) {
                if (Output.showThreadMsg)
                    System.out.println("Stop Listener Thread with mappedIP: " + mappedIP);
                break;
            }

            // sleep 移到 for 循环外部，每轮只 sleep 一次
            try {
                Thread.sleep(POLL_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();  // 恢复中断状态
                break;
            }
        }
    }
}
