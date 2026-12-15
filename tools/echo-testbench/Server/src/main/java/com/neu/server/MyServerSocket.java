package com.neu.server;

import com.neu.entities.PacketAttribute;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;

import java.io.IOException;
import java.net.*;
import java.util.concurrent.PriorityBlockingQueue;


class MyServerSocket {

    private Thread wifiReceThread = null;//1、接收client1发来的探测包和数据包（socket1）
    private Thread wifiSendDataFor2Thread = null;//5、向client2发送数据包（socket2）
    private Thread wifiReceStandinThread = null;//3、接收client2发来的探测包（socket2）
    private Thread wifiSendStandinFor1Thread = null;//4、向client1发送探测包（socket1）

    private Thread lteReceThread = null;//1、接收client1发来的探测包和数据包（socket1）
    private Thread lteSendDataFor2Thread = null;//5、向client2发送探测包（socket2）
    private Thread lteReceStandinThread = null;//3、接收client2发来的探测包（socket2）
    private Thread lteSendStandinFor1Thread = null;//4、向client1发送探测包（socket1）

    public PriorityBlockingQueue<HonData> dataQueue = new PriorityBlockingQueue<>();
    public PriorityBlockingQueue<HonHdr> sendStandQueue = new PriorityBlockingQueue<>();

    public PriorityBlockingQueue<HonData> LtedataQueue = new PriorityBlockingQueue<>();
    public PriorityBlockingQueue<HonHdr> sendLteStandQueue = new PriorityBlockingQueue<>();

    InetAddress srcIP11 = null;
    int srcPort11 = 0;
    InetAddress srcIP12 = null;
    int srcPort12 = 0;
    InetAddress srcIP21 = null;
    int srcPort21 = 0;
    InetAddress srcIP22 = null;
    int srcPort22 = 0;
    public int recePort1 = 19991;
    public int sendPort1 = 19997;
    public DatagramSocket wifiReceSocket;
    public DatagramSocket wifiSendSocket;
    public DatagramSocket lteReceSocket;
    public DatagramSocket lteSendSocket;

    public InetAddress getWifiIp(){
        try {
            return InetAddress.getByName(System.getProperty("server.wifi.host", "127.0.0.1"));
        } catch (UnknownHostException e) {
            e.printStackTrace();
        }
        return null;
    }
    public InetAddress getLteIp(){
        try {
            return InetAddress.getByName(System.getProperty("server.lte.host", "::1"));
        } catch (UnknownHostException e) {
            e.printStackTrace();
        }
        return null;
    }

