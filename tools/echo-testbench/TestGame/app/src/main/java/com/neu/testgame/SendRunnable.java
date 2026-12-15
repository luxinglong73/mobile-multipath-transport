package com.neu.testgame;

import android.util.Log;
import android.widget.TextView;
import com.neu.Utils.Util;
import com.neu.entities.Client;
import com.neu.entities.Server;
import com.neu.entities.TestData;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.concurrent.TimeUnit;

public class SendRunnable implements Runnable {
    TextView textView;
    boolean isUDP;
    InetSocketAddress desAddr;
    int count;
    public SendRunnable(TextView tx,boolean isUDP) {
        this.textView = tx;
        this.isUDP=isUDP;
    }

    @Override
    public void run() {
        Log.i("run","send");
        if (isUDP){
            desAddr=Server.getProxyUDPAddr();
            runUDP();
        }
        else{
            desAddr=Server.getProxyTCPAddr();
            runTCP();
        }

    }


    public void runTCP(){
        try{
            Socket sendSocket=new Socket();
            //建立tcp连接
            sendSocket.bind(Client.getClientGameAddr());
            sendSocket.connect(desAddr);
            System.out.println("建立socket连接，目标地址为："+desAddr);

            //启动接收线程
            RecvRunnable recv = new RecvRunnable(textView,sendSocket);
            Thread recvThread = new Thread(recv);
            recvThread.start();

            BufferedOutputStream bos =new BufferedOutputStream(sendSocket.getOutputStream());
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

    public void runUDP(){
        try{

            DatagramChannel channel=DatagramChannel.open();
            channel.socket().bind(Client.getClientGameAddr());
            System.out.println("建立socket连接，目标地址为："+desAddr);

            //启动接收线程
            RecvRunnable recv = new RecvRunnable(textView,channel);
            Thread recvThread = new Thread(recv);
            recvThread.start();

            while (!Thread.currentThread().isInterrupted()) {
                long millTime=System.currentTimeMillis();
                long nanotime=System.nanoTime();
                ByteBuffer sendBuffer;
                TestData testData=new TestData(nanotime,millTime,0);
                sendBuffer= Util.byte2Byffer(testData.toByteArray());
                channel.send(sendBuffer,desAddr);
                System.out.println("发送数据:"+millTime);
                Thread.sleep(TimeUnit.MILLISECONDS.toMillis(1000));
                System.nanoTime();
            }
        } catch (IOException | InterruptedException e) {
            e.printStackTrace();
        }
    }

    ByteBuffer writeLong() throws IOException {
        //将时间戳转化成字节数组发送
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        long time=System.nanoTime();
        dos.writeLong(time);
        byte[] sendData = baos.toByteArray();
        ByteBuffer sendBuffer=ByteBuffer.wrap(sendData);
        return sendBuffer;
    }





}
