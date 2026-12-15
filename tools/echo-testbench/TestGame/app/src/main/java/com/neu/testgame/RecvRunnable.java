package com.neu.testgame;

import android.util.Log;
import android.widget.TextView;
import com.neu.Utils.StreamUtil;
import com.neu.entities.TestData;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.concurrent.TimeUnit;

public class RecvRunnable implements Runnable {
    TextView textView;
    Socket recvSocket;
    DatagramChannel channel;
    boolean isUDP;
    int count;
    public RecvRunnable(TextView tx, Socket s) {
        this.textView = tx;
        this.recvSocket=s;
        isUDP=false;
    }

    public RecvRunnable(TextView tx, DatagramChannel c) {
        this.textView = tx;
        this.channel=c;
        isUDP=true;
    }


    @Override
    public void run() {
        if (isUDP)
            runUDP();
        else
            runTCP();
    }

    public void runUDP(){
        System.out.println("running receive in Port:"+channel.socket().getLocalPort());
        ByteBuffer byteBuffer=ByteBuffer.allocate(100);
        while (!Thread.currentThread().isInterrupted()) {
            byteBuffer.clear();
            try {
                channel.receive(byteBuffer);
                byteBuffer.flip();
                TestData testData=new TestData(byteBuffer);
                System.out.println("收到客户端信息");
                double delay=DelayCount.getNanoDelay(testData.getSendTime());
                DelayCount.printDelay(delay,DelayCount.Type.nano);
                double millDelay=DelayCount.getMillDelay(testData.getTestTime());
                DelayCount.printDelay(millDelay,DelayCount.Type.mill);

            } catch (IOException e) {
                e.printStackTrace();
            }
        }

    }

    public void runTCP(){
        count = 0;
        try {
            while (!Thread.currentThread().isInterrupted()) {
                BufferedInputStream bis=new BufferedInputStream(recvSocket.getInputStream());
                BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(bis));//包装为缓冲字符流
                String info;
                while ((info = bufferedReader.readLine()) != null)
                    System.out.println("收到客户端信息：" + info);
                Thread.sleep(TimeUnit.MILLISECONDS.toMillis(100));
            }
        } catch (IOException | InterruptedException e) {
            e.printStackTrace();
        }
    }




}
