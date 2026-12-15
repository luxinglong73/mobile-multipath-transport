package com.neu.acceleration.thread;

import android.os.ParcelFileDescriptor;
import android.util.Log;
import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.HonData;
import com.neu.acceleration.controller.Downlink;
import com.neu.entities.components.SplbVpnService;
import com.neu.acceleration.debug.Output;

import java.io.FileOutputStream;
import java.io.IOException;

// 读包线程测试过了，应该是没问题，不过这个写包线程没测试过
public class VpnWriteRunnable implements Runnable{
    private ParcelFileDescriptor vpnInterface;

    // 构造函数里可能还要将你的socket作为参数传进来进行处理
    // 如果需要的话，你就新建个私有成员变量传进来
    // vpnInterface接口就是tun接口，我就是传进来的
    public VpnWriteRunnable(ParcelFileDescriptor vpnInterface) {
        this.vpnInterface = vpnInterface;
    }

    @Override
    public void run() {
        if (Output.showThreadMsg)
            Log.i("Thread_Msg","running VpnWriteThread!");
        FileOutputStream out = new FileOutputStream(vpnInterface.getFileDescriptor());
        //ByteBuffer packet = ByteBuffer.allocate(1600);

        try {
            while (!Thread.currentThread().isInterrupted()) {
                // 在这里添加从splb读取数据到packet的函数
                // 你把从splb传回来的数据添写入到packet内
                // 之后packet会通过out.write()函数写入到tun中
                // int length = tunnel.read(packet); 这个只是个例子
                // 暂时写个 int length=0
                // length的目的是判断有没有读取到数据
                HonData honData = null;

                try {
                    honData = Downlink.getInstance().queue.take();
                } catch (InterruptedException e) {
                    Log.i("Thread_Msg","queue interrupted on VpnWriteThread !");
                    Thread.currentThread().interrupt();
                }

                if (honData != null && honData.getData() != null) {
                    if (honData.getHdr().getConnSeq() != com.neu.acceleration.controller.Uplink.getInstance().getConnSeq()) continue;
                    byte[] packet = honData.getData();
                    if (Output.showPacketDetail)
                        System.out.println("VPNWrite_packet: " + SplbVpnService.toHexString(packet));//调试
                    int length = packet.length;
                    if (packet[0] != 0) {
                        out.write(packet, 0, length);

                        //调试用
                        if(Output.showPacketDelay){
                            DelayCount.printDelay(DelayCount.getNanoDelay(honData.getHdr().getTimeStamp()),DelayCount.Type.downlink);
                        }
                        if (Output.showTunMsg)
                            Log.i("Write", SplbVpnService.toHexString(packet));
                    }
                }
            }
            Log.i("Thread_Msg","VpnWriteThread closed!");
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
