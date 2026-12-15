package com.neu.utils;

import com.neu.acceleration.thread.DownlinkSendRunnable;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.LinkMsg;
import com.neu.entities.node.Client;
import com.neu.entities.MappingTable;
import com.neu.entities.node.ProxyServer;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.concurrent.LinkedBlockingQueue;

public class QueueUtil {

    //创建映射表
    public static ArrayList<MappingTable> CreateDefinedMapList() throws UnknownHostException {
        LinkedBlockingQueue<HonData> downlinkWiFiQueue = CreateQueue();
        LinkedBlockingQueue<HonData> downlinkLTEQueue = CreateQueue();

        InetSocketAddress origAddr=new InetSocketAddress(Client.getClientIP(),Client.getWifiPort());
        InetSocketAddress mappedAddr1=ProxyServer.getProxyIdleAddr1();
        InetAddress mappedIP1=InetAddress.getByName("10.0.0.2");
        InetAddress mappedIP2=InetAddress.getByName("10.0.0.3");
        LinkMsg linkMsg=new LinkMsg();
        MappingTable map1=new MappingTable(1001, (byte) HonHdr.PATH_WIFI, origAddr, mappedIP1,downlinkWiFiQueue,linkMsg);
        MappingTable map2=new MappingTable(1001, (byte) HonHdr.PATH_LTE,origAddr, mappedIP2,downlinkLTEQueue,linkMsg);
        ArrayList<MappingTable> mapList=new ArrayList<>();
        mapList.add(map1);
        mapList.add(map2);
        return mapList;
    }

    //创建队列数组
    public static ArrayList<LinkedBlockingQueue<HonData> > CreateQueueList(LinkedBlockingQueue<HonData> uplinkQueue, LinkedBlockingQueue<HonData> downlinkQueue){
        ArrayList<LinkedBlockingQueue<HonData> > queueArrayList =new ArrayList<>();
        queueArrayList.add(uplinkQueue);
        queueArrayList.add(downlinkQueue);
        return queueArrayList;
    }


    //创建队列
    public static LinkedBlockingQueue<HonData>  CreateQueue(){
        return new LinkedBlockingQueue<>();
    }

}
