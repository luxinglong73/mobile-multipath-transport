package com.neu.server;
import com.neu.entities.PacketAttribute;
import com.neu.entities.HonHdr;
import com.neu.entities.node.ProxyServer;
import com.neu.entities.node.Server;

import java.io.IOException;
import java.net.*;

public class ServerSend {
    private Thread SendThread = null;//向代理服务器发送数据包（socket）
    public DatagramSocket SendSocket;
    InetAddress srcIP = null; //源IP地址


    public void init() {
        try {
            SendSocket = new DatagramSocket(Server.getProxyUDPAddr().getPort());

            //TODO 向代理服务器发送数据包
            SendThread = new Thread(new Runnable() {
                @Override
                public void run() {

                    //填充数据
                    byte[] realData = new byte[512];
                    for (int i = 0; i < realData.length; i++) {
                        realData[i] = 1;
                    }
                    //填充头部
                    HonHdr hdr = new HonHdr(PacketAttribute.packetType.DATAPKG, (byte) 0, 1, 1, 1,0);

                    try {
                        while (!Thread.currentThread().isInterrupted()) {
                            //设置时间戳
//                            hdr.setTimeStamp(System.currentTimeMillis());
                            //封装Hon头部
//                            byte[] sendData = Utils.byteMerger(hdr.toByteArray(), realData);
                            //向代理服务器发送数据
                            DatagramPacket sendPacket = new DatagramPacket(realData, realData.length, ProxyServer.getProxyWifiAddr());
                            SendSocket.send(sendPacket);
                            System.out.println("发送数据包，源端口："+Server.getProxyUDPAddr().getPort() +",目的端口:"+ProxyServer.getProxyWifiAddr().getPort());

                            hdr.setDataSeq(hdr.getDataSeq()+1);
                            if (hdr.getDataSeq() == PacketAttribute.TOTAL_PACKET) {
                                hdr.setType(PacketAttribute.packetType.FIN);
                            }
                            if (hdr.getDataSeq() >= PacketAttribute.TOTAL_PACKET + 20) {
                                System.out.println("中断数据包发送========================================================");
                                System.out.println("中断数据包发送========================================================");
                                System.out.println("中断数据包发送========================================================");
                                Thread.currentThread().interrupt();
                            }
                        }
                    } catch (IOException e) {
                        e.printStackTrace();
                    }
                }
            });

        } catch (SocketException e) {
            e.printStackTrace();
        }
    }






        public void run() {
        this.init();
        SendThread.start();
    }

}
