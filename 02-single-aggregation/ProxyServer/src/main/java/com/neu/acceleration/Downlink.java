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
import java.util.concurrent.locks.LockSupport;

public class Downlink {
    static public Downlink instance = null;
    private Thread RecvThread = null;//接收线程1（socket）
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
     * 根据从tun中读到的包的mappedIP查找蜂窝路径，并启动对应的发送线程。
     */
    MappingTable initSend(InetAddress mappedIP){
        MappingTable mappingTable=null;
        downlinkLTEQueue=null;
//        if (listenerThreadList.get(mappedIP)==null) {
//            Thread listenerThread = new Thread(new DownlinkListenerRunnable(mappedIP));
//            listenerThreadList.put(mappedIP,new AtomicInteger(1)); //每一个哈希表项对应一条连接，就有一个AtomicInteger值用于存储双路发送的数据序号
//            listenerThread.start();
//        }

        //下行流量只投递到蜂窝队列
        ArrayList<MappingTable> outputList= MappingTable.getByMappedIP(MappingTable.mapList,mappedIP);
        if (outputList.size()==0)
            return null;

        for (MappingTable map:outputList){
            if (map.getPathNum() == HonHdr.PATH_LTE && map.getConnSeq() == map.getLinkMsg().getSession()) {
                mappingTable=map;
                downlinkLTEQueue = map.getQueue();
                if (!map.getSendThread().isAlive())
                    map.getSendThread().start();
                break;
            }
        }
        return mappingTable;
    }

    static boolean enqueueDownlink(MappingTable map, byte[] packet) {
        if (!Ipv4Packet.valid(packet)) return false;
        synchronized (map.getLinkMsg()) {
            int session = map.getLinkMsg().getSession();
            if (session == 0 || map.getConnSeq() != session || map.getPathNum() != HonHdr.PATH_LTE) return false;
            HonHdr hdr = new HonHdr(PacketAttribute.packetType.DATAPKG, HonHdr.PATH_LTE, 1, 1,
                    map.getLinkMsg().dataSeq.getAndIncrement(), session);
            HonData data = new HonData(hdr, packet);
            if (!map.getQueue().offer(data)) {
                map.getQueue().poll();
                return map.getQueue().offer(data);
            }
            return true;
        }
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
                        if (byteBuffer.position() == 0) {
                            LockSupport.parkNanos(100_000L);
                            continue;
                        }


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
                            if (Output.showKernelDelay && byteBuffer.remaining() >= PacketAttribute.IP_HEADER + PacketAttribute.UDP_HEADER)
                            {
                                byte[] packet=Util.buffer2byte(byteBuffer);
                                int header_len=PacketAttribute.IP_HEADER+PacketAttribute.UDP_HEADER;
                                byte[] data=new byte[packet.length-header_len];

                                Util.byteSpliter(packet,header_len,new byte[header_len],data);
                                ByteBuffer buffer= Util.byte2Byffer(data);
                                if (buffer.remaining()== TestData.length())
                                {
                                    TestData testData=new TestData(buffer);
                                    if (testData.getCRC()==114514){//简单粗暴的校验
                                        long time=testData.getBackTime();
                                        //打印输出
                                        DelayCount.printDelay(DelayCount.getNanoDelay(time),DelayCount.Type.kernel);
                                    }
                                }
                            }

                            if (Output.showPacketDetail){
                                System.out.println("Down_bytebuffer.position: "+ byteBuffer.position()); //调试
                                System.out.println("Down_bytebuffer.limit: "+ byteBuffer.limit()); //调试
                                System.out.println("Down_bytebuffer.capacity: "+ byteBuffer.capacity()); //调试
                            System.out.println("接收到服务端数据包,Downlink_tun:"+ HexUtil.byteToHex(Util.buffer2byte(byteBuffer)));
                            }

                            byte[] msg = Util.buffer2byte(byteBuffer);
                            //初始化下行链路的发送线程
                            InetAddress mappedIP = extractDstIP(msg);
                            if (mappedIP == null) continue;

                            MappingTable map = initSend(mappedIP);
                            if (map!=null) {
                                enqueueDownlink(map, msg);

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

    static InetAddress extractDstIP(byte[] packet) throws java.net.UnknownHostException {
        if (!Ipv4Packet.valid(packet))
            return null;
        return InetAddress.getByAddress(new byte[]{packet[16], packet[17], packet[18], packet[19]});
    }
}