    public void init() {
        try {
            lteReceSocket = new DatagramSocket(18881);
            wifiReceSocket = new DatagramSocket(18885);
            lteSendSocket = new DatagramSocket(18882);
            wifiSendSocket = new DatagramSocket(18886);

            wifiReceThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true){
                        byte[] data = new byte[534];
                        DatagramPacket packet = new DatagramPacket(data, data.length);
                        try {
                            wifiReceSocket.receive(packet);
                            if (srcIP12 == null) {
                                srcIP12 = packet.getAddress();
                                srcPort12 = packet.getPort();
                            }
                            byte[] msg = packet.getData();
                            HonHdr hdr = new HonHdr(msg);
                            System.out.println("接收到客户端wifi包,在端口："+wifiReceSocket.getLocalPort()+"，数据序号为："+hdr.getDataSeq());
                            dataQueue.put(new HonData(hdr, msg));
                        } catch (IOException e) {
                            e.printStackTrace();
                        }
                    }
                }
            });

            //TODO 向client2发送数据包
            wifiSendDataFor2Thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true){
                        HonData splbData = dataQueue.poll();
                        if (splbData != null){
                            byte[] data = splbData.getData();
                            DatagramPacket sendData = new DatagramPacket(data, data.length,getWifiIp(),19996);
                            try {
                                wifiSendSocket.send(sendData);
                                System.out.println("向服务端发送wifi包，在端口："+wifiSendSocket.getLocalPort()+"，数据序号为："+ splbData.getHdr().getDataSeq());
                            } catch (IOException e) {
                                e.printStackTrace();
                            }
                        }
                    }
                }
            });

            //TODO 接收来自client2的探测包
            wifiReceStandinThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true){
                        byte[] bytes = new byte[534];
                        DatagramPacket receStandin = new DatagramPacket(bytes, bytes.length);
                        try {
                            wifiSendSocket.receive(receStandin);
                            System.out.println("接收到服务端wifi包");
                            byte[] msg = receStandin.getData();
                            HonHdr hdr = new HonHdr(msg);
                            sendStandQueue.put(hdr);
                        } catch (IOException e) {
                            e.printStackTrace();
                        }
                    }
                }
            });

            //TODO 向client1发送探测包
            wifiSendStandinFor1Thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true){
                        if (sendStandQueue != null){
                            HonHdr hdr = sendStandQueue.poll();
                            if (hdr != null){
                                byte[] splbhdr = hdr.toByteArray();
                                DatagramPacket sendStandinFor1 = new DatagramPacket(splbhdr,splbhdr.length,srcIP12,srcPort12);
                                try {
                                    wifiReceSocket.send(sendStandinFor1);
                                    System.out.println("向客户端发送wifi探测包");
                                } catch (IOException e) {
                                    e.printStackTrace();
                                }
                            }
                        }
                    }

                }
            });

            //lte
            lteReceThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true){
                        byte[] data = new byte[534];
                        DatagramPacket packet = new DatagramPacket(data, data.length);
                        try {
                            lteReceSocket.receive(packet);
                            if (srcIP22 == null) {
                                srcIP22 = packet.getAddress();
                                srcPort22 = packet.getPort();
                            }
                            byte[] msg = packet.getData();
                            HonHdr hdr = new HonHdr(msg);
                            System.out.println("接收到客户端lte包,在端口："+lteReceSocket.getLocalPort()+"，数据序号为："+hdr.getDataSeq());
                            LtedataQueue.put(new HonData(hdr, msg));

                        } catch (IOException e) {
                            e.printStackTrace();
                        }
                    }

                }
            });

            //TODO 向client2发送数据包
            lteSendDataFor2Thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true){
                        HonData splbData = LtedataQueue.poll();
                        if (splbData != null){
                            byte[] data = splbData.getData();
                            DatagramPacket sendData = new DatagramPacket(data, data.length,srcIP21,srcPort21);
                            try {
                                lteSendSocket.send(sendData);
                                System.out.println("向服务端发送lte包，在端口："+lteSendSocket.getLocalPort()+"，数据序号为："+ splbData.getHdr().getDataSeq());
                            } catch (IOException e) {
                                e.printStackTrace();
                            }
                        }
                    }
                }
            });

            //TODO 接收来自client2的探测包
            lteReceStandinThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true){
                        byte[] bytes = new byte[534];
                        DatagramPacket receStandin = new DatagramPacket(bytes, bytes.length);
                        try {
                            lteSendSocket.receive(receStandin);
                            //System.out.println("接收到服务端lte包");
                            byte[] msg = receStandin.getData();
                            HonHdr hdr = new HonHdr(msg);
                            if(hdr.getType()== PacketAttribute.packetType.ACKPKG   ){
                                if (srcIP21 == null) { //获取服务端的IP和端口
                                    srcIP21 = receStandin.getAddress();
                                    srcPort21 = receStandin.getPort();
                                    System.out.println("已收到服务端IP和端口,IP:"+srcIP21 +",端口:"+srcPort21);

                                }
                            }
                            else{
                                System.out.println("接收到服务端lte包,在端口:"+lteSendSocket.getLocalPort());
                                sendLteStandQueue.put(hdr);//正常的回传探测包放入队列
                            }
                        } catch (IOException e) {
                            e.printStackTrace();
                        }
                    }
                }
            });

            //TODO 向client1发送探测包
            lteSendStandinFor1Thread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true){
                        HonHdr hdr = sendLteStandQueue.poll();
                        if (hdr != null){
                            byte[] splbhdr = hdr.toByteArray();
                            DatagramPacket sendStandinFor1 = new DatagramPacket(splbhdr,splbhdr.length,srcIP22,srcPort22);
                            try {
                                lteReceSocket.send(sendStandinFor1);
                                System.out.println("向客户端发送lte探测包");
                            } catch (IOException e) {
                                e.printStackTrace();
                            }
                        }
                    }
                }
            });


        } catch (SocketException e) {
            e.printStackTrace();
        }
    }

    public void run() {
        this.init();
        this.wifiReceThread.start();
        this.wifiSendDataFor2Thread.start();
        this.wifiReceStandinThread.start();
        this.wifiSendStandinFor1Thread.start();
        this.lteReceThread.start();
        this.lteSendDataFor2Thread.start();
        this.lteReceStandinThread.start();
        this.lteSendStandinFor1Thread.start();
    }
}