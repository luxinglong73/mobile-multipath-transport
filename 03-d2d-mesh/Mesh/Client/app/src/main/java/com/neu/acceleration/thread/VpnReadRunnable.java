package com.neu.acceleration.thread;

import android.os.*;
import android.util.Log;
import androidx.annotation.RequiresApi;
import com.neu.acceleration.controller.AccController;
import com.neu.acceleration.controller.UplinkScheduler;
import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.components.ChartActivity;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;
import com.neu.entities.components.SplbVpnService;
import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.debug.Output;
import com.neu.entities.TestData;
import com.neu.utils.Util;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.LinkedBlockingQueue;

public class VpnReadRunnable implements Runnable {
    private static final String TAG = "VpnReadRunnable";
    private ParcelFileDescriptor vpnInterface;

    LinkedBlockingQueue<HonData> wifiQueue = Uplink.getInstance().wifiQueue;
    LinkedBlockingQueue<HonData> lteQueue = Uplink.getInstance().lteQueue;
    LinkedBlockingQueue<HonData> d2dQueue = Uplink.getInstance().d2dQueue;  // D2D 路径
    LinkedBlockingQueue<HonData> d2d2Queue = Uplink.getInstance().d2d2Queue;  // 第二条 D2D 路径
    
    // 上行调度器
    private final UplinkScheduler scheduler = UplinkScheduler.getInstance();
    private static final int HON_HEADER_BYTES = 30;

    // 构造函数里可能还要将你的socket作为参数传进来进行处理
    // 如果需要的话，你就新建个私有成员变量传进来
    // vpnInterface接口就是tun接口，我就是传进来的
    public VpnReadRunnable(ParcelFileDescriptor vpnInterface) {
        this.vpnInterface = vpnInterface;
    }

    /**
     * 直接从IP头提取目的地址（IPv4），避免hex转换开销
     * IP头目的地址在 offset 16-19
     */
    private String extractDstIP(byte[] data) {
        if (data.length < 20) return null;
        return (data[16] & 0xFF) + "." + (data[17] & 0xFF) + "."
                + (data[18] & 0xFF) + "." + (data[19] & 0xFF);
    }

    private void enqueue(byte path, HonData packet) throws InterruptedException {
        switch (path) {
            case HonHdr.PATH_WIFI:
                wifiQueue.put(packet);
                break;
            case HonHdr.PATH_LTE:
                lteQueue.put(packet);
                break;
            case HonHdr.PATH_D2D:
                d2dQueue.put(packet);
                break;
            case HonHdr.PATH_D2D_2:
                d2d2Queue.put(packet);
                break;
            default:
                wifiQueue.put(packet);
                break;
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.N)
    @Override
    public void run() {
        if (Output.showThreadMsg)
            Log.i("Thread_Msg", "running VpnReadThread!");

        FileInputStream in = new FileInputStream(vpnInterface.getFileDescriptor());

        // 复用缓冲区，避免每次循环分配
        byte[] packet = new byte[PacketAttribute.BUF_LENGTH];
        int dataSeq = 1;
        String lastServerAddr = null;  // 缓存上次地址，避免重复更新UI
        boolean pingStarted = false;   // 标记Ping是否已启动

        try {
            while (!Thread.currentThread().isInterrupted()) {
                // 数据通过in.read()从tun读取到packet中
                int length = in.read(packet);

                // 非阻塞式读tun，如果读到空值就跳过本次循环
                if (length > 0) {
                    // 按数据大小生成新的数组
                    byte[] data = new byte[length];
                    System.arraycopy(packet, 0, data, 0, length);

                    // 在确定有数据后才创建HonHdr，避免无效对象创建
                    PacketAttribute.packetType packetType = PacketAttribute.packetType.DATAPKG;

                    if (dataSeq >= 1000000) {
                        dataSeq = 0;
                        packetType = PacketAttribute.packetType.NAKPKG;
                    }

                    // 时延分解测试
                    if (Output.showKernelDelay) {
                        int header_len = PacketAttribute.IP_HEADER + PacketAttribute.UDP_HEADER;
                        if (data.length > header_len) {
                            byte[] realData = new byte[data.length - header_len];
                            Util.byteSpliter(data, header_len, new byte[header_len], realData);
                            ByteBuffer buffer = ByteBuffer.wrap(realData);
                            if (buffer.remaining() == TestData.length()) {
                                TestData testData = new TestData(buffer);
                                if (testData.getCRC() == 114514) {
                                    long time = testData.getSendTime();
                                    DelayCount.printDelay(DelayCount.getNanoDelay(time), DelayCount.Type.kernel);
                                }
                            }
                        }
                    }

                    // 只调用一次nanoTime，复用时间戳
                    long timestamp = System.nanoTime();

                    if (Output.showTunMsg)
                        Log.i("Read", SplbVpnService.toHexString(packet));

                    if (!AccController.isTestThrow) {
                        // ETA uses the complete outer block size. The rolling
                        // virtual window provides joint planning without
                        // delaying packets in an additional batching queue.
                        int wireBytes = HON_HEADER_BYTES + data.length;
                        byte scheduledPath = scheduler.getScheduledPath(wireBytes);
                        int groupId = scheduler.isD2dOnly() && !scheduler.isD2dMultiOnly() ? -1 : scheduler.getGroupId();

                        int sequence = dataSeq;
                        int probeSeq = 1;
                        int pathSeq = 1;
                        HonHdr hdr = new HonHdr(packetType, scheduledPath, probeSeq, pathSeq, sequence,
                                Uplink.getInstance().getConnSeq(), groupId);
                        if (Output.showPacketDelay) {
                            hdr.setTimeStamp(timestamp);
                        }
                        
                        HonData honData = new HonData(hdr, data);
                        if (packetType == PacketAttribute.packetType.DATAPKG) {
                            scheduler.recordPacketQueued(scheduledPath, sequence, wireBytes);
                        }
                        try {
                            enqueue(scheduledPath, honData);
                        } catch (InterruptedException interrupted) {
                            if (packetType == PacketAttribute.packetType.DATAPKG) {
                                scheduler.recordPacketSendFailed(
                                        scheduledPath, sequence, wireBytes);
                            }
                            throw interrupted;
                        }
                    }

                    // 直接从IP头提取目的地址，避免hex转换开销
                    String serverAddr = extractDstIP(data);

                    // 只在地址变化时更新UI，减少不必要的Handler消息
                    if (serverAddr != null && !serverAddr.equals(lastServerAddr)) {
                        lastServerAddr = serverAddr;
                        Uplink.getInstance().serverAddr = serverAddr;
                        ChartActivity.sendMsg(2, serverAddr);
                    }

                    // 只启动一次Ping线程，避免重复调用runPing()
                    if (!pingStarted && serverAddr != null) {
                        Uplink.getInstance().runPing();
                        pingStarted = true;
                    }

                    // 更新数据序号
                    dataSeq++;
                }
            }
        } catch (IOException | InterruptedException e) {
            e.printStackTrace();
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();  // 恢复中断状态
            }
        } finally {
            // 确保资源释放
            try {
                in.close();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        Log.i("Thread_Msg", "VpnReadThread closed!");
    }
}
