package com.neu.acceleration.thread;

import com.neu.acceleration.Downlink;
import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.*;
import com.neu.entities.node.ProxyServer;
import com.neu.acceleration.Uplink;
import com.neu.acceleration.debug.Output;
import com.neu.utils.HexUtil;
import com.neu.utils.Util;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.SocketAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.ArrayList;

public class UplinkRecvRunnable implements Runnable{
    DatagramChannel recvChannel;
    String pathName;
    Uplink uplink;
    double totalTime=0;
    long time_uplinkRecv=0;

    ByteBuffer byteBuffer = ByteBuffer.allocate(PacketAttribute.BUF_LENGTH); //构建一个buffer用来接收数据
    SocketAddress socketAddress=null; //收到数据包的源地址

    public UplinkRecvRunnable(byte pathNum, DatagramChannel channel) {
        this.recvChannel = channel;
        this.pathName = pathNum == HonHdr.PATH_WIFI ? "wifi" : "lte";
    }


    public UplinkRecvRunnable(byte pathNum) {
        if (pathNum==HonHdr.PATH_WIFI)
        {
            this.recvChannel =MyProxySocket.getWifiChannel();
            pathName="wifi";
        }
        else
        {
            this.recvChannel =MyProxySocket.getLteChannel();
            pathName="lte";
        }
    }


    @Override
    public void run() {
        if (Output.showThreadMsg)
            System.out.println("running " + pathName + " recvThread in Port:" + recvChannel.socket().getLocalPort());
        while (!Thread.currentThread().isInterrupted()) {
            //重置缓冲区
            byteBuffer.clear();
            try {
                socketAddress = recvChannel.receive(byteBuffer);
                byteBuffer.flip();
                if (byteBuffer.remaining() < 26) continue;

                //分解时延
                if (Output.showPacketDelay){
                    time_uplinkRecv=System.nanoTime();
//                System.out.println("UPLINK_RECV,TIME:"+DelayTest.time_uplinkRecv);
                }
                //调试
                if (Output.showPacketDetail)
                    System.out.println("Uplink_" + pathName + "- msg:" + HexUtil.byteToHex(Util.buffer2byte(byteBuffer)));

                HonData honData=new HonData(Util.buffer2byte(byteBuffer));

                if (honData.getHdr().getType() == null) continue;
                byte expected = pathName.equals("wifi") ? HonHdr.PATH_WIFI : HonHdr.PATH_LTE;
                if (honData.getHdr().getPathNum() != expected) continue;
                switch (honData.getHdr().getType()){
                    case LINK:
                        //若收到的是LINK包，
                        handleLink(honData);
                        break;
                    case RELINK:
                        //若收到的是代理的请求连接包，
                        handleRequestLink(honData);
                        break;
                    case DATAPKG:
                    case RETRANS:
                        MappingTable map;
                        synchronized (MappingTable.class) {
                            if (!MappingTable.acceptsSession(honData)) continue;
                            map = MappingTable.update(byteBuffer, socketAddress);
                        }
                        //ipv6包或其他异常的包直接转发
                        if(map==null){
                            //重新计算校验和（eBPF测试）
                            Util.calculateTcpChecksum(honData.getData());
//                            System.out.println("map nullpointer,Maybe IPV6 packet or Mapped Error: "+HexUtil.byteToHex(Util.buffer2byte(byteBuffer)));
                            ProxyServer.getTun().write(Util.byte2Byffer(honData.getData()));
                            break;
                        }
                        //检查该包的映射地址是否已被记录在哈希表上
                        checkLink(map);
                        switch (honData.getHdr().getType()){
                            case FIN:
                                //若收到的是结束包
                                handleFin(map);
                                break;
                            case RETRANS:
                            case DATAPKG:
                                //若收到的是数据包
                                handleData(honData,map);
                        }
                }

            } catch (IOException | RuntimeException e) {
                if (!recvChannel.isOpen()) break;
                System.err.println(pathName + " packet rejected: " + e);
            }
        }
    }

    void handleData(HonData honData,MappingTable map){
        synchronized (map.getLinkMsg()) {
        if (honData.getHdr().getConnSeq() != map.getLinkMsg().getSession()) return;
        try {

            // Deduplication is session-scoped; delayed copies must never reset it.
            map.getLinkMsg().time_receive=System.currentTimeMillis(); //更新收到数据的时间

            //判断收到的包的序号
            if (!isRepeat(honData,map)) {
                map.getLinkMsg().dataCount.getAndIncrement();
                map.getLinkMsg().time_accpeted=System.currentTimeMillis(); //更新接收(去重)数据的时间
                //处理ACK
                handleAck(honData,map,true);
                if (map.getLinkMsg().startTime == 0) {
                    map.getLinkMsg().startTime=honData.getHdr().getTimeStamp();
                }
                if(Output.showPacketDetail)
                    System.out.println("Uplink_realData: "+ HexUtil.byteToHex(honData.getData())); //调试


                //重新计算校验和（eBPF测试）
//                Util.calculateTcpChecksum(honData.getData());
                //将上行数据直接写进tun端口
                ByteBuffer writeBuffer = Util.byte2Byffer(honData.getData());
                if (Output.showPacketDetail){
                    System.out.println("Uplink_tun: "+ HexUtil.byteToHex(Util.buffer2byte(writeBuffer))); //调试
                    System.out.println("Up_writeBuffer.position: "+ writeBuffer.position()); //调试
                    System.out.println("Up_writeBuffer.limit: "+ writeBuffer.limit()); //调试
                    System.out.println("Up_writeBuffer.capacity: "+ writeBuffer.capacity()); //调试
                }
                //写入TUN
                ProxyServer.getTun().write(writeBuffer);

                if (Output.showPacketDelay){
                    //分解时延
                    DelayCount.printDelay(DelayCount.getNanoDelay(time_uplinkRecv),DelayCount.Type.uplink);
                }

                totalTime = (System.nanoTime() - map.getLinkMsg().startTime)/1e6;
                if (Output.showUplinkSendMsg)
                    System.out.println("收到" + pathName + "包，该包的数据序号为" + honData.getHdr().getDataSeq() + ",收到的数据包总数为："
                            + map.getLinkMsg().dataCount + ",总耗时为：" + totalTime);

            }
            else {
                //处理ACK
                handleAck(honData,map,false);
                int seq=honData.getHdr().getDataSeq();
//                System.out.println("DataSeq:"+seq+", pathNum:   "+honData.getHdr().getPathNum() + ",Denied! ,"+
//                        " ,receeNum+1:"+map.getLinkMsg().receeNum[seq+1]+" ,receeNum+2:"+map.getLinkMsg().receeNum[seq+2]+
//                        " ,receeNum+3:"+map.getLinkMsg().receeNum[seq+3]+" ,receeNum+4:"+map.getLinkMsg().receeNum[seq+4]+
//                        " ,receeNum:"+ map.getLinkMsg().toString() );
            }

        }catch (IOException e) {
            throw new RuntimeException(e);
        }
        }
    }




