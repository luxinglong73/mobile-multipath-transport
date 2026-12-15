package com.neu.acceleration.thread;

import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.HonData;
import com.neu.entities.MappingTable;
import com.neu.entities.HonHdr;
import com.neu.acceleration.Downlink;
import com.neu.acceleration.debug.Output;
import com.neu.utils.HexUtil;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.concurrent.LinkedBlockingQueue;

public class DownlinkSendRunnable implements Runnable{
    //DatagramSocket sendSocket;
    DatagramChannel sendChannel;
    String pathName;
    byte pathNum;
    MappingTable map;

    public DownlinkSendRunnable(MappingTable map) {
        this.map=map;
        this.pathNum=map.getPathNum();
    }

    @Override
    public void run() {

        //循环直到socket连接建立成功
        if (pathNum==HonHdr.PATH_WIFI) {
            pathName="wifi";
            while (sendChannel ==null)
                sendChannel =MyProxySocket.getWifiChannel();
        }
        else {
            pathName="lte";
            while (sendChannel ==null)
                sendChannel =MyProxySocket.getLteChannel();
        }
        if (Output.showThreadMsg)
           System.out.println("running SendThread in " + pathName + " path, Client Socket : " + map.getOrigAddr());

        while (!Thread.currentThread().isInterrupted()){
            //从队列中获取数据
            HonData honData = null;
            try {
                honData = map.getQueue().take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            HonHdr hdr;
            if (honData != null) {
                hdr = honData.getHdr();
                if (hdr.getConnSeq() != map.getLinkMsg().getSession() || map.getConnSeq() != hdr.getConnSeq()) continue;

                if (Output.showPacketDelay){
                    DelayCount.printDelay(DelayCount.getNanoDelay(hdr.getTimeStamp()),DelayCount.Type.downlink);
                }
                //封装自定义头部
                hdr.setTimeStamp(System.nanoTime()); //更新头部的时间戳
                honData.setHdr(hdr);
                byte[] sendData = honData.toByteArray();
                if (Output.showPacketDetail)
                    System.out.println("Downlink_sendData: "+ HexUtil.byteToHex(sendData)); //调试

                ByteBuffer sendBuffer=ByteBuffer.wrap(sendData);
                try {
                    //从映射表项中找到原地址和端口，将数据发送到客户端
                    if (sendChannel.isOpen()){
                        sendChannel.send(sendBuffer, map.getOrigAddr());
                        if (Output.showDownlinkRecvMsg)
                            System.out.println("向客户端发送"+pathName+"包，在端口："+ sendChannel.socket().getLocalPort()+"，数据序号为："+ hdr.getDataSeq());
                    }
                    // Sequence allocation belongs to the shared duplicator, never this sender.
                } catch (IOException e) {
                    e.printStackTrace();
                }

            }

        }
    }


}
