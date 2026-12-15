package com.neu.tun;

import com.neu.utils.Util;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;

public class Server {

    // 之前测试用遗留下来的类，暂时没有用到
    public static void serverMain() throws IOException {

        // 第一部分
        // 创建tunnel的过程
        DatagramChannel tunnel = DatagramChannel.open();
        tunnel.socket().bind(new InetSocketAddress(8000));
        ByteBuffer buffer = ByteBuffer.allocate(1600);
        String secret;
        SocketAddress socketAddress;
        do {
            buffer.clear();
            socketAddress = tunnel.receive(buffer);
            int length = buffer.position();
            buffer.flip();
            secret = new String(Util.buffer2byte(buffer),1,length-1);
        }while(buffer.get(0)!=0||!secret.equals("test"));
        tunnel.connect(socketAddress);
        // tunnel创建结束


        // 第二部分
        // parameters的数据
        // m,1400 a,10.0.0.2,32 d,8.8.8.8 r,0.0.0.0,0
        buffer.clear();
        buffer.put((byte)0).put(("m,1400 a,10.0.0.2,32 d,8.8.8.8 r,0.0.0.0,0").getBytes()).flip();
        for(int i=0;i<3;i++) {
            tunnel.write(buffer);
        }
        buffer.clear();



        // 第三部分
        // 创建设备
        // open设备
        // while循环
        // 其中tunnel就是你splb的收发包socket
        // tun0.read()和tun0.write()就是向tun里读写数据

        TunDevice tun0 = new TunDevice("tun0");
        ByteBuffer packet = ByteBuffer.allocate(1600);
        tun0.open();
        packet.clear();
        while (true) {
            tun0.read(packet);
            packet.flip();
            tunnel.write(packet);
            packet.clear();


            tunnel.read(packet);
            packet.flip();
            tun0.write(packet);
            packet.clear();

            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }



        // 下面这些你可以删了，我这边要暂时留一下

//        int timer = 0;
//        while(true) {
//            boolean idle = true;
//            int length = tun0.read(packet);
//            if (length > 0) {
//                packet.flip();
////                System.out.println("tun0 read packet: " + toHexString(packet.array()));
//                tunnel.write(packet);
//                idle = false;
//            }
//            packet.clear();
//            if (timer < 1) {
//                timer = 1;
//            }
//
//
//
//            tunnel.read(packet);
//            length = packet.position();
//            if (length == 0) {
////                System.out.println("tunnel.read() length = 0");
////                break;
//            }
//            if (length > 0) {
//                packet.flip();
////                System.out.println("tun0 write packet: " + toHexString(packet.array()));
//                tun0.write(packet);
//                idle = false;
//                if (timer > 0) {
//                    timer = 0;
//                }
//            }
//            packet.clear();
//
//            try {
//                Thread.sleep(50);
//            } catch (InterruptedException e) {
//                throw new RuntimeException(e);
//            }
//        }


//        packet.clear();
//        while (true) {
//            tun0.read(packet);
//            packet.flip();
////            System.out.println("tun0 read: " + toHexString(packet.array()));
//            tunnel.write(packet);
//            packet.clear();
//
//
//
//            tunnel.read(packet);
//            packet.flip();
////            System.out.println("tun0 write: " + toHexString(packet.array()));
//            tun0.write(packet);
//            packet.clear();
//
//            try {
//                Thread.sleep(10);
//            } catch (InterruptedException e) {
//                throw new RuntimeException(e);
//            }
//        }


//
//            if(idle) {
//                try {
//                    Thread.sleep(20);
//                } catch (InterruptedException e) {
//                    throw new RuntimeException(e);
//                }
//                timer += (timer>0) ? 100:-100;
//                if(timer<-16000) {
//                    packet.put((byte) 0);
//                    for(int i=0;i<3;i++) {
//                        packet.limit(1);
//                        tunnel.write(packet);
//                        packet.clear();
//                    }
//                }
    }
}
