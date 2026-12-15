package com.neu.acceleration.thread;

import android.os.*;
import android.util.Log;
import androidx.annotation.RequiresApi;
import com.neu.acceleration.controller.AccController;
import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.components.ChartActivity;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;
import com.neu.entities.components.SplbVpnService;
import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.debug.Output;
import com.neu.entities.TestData;
import com.neu.utils.HexUtil;
import com.neu.utils.Util;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

public class VpnReadRunnable implements Runnable{
    private ParcelFileDescriptor vpnInterface;

    LinkedBlockingQueue<HonData> wifiQueue= Uplink.getInstance().wifiQueue;
    LinkedBlockingQueue<HonData> lteQueue= Uplink.getInstance().lteQueue;

    // 构造函数里可能还要将你的socket作为参数传进来进行处理
    // 如果需要的话，你就新建个私有成员变量传进来
    // vpnInterface接口就是tun接口，我就是传进来的
    public VpnReadRunnable(ParcelFileDescriptor vpnInterface) {
        this.vpnInterface = vpnInterface;
    }



    @RequiresApi(api = Build.VERSION_CODES.N)
    @Override
    public void run(){
        if (Output.showThreadMsg)
            Log.i("Thread_Msg","running VpnReadThread!");
        FileInputStream in = new FileInputStream(vpnInterface.getFileDescriptor());
        //ByteBuffer packet = ByteBuffer.allocate(1600);

        byte[] packet=new byte[PacketAttribute.BUF_LENGTH];
        try {
            final int session = Uplink.getInstance().getConnSeq();
            AtomicInteger dataSeq=new AtomicInteger(1);
            while (!Thread.currentThread().isInterrupted()) {
                //自定义头部
                HonHdr wifiHdr = new HonHdr(PacketAttribute.packetType.DATAPKG, HonHdr.PATH_WIFI, 1, 1, dataSeq.get(),session);
                HonHdr lteHdr = new HonHdr(PacketAttribute.packetType.DATAPKG, HonHdr.PATH_LTE, 1, 1, dataSeq.get(),session);
                // Both headers share the monotonically increasing 32-bit sequence.
                // 数据通过in.read()从tun读取到packet中
                int length = in.read(packet);

                //非阻塞式读tun，如果读到空值就跳过本次循环
                if (length > 0) {
                    //按数据大小生成新的数组
                    byte[] data=new byte[length];
                    System.arraycopy(packet,0,data,0,data.length);

                    if (!com.neu.entities.Ipv4Packet.valid(data)) continue;

                    //时延分解测试
                    if(Output.showKernelDelay && data.length >= 28){
                        int header_len=PacketAttribute.IP_HEADER+PacketAttribute.UDP_HEADER;
                        byte[] realData=new byte[data.length-header_len];
                        Util.byteSpliter(data,header_len,new byte[header_len],realData);
                        ByteBuffer buffer= ByteBuffer.wrap(realData);
                        if (buffer.remaining()== TestData.length())
                        {
                            TestData testData=new TestData(buffer);
                            if (testData.getCRC()==114514){//简单粗暴的校验
                                long time=testData.getSendTime();
                                //打印输出
                                DelayCount.printDelay(DelayCount.getNanoDelay(time),DelayCount.Type.kernel);
                            }
                        }
                    }

                    // 这里的packet是带ip头部的
                    if (Output.showPacketDelay) {
                        wifiHdr.setTimeStamp(System.nanoTime());
                        lteHdr.setTimeStamp(System.nanoTime());
                        //System.out.println(System.nanoTime());
                    }
                    if (Output.showTunMsg)
                        Log.i("Read", SplbVpnService.toHexString(packet));


                    if (!AccController.isTestThrow){
                        //封装上头部再扔到队列，同一个dataSeq标记同一个包
                        Uplink.getInstance().enqueueRedundant(wifiHdr,lteHdr,data);
                    }

                    //从数据包中获取目的地址并更新
                    Uplink.getInstance().serverAddr =  com.neu.entities.Ipv4Packet.address(data,16).getHostAddress();
                    ChartActivity.sendMsg(2,Uplink.getInstance().serverAddr);
                    //启动线程PIng游戏服务器
                    Uplink.getInstance().runPing();

                    //更新数据序号
                    dataSeq.getAndIncrement();
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        Log.i("Thread_Msg","VpnReadThread closed!");
    }
}