    void handleLink(HonData honData){
        MappingTable map = MappingTable.link(new String(honData.getData()), honData.getHdr(),
                (java.net.InetSocketAddress) socketAddress);
        if (map == null) return;
        byte[] reply = new HonData(honData.getHdr(), map.getMappedIP().getAddress()).toByteArray();
        try { recvChannel.send(ByteBuffer.wrap(reply), map.getOrigAddr()); }
        catch (IOException e) { throw new RuntimeException(e); }
    }

    void handleRequestLink(HonData honData){
        synchronized (MappingTable.class) {
        String connID= new String(honData.getData());
        if (!MappingTable.isCurrentId(connID, honData.getHdr().getConnSeq())) return;
        String addr="10.0.0."+honData.getHdr().getDataSeq(); //映射地址的最后一位放在了dataSeq里
        try {
            MappingTable.addrMap.put(connID,InetAddress.getByName(addr));
            System.out.println("更新哈希表，映射表项为："+MappingTable.addrMap.entrySet());
        } catch (UnknownHostException e) {
            throw new RuntimeException(e);
        }
        }
    }

    void handleFin(MappingTable map){
        //收到的数据包总数
        totalTime = (System.nanoTime() - map.getLinkMsg().startTime)/1e6;
        System.out.println("收到" + pathName + "的Fin包，收到的数据包总数为：" + map.getLinkMsg().dataCount + ",总耗时为：" + totalTime);
    }

    void handleNak(HonData honData,MappingTable map){//重置接收数组
        if (honData.getHdr().getType()== PacketAttribute.packetType.NAKPKG)
            map.getLinkMsg().refreshRcvNum();
    }

    void handleAck(HonData honData,MappingTable map,boolean isDual){
        try {
            //每秒回传一个ACK包
            if (honData.getHdr().getTimeStamp()- map.getAckTime()>3e8){
                map.setAckTime(honData.getHdr().getTimeStamp()); //更新该路径的回传时间(以客户端发送的时间戳为准)

                HonHdr ackHdr = new HonHdr(honData.getHdr().toByteArray());
                ackHdr.setType(PacketAttribute.packetType.ACKPKG); //表明该包为ACK包
                if (isDual){
                    ackHdr.setPathNum(HonHdr.PATH_DUAL); //表明该包同时是双路传输的ACK包
                }
                //将代理到游戏服务器的延迟delay作为数据部分回传
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                DataOutputStream dos = new DataOutputStream(baos);

                dos.writeFloat(map.getLinkMsg().delay);

                byte[] sendData = baos.toByteArray();

                ByteBuffer ackBuffer=ByteBuffer.wrap(new HonData(ackHdr,sendData).toByteArray());
                recvChannel.send(ackBuffer,map.getOrigAddr());
                if (Output.showUplinkSendMsg)
                    System.out.println("回传"+pathName+"的ACK包,数据序号为："+honData.getHdr().getDataSeq());
            }
        } catch (IOException e) {
            System.err.println(pathName + " ACK failed: " + e);
        }
    }

    void checkLink(MappingTable map){
        InetAddress mappedIP=map.getMappedIP();
        if(MappingTable.isMappedIP(mappedIP)){
            int number= Integer.parseInt(mappedIP.getHostAddress().split("\\.")[3]);  //获得地址10.0.0.x中的数字x
            if(number>=MappingTable.addrPool.length){ //数组越界
                return;
            }
            //若地址没有被记录在代理的 已分配映射地址表 中
            if (!MappingTable.addrPool[number]){
                System.out.println("发现未被记录的映射地址： 10.0.0."+number);
                MappingTable.addrPool[number]=true;
                HonHdr hdr=new HonHdr(PacketAttribute.packetType.RELINK, map.getPathNum(), 1, 1, number,map.getLinkMsg().getSession());
                HonData sendData=new HonData(hdr,new byte[5]);
                ByteBuffer sendBuffer=ByteBuffer.wrap(sendData.toByteArray());
                try {
                    recvChannel.send(sendBuffer,map.getOrigAddr());
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            }
        }
    }
    boolean isRepeat(HonData honData,MappingTable map){
        return map.getLinkMsg().markReceived(honData.getHdr().getDataSeq());
    }
}
