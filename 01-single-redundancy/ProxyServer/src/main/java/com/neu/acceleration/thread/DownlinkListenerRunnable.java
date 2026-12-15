package com.neu.acceleration.thread;

import com.neu.entities.MappingTable;
import com.neu.entities.HonHdr;
import com.neu.acceleration.Downlink;
import com.neu.acceleration.debug.Output;

import java.net.InetAddress;
import java.util.ArrayList;

public class DownlinkListenerRunnable implements Runnable{

    InetAddress mappedIP;

    public DownlinkListenerRunnable(InetAddress mappedIP){
        this.mappedIP=mappedIP;
    }

    @Override
    public void run() {
        if (Output.showThreadMsg)
            System.out.println("running Listener Thread with mappedIP :" + mappedIP );

        //标记wifi或lte一路的映射表是否找到
        boolean[] isFind={false,false,false};

        while (!Thread.currentThread().isInterrupted()){
            ArrayList<MappingTable> outputList=MappingTable.getByMappedIP(MappingTable.mapList,mappedIP);
            if (outputList.size()==0){
                if (Output.showThreadMsg)
                    System.out.println("cant find map with mappedIP :" + mappedIP +" , Stop Listener Thread!");
                //删除表项记录
                Downlink.getInstance().listenerThreadList.remove(mappedIP);
                Thread.currentThread().interrupt();
                break;
            }
            for (MappingTable map : outputList) {
                //若找到映射表项为wifi一路
                if (!isFind[HonHdr.PATH_WIFI] && map.getPathNum() == HonHdr.PATH_WIFI)
                {
                    //启动SendWiFiThread
                    //向客户端发送wifi数据包（socket）
                    Thread sendWiFiThread = new Thread(new DownlinkSendRunnable(map));
                    sendWiFiThread.start();
                    isFind[HonHdr.PATH_WIFI]=true;
                }

                //若找到映射表项为lte一路
                if (!isFind[HonHdr.PATH_LTE] && map.getPathNum() == HonHdr.PATH_LTE)//映射表项为lte一路
                {
                    //启动SendLTEThread
                    //向客户端发送lte数据包（socket）
                    Thread sendLTEThread = new Thread(new DownlinkSendRunnable(map));
                    sendLTEThread.start();
                    isFind[HonHdr.PATH_LTE]=true;
                }

                //若两路都已找到，中断本线程
                if (isFind[HonHdr.PATH_LTE] && isFind[HonHdr.PATH_WIFI])
                {
                    if (Output.showThreadMsg)
                       System.out.println("Stop Listener Thread with mappedIP :" + mappedIP );
                    Thread.currentThread().interrupt();
                    break;
                }
                //每次循环之间间隔50ms
                try {
                    Thread.sleep(50);
                } catch (InterruptedException ignored) {
                }
            }
        }
    }
}
