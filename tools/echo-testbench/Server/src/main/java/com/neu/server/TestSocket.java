package com.neu.server;

import com.neu.entities.HonData;
import com.neu.entities.TestData;
import com.neu.entities.node.Server;
import com.neu.server.debug.DelayCount;
import com.neu.utils.Util;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.TimeUnit;

public class TestSocket {

    private Thread RecvThread = null;//向代理服务器发送数据包（socket）
    private Thread SendThread = null;//向代理服务器发送数据包（socket）
    LinkedBlockingDeque<TestData> queue=new LinkedBlockingDeque<>();
    ServerSocket serverSocket=null;
    Socket socket=null;
    DatagramChannel channel=null;
    boolean isUDP=true;
    InetSocketAddress serverAddr;
    SocketAddress desAddr=null;

//    //静态变量记录一个线程池对象
//    private static ExecutorService pool = new ThreadPoolExecutor(3,5,6,
//            TimeUnit.SECONDS,new ArrayBlockingQueue<>(2),
//            Executors.defaultThreadFactory(),new ThreadPoolExecutor.AbortPolicy());

    public void init() throws IOException {

//        //每接收到一个客户端的socket管道，交给一个独立的子线程
//        try(ServerSocket serverSocket = new ServerSocket(Server.getServerPort())) {
//            while (true){
//                //2.每接收到一个客户端的socket管道，交给一个独立的子线程
//                Socket socket = serverSocket.accept();
//                System.out.println(socket.getRemoteSocketAddress() + "上线");
//                //任务对象负责读取消息
//                Runnable target = new DownlinkSendRunnable(socket);
//            }
//        } catch (IOException e) {
//            throw new RuntimeException(e);
//        }

        System.out.println("running serverSocket 。。。");

        if (isUDP)
            runUDP();
        else
            runTCP();
        RecvThread.start();
    }

    public void runUDP() throws IOException {
        serverAddr =Server.getProxyUDPAddr();
        //默认只有一个客户端连接
        channel=DatagramChannel.open();
        channel.socket().bind(serverAddr);

        RecvThread = new Thread(() -> {
            System.out.println("running receive in Port:"+channel.socket().getLocalPort());
            try {
            ByteBuffer byteBuffer=ByteBuffer.allocate(100);
            while (!Thread.currentThread().isInterrupted()) {
                byteBuffer.clear();
                if (desAddr==null){
                    desAddr=channel.receive(byteBuffer);
                    SendThread.start();
                }
                else
                    channel.receive(byteBuffer);
                byteBuffer.flip();
//                long time=byteBuffer.getLong();
                TestData testData=new TestData(byteBuffer);
//                long time=testData.getSendTime();
//                System.out.println("收到客户端信息：" + time);
//                double delay=(System.nanoTime()-time)/1e6;
//                DelayCount.uplinkCount.add(delay);
//                System.out.println("Delay："+DelayCount.uplinkCount.getAvg()+" ms");
                queue.put(testData);

            }
            } catch (IOException | InterruptedException e) {
                throw new RuntimeException(e);
            }
        });


        SendThread = new Thread(() -> {
            try{
                //等待确定回送地址
                System.out.println("running send 。。。");
                while (!Thread.currentThread().isInterrupted() ) {
                    TestData testData=queue.take();
                    long time=System.nanoTime();
                    testData.setBackTime(time);
                    ByteBuffer sendBuffer= Util.byte2Byffer(testData.toByteArray());
                    channel.send(sendBuffer,desAddr);
//                    System.out.println("发送数据:"+time);
//                    Thread.sleep(TimeUnit.MILLISECONDS.toMillis(1000));
                }
            } catch (IOException | InterruptedException e) {
                e.printStackTrace();
            }
        });

    }




    public void runTCP() throws IOException{
        serverAddr =Server.getProxyTCPAddr();
        //默认只有一个客户端连接
        serverSocket = new ServerSocket(serverAddr.getPort());
        socket=serverSocket.accept();

        RecvThread = new Thread(new Runnable() {
            @Override
            public void run() {
                System.out.println("running receive in Port"+socket.getLocalPort());
                System.out.println("当前客户端的地址：" + socket.getInetAddress().getHostAddress());
                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        BufferedInputStream bis = new BufferedInputStream(socket.getInputStream());
                        BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(bis));//包装为缓冲字符流
                        String info;
                        while ((info = bufferedReader.readLine()) != null)
                            System.out.println("收到客户端信息：" + info);
                    } catch (IOException e) {
                        e.printStackTrace();
                    }
                }
            }
        });


        SendThread = new Thread(new Runnable() {
            @Override
            public void run() {
                System.out.println("running send 。。。");
                try{
                    BufferedOutputStream bos =new BufferedOutputStream(socket.getOutputStream());
                    PrintWriter printWriter=new PrintWriter(new OutputStreamWriter(bos));
                    while (!Thread.currentThread().isInterrupted()) {
                        String data = Long.toString(System.currentTimeMillis());
                        printWriter.println(data);
                        System.out.println("发送数据:"+data);
                        printWriter.flush();
                        Thread.sleep(TimeUnit.MILLISECONDS.toMillis(1000));
                    }
                } catch (IOException | InterruptedException e) {
                    e.printStackTrace();
                }
            }

        });
    }


}
