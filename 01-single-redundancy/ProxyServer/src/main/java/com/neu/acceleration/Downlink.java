/**
 * 1.从tun读取数据包
 * 2.根据收到数据包的映射ip，分配一个线程专门用于初始化发送线程
 * 3.遍历映射表，找到对应的队列并将数据包放入
 * 4.发送线程从对应的队列中取出数据包，发往客户端
 */


package com.neu.acceleration;

import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.*;
import com.neu.entities.HonHdr;
import com.neu.entities.node.ProxyServer;
import com.neu.acceleration.debug.Output;
import com.neu.acceleration.thread.DownlinkListenerRunnable;
import com.neu.utils.HexUtil;
import com.neu.utils.Util;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.BufferOverflowException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

public class Downlink {
    static public Downlink instance = null;
    private Thread RecvThread = null;//接收线程1（socket）
    LinkedBlockingQueue<HonData> downlinkWiFiQueue =null;  //下行WIFI数据队列
    LinkedBlockingQueue<HonData> downlinkLTEQueue =null;  //下行LTE数据队列
    public HashMap<InetAddress, AtomicInteger> listenerThreadList=new HashMap<>();
    public long time_tunRead=0; //记录数据从tun中读取的时间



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



    /**
     * 根据每一个从tun中读到的包的mappedIP，分配一个listenerThread线程
     * listenerThread会循环检查映射表，找到mappedIP对应的表项并初始一个SendThread用于发送数据
     * 当某一条连接一直只有一路能通时，该连接对应的listenerThread会一直监听映射表直到另一路跑通
     */
    MappingTable initSend(InetAddress mappedIP){
        MappingTable mappingTable=null;
        downlinkLTEQueue=null;
        downlinkWiFiQueue=null;
//        if (listenerThreadList.get(mappedIP)==null) {
//            Thread listenerThread = new Thread(new DownlinkListenerRunnable(mappedIP));
//            listenerThreadList.put(mappedIP,new AtomicInteger(1)); //每一个哈希表项对应一条连接，就有一个AtomicInteger值用于存储双路发送的数据序号
//            listenerThread.start();
//        }

        //确定把数据包放入哪个队列
        ArrayList<MappingTable> outputList= MappingTable.getByMappedIP(MappingTable.mapList,mappedIP);
        if (outputList.size()==0)
            return null;

        for (MappingTable map:outputList){
            if (map.getConnSeq() != map.getLinkMsg().getSession()) continue;
            mappingTable=map;
            if (map.getPathNum() == HonHdr.PATH_LTE) //若映射表项为lte一路
                downlinkLTEQueue = map.getQueue();
            else
                downlinkWiFiQueue = map.getQueue();
            if (!map.getSendThread().isAlive())
                map.getSendThread().start();
        }
        return mappingTable;
    }





    public void run() {
        //生成预定义好的映射表
        //MappingTable.setMapList(QueueUtils.CreateDefinedMapList());

        //TODO 通过读取tun接收从服务器端发来的数据包，放入相应的队列供SendThread发送
        RecvThread = new Thread(new Runnable() {
            @Override
            public void run() {
                if (Output.showThreadMsg)
                    System.out.println("running downlinkRecvThread !");
                ByteBuffer byteBuffer = ByteBuffer.allocate(1600);
                while (!Thread.currentThread().isInterrupted()){
                    try {
                        //从tun里读包
                        byteBuffer.clear();
                        ProxyServer.getTun().read(byteBuffer);
                        if (pauseIfEmpty(byteBuffer)) continue;


                        if(Output.showPacketDelay){
                            //分解时延
                            time_tunRead=System.nanoTime();
//                        System.out.println("TUN_READ,TIME:"+DelayTest.time_tunRead);
                        }


                        //非阻塞式读tun，如果读到空值就跳过本次循环
                        if (byteBuffer.position()!=0)
                        {
                            byteBuffer.flip();

                            //时延分解测试
                            if (Output.showKernelDelay)
                            {
                                TestData testData = readKernelTestData(Util.buffer2byte(byteBuffer));
                                if (testData != null)
                                    DelayCount.printDelay(DelayCount.getNanoDelay(testData.getBackTime()),DelayCount.Type.kernel);
                            }

                            if (Output.showPacketDetail){
                                System.out.println("Down_bytebuffer.position: "+ byteBuffer.position()); //调试
                                System.out.println("Down_bytebuffer.limit: "+ byteBuffer.limit()); //调试
                                System.out.println("Down_bytebuffer.capacity: "+ byteBuffer.capacity()); //调试
                            System.out.println("接收到服务端数据包,Downlink_tun:"+ HexUtil.byteToHex(Util.buffer2byte(byteBuffer)));
                            }

                            byte[] msg = Util.buffer2byte(byteBuffer);
                            //初始化下行链路的发送线程
                            InetAddress mappedIP=Ipv4Packet.address(msg,16);
                            if (mappedIP == null) continue;

                            MappingTable map = initSend(mappedIP);
                            if (map!=null) {
                                synchronized (map.getLinkMsg()) {
                                if (map.getConnSeq() != map.getLinkMsg().getSession()) continue;


                                enqueueRedundant(map.getLinkMsg(), msg, downlinkWiFiQueue, downlinkLTEQueue);

                                }
                            }

                        }

                    } catch (IOException e) {
                        e.printStackTrace();
                    }
                }
            }


        });
        RecvThread.start();
    }

    static void enqueueRedundant(LinkMsg state, byte[] payload,
            LinkedBlockingQueue<HonData> wifi, LinkedBlockingQueue<HonData> lte) {
        synchronized (state) {
            int seq = state.dataSeq.getAndIncrement();
            int session = state.getSession();
            if (wifi != null) enqueueCopy(wifi, new HonData(new HonHdr(
                    PacketAttribute.packetType.DATAPKG, HonHdr.PATH_WIFI, 1, 1, seq, session), payload));
            if (lte != null) enqueueCopy(lte, new HonData(new HonHdr(
                    PacketAttribute.packetType.DATAPKG, HonHdr.PATH_LTE, 1, 1, seq, session), payload));
        }
    }

    static TestData readKernelTestData(byte[] packet) {
        // TUN carries all IP traffic; only unfragmented IPv4/UDP test packets have this payload.
        if (packet.length < 20 || (packet[0] & 0xf0) != 0x40) return null;
        int ipHeaderLength = (packet[0] & 0x0f) * 4;
        int totalLength = ((packet[2] & 0xff) << 8) | (packet[3] & 0xff);
        if (ipHeaderLength < 20 || totalLength < ipHeaderLength + 8
                || totalLength > packet.length || packet[9] != 17
                || (packet[6] & 0x3f) != 0 || packet[7] != 0) return null;
        int udpLength = ((packet[ipHeaderLength + 4] & 0xff) << 8)
                | (packet[ipHeaderLength + 5] & 0xff);
        if (udpLength != 8 + TestData.length() || ipHeaderLength + udpLength != totalLength)
            return null;
        TestData data = new TestData(ByteBuffer.wrap(packet, ipHeaderLength + 8, TestData.length()));
        return data.getCRC() == 114514 ? data : null;
    }

    static boolean pauseIfEmpty(ByteBuffer buffer) {
        if (buffer.position() != 0) return false;
        // The existing JNI TUN is nonblocking; avoid a full-core empty-read loop.
        java.util.concurrent.locks.LockSupport.parkNanos(1000000L);
        return true;
    }

    static void enqueueCopy(LinkedBlockingQueue<HonData> queue, HonData data) {
        if (!queue.offer(data)) {
            queue.poll();
            queue.offer(data);
        }
    }

}
