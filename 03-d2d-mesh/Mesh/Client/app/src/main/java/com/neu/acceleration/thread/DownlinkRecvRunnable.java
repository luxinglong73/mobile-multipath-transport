package com.neu.acceleration.thread;

import android.util.Log;
import com.neu.acceleration.controller.Downlink;
import com.neu.acceleration.controller.NetworkScheduling;
import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.controller.UplinkScheduler;
import com.neu.acceleration.d2d.RelaySessionRegistry;
import com.neu.acceleration.d2d.RelayTrafficRecorder;
import com.neu.acceleration.d2d.RelayTrafficStats;
import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.components.ChartActivity;
import com.neu.entities.*;
import com.neu.entities.components.SplbVpnService;
import com.neu.acceleration.debug.Output;
import com.neu.entities.node.ProxyServer;
import com.neu.utils.Util;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.DatagramChannel;
import java.util.Arrays;
import java.util.concurrent.LinkedBlockingDeque;

public class DownlinkRecvRunnable implements Runnable {
    private DatagramChannel recvChannel;
    private final LinkedBlockingDeque<HonData> queue;
    private final byte pathNum;
    private final boolean isWifi;
    private final Object lock;
    private final RelayTrafficRecorder trafficRecorder;
    private final LinkMsg linkMsg = LinkMsg.getInstance();

    // 用于计算下行程序时延开销
    private long timeDownlinkRecv = 0;
    private float lossRate = 0;
    private int refreshCount = 0;

    public static int wifiCountPkg = 0;
    public static int lteCountPkg = 0;
    public static int d2dCountPkg = 0;  // D2D 路径

    // HonHdr 头部大小，用于计算数据包长度
    private static final int HON_HDR_SIZE = 30;

    // 下行接收速度统计
    private long totalBytesReceived = 0;
    private long lastStatTime = 0;
    private long lastStatBytes = 0;
    private int totalPacketsReceived = 0;

    public DownlinkRecvRunnable(byte pathNum, LinkedBlockingDeque<HonData> queue, Object lock) {
        this(pathNum, queue, lock, RelayTrafficStats.shared());
    }

    DownlinkRecvRunnable(byte pathNum, LinkedBlockingDeque<HonData> queue, Object lock,
                         RelayTrafficRecorder trafficRecorder) {
        this.pathNum = pathNum;
        this.isWifi = (pathNum == HonHdr.PATH_WIFI);
        this.queue = queue;
        this.lock = lock;
        this.trafficRecorder = trafficRecorder;
    }

    @Override
    public void run() {
        String pathName = isWifi ? "wifi" : "lte";

        // 初始化信道
        if (isWifi) {
            this.recvChannel = MyClientSocket.getWifiChannel();
            if (!MyClientSocket.isWifiReady)
                waitForNetwork(pathName);
        } else {
            this.recvChannel = MyClientSocket.getLteChannel();
            if (!MyClientSocket.isLteReady)
                waitForNetwork(pathName);
        }

        if (Output.showThreadMsg)
            Log.i("Thread_Msg", "running " + pathName + " recvThread in Port:" + recvChannel.socket().getLocalPort());

        // 复用 ByteBuffer
        ByteBuffer byteBuffer = ByteBuffer.allocate(PacketAttribute.BUF_LENGTH);

        while (!Thread.currentThread().isInterrupted()) {
            byteBuffer.clear();
            try {
                recvChannel.receive(byteBuffer);
                byteBuffer.flip();

                if (Output.showPacketDelay) {
                    timeDownlinkRecv = System.nanoTime();
                }

                // 只调用一次 buffer2byte
                byte[] bytes = Util.buffer2byte(byteBuffer);

                // 统计接收速度
                totalBytesReceived += bytes.length;
                totalPacketsReceived++;
                updateRecvSpeedStats(pathName, bytes.length);

                if (Output.showPacketDetail)
                    System.out.println("Downlink_Msg: " + SplbVpnService.toHexString(bytes));

                HonData honData = new HonData(bytes);
                if (Downlink.getInstance().isRelayOnly()
                        && (HonHdr.isD2dPath(honData.getHdr().getPathNum())
                        || honData.getHdr().getPathNum() == HonHdr.PATH_DOWN)) {
                    forwardRelayOnly(honData);
                    continue;
                }

                // 发送第一个包的时间戳
                if (linkMsg.getStartTime() == 0) {
                    linkMsg.setStartTime(honData.getHdr().getTimeStamp());
                }

                switch (honData.getHdr().getType()) {
                    case LINK:
                        handleLink(honData);
                        break;
                    case RELINK:
                        handleRequestLink(honData);
                        break;
                    case PROBEPKG:
                        UplinkScheduler.getInstance().probeReply(honData.getHdr());
                        break;
                    case ACKPKG:
                        // 处理上行 ACK 反馈（ProxyServer 返回的确认）
                        handleUplinkAck(honData);
                        break;
                    case DELIVERY_ACK:
                        // Ignore delayed delivery feedback from retired V2 sessions.
                        break;
                    default:
                        handleData(honData, pathName);
                }

            } catch (ClosedByInterruptException e) {
                Log.i("Thread_Msg", "channel interrupted on " + pathName + " recvThread!");
                break;
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        Log.i("Thread_Msg", pathName + " recvThread closed!!");
    }

    private void handleData(HonData honData, String pathName) {
        if (Downlink.getInstance().isRelayOnly()
                && (HonHdr.isD2dPath(honData.getHdr().getPathNum())
                || honData.getHdr().getPathNum() == HonHdr.PATH_DOWN)) {
            forwardRelayOnly(honData);
            return;
        }

        handleException_RecvNum(honData);
        linkMsg.setTime_receive(System.currentTimeMillis());
        isWifiRepeat(honData.getHdr().getDataSeq());

        if (!isRepeat(honData.getHdr().getDataSeq())) {
            linkMsg.getDataCount().incrementAndGet();
            linkMsg.setTime_accpeted(System.currentTimeMillis());

            // 更新时间戳
            if (Output.showPacketDelay)
                honData.getHdr().setTimeStamp(timeDownlinkRecv);

            if (Output.showPacketDetail)
                System.out.println("Downlink_realData: " + SplbVpnService.toHexString(honData.getData()));

            try {
                // 直接计算长度，避免再次序列化
                int dataLen = HON_HDR_SIZE + (honData.getData() != null ? honData.getData().length : 0);
                if (isWifi) {
                    SequenceSortRecv.wifiTxBytes += dataLen;
                } else {
                    SequenceSortRecv.lteTxBytes += dataLen;
                }

                if (honData.getHdr().getGroupId() < 0) {
                    queue.put(honData);
                } else {
                    SequenceSortRecv.getInstance().put(honData, pathName);
                }

                // 辅助设备模式：将下行数据放入 d2dQueue 转发回主设备
                if (Downlink.getInstance().isAuxiliaryDevice()) {
                    Downlink.getInstance().d2dQueue.put(honData);
                    d2dCountPkg++;
                    if (d2dCountPkg % 100 == 0) {
                        Log.i("Downlink", "[辅助设备] 转发下行数据到 d2dQueue, 计数=" + d2dCountPkg);
                    }
                }

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }

            // 计算丢包率（每0.4s更新一次）
            if (System.nanoTime() - NetworkScheduling.lossScheduleTime > 4e8) {
                NetworkScheduling.lossScheduleTime = System.nanoTime();
                linkMsg.updateLastDataSeq(honData.getHdr().getDataSeq());
                lossRate = Util.getWifiLossRate(linkMsg, 100);
                ChartActivity.sendMsg(5, "丢包率：" + lossRate);
                NetworkScheduling.lossSchedule(lossRate);
            }

            if (Output.showDownlinkRecvMsg) {
                double totalTime = (System.nanoTime() - linkMsg.getStartTime()) / 1e6;
                System.out.println("收到" + pathName + "包，该包的数据序号为" + honData.getHdr().getDataSeq() +
                        ",收到的数据包总数为：" + linkMsg.getDataCount() +
                        ",总耗时为：" + totalTime + ",丢包率为：" + lossRate);
            }
        }
    }

    public void handleAck(HonData honData) {
        if (honData.getHdr().getGroupId() < 0) {
            return;
        }
        honData.getHdr().setType(PacketAttribute.packetType.ACKPKG);
        ByteBuffer ackBuffer = ByteBuffer.wrap(new HonData(honData.getHdr(), null).toByteArray());

        // 合并重复代码
        InetSocketAddress addr = isWifi ? ProxyServer.getProxyWifiAddr() : ProxyServer.getProxyLteAddr();
        try {
            recvChannel.send(ackBuffer, addr);
            if (isWifi) wifiCountPkg++;
            else lteCountPkg++;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private void forwardRelayOnly(HonData honData) {
        boolean accepted = RelaySessionRegistry.shared().offerDownlink(honData);
        trafficRecorder.record(RelayTrafficStats.Leg.LTE_DOWNLINK_RECEIVED,
                honData, RelayTrafficStats.wireBytes(honData), accepted);
        if (accepted) {
            d2dCountPkg++;
            if (d2dCountPkg % 100 == 0) {
                Log.i("Downlink", "[relay-only] forwarded D2D downlink packets=" + d2dCountPkg);
            }
        } else {
            Log.w("Downlink", "[relay-only] no session for connSeq="
                    + honData.getHdr().getConnSeq());
        }
    }

    private void handleLink(HonData honData) {
        try {
            InetAddress mappedIP = InetAddress.getByAddress(honData.getData());
            linkMsg.setMappedIP(mappedIP.getHostAddress());
            linkMsg.setLastDataSeq(0);
        } catch (UnknownHostException e) {
            throw new RuntimeException(e);
        }
    }

    private void handleRequestLink(HonData honData) {
        HonData sendData = new HonData(honData.getHdr(), Uplink.getInstance().ANDROID_ID);
        Uplink.getInstance().sendPacket(sendData);
    }

    /**
     * 处理上行 ACK 反馈
     * ProxyServer 收到上行数据后返回的确认包
     */
    private void handleUplinkAck(HonData honData) {
        UplinkScheduler scheduler = UplinkScheduler.getInstance();
        byte ackPathNum = honData.getHdr().getPathNum();
        // Reject delayed ACKs from retired V2 sessions.
        if (!honData.getHdr().isEtaV2Packet()) {
            scheduler.handleAck(ackPathNum, honData.getHdr().getDataSeq());
        }

        if (Output.showUplinkSendMsg) {
            Log.d("DownlinkRecv", "收到上行ACK: path=" + (isWifi ? "WiFi" : "LTE") +
                  ", dataSeq=" + honData.getHdr().getDataSeq() +
                  ", groupId=" + honData.getHdr().getGroupId());
        }
    }



    private void handleNak(HonData honData) {
        if (honData.getHdr().getType() == PacketAttribute.packetType.NAKPKG) {
            // 使用 Arrays.fill 替代创建新数组，减少内存分配
            Arrays.fill(linkMsg.getReceeNum(), false);
            Arrays.fill(linkMsg.getWifiReceeNum(), false);
            Log.i("Data_Msg", "重置接收数组");
        }
    }

    private void handleException_RecvNum(HonData honData) {
        handleNak(honData);
        if (linkMsg.getTime_receive() - linkMsg.getTime_accpeted() > 3000) {
            refreshCount++;
        } else {
            refreshCount = 0;
        }
        if (refreshCount > 5) {
            // 使用 Arrays.fill 替代创建新数组
            Arrays.fill(linkMsg.getReceeNum(), false);
            Arrays.fill(linkMsg.getWifiReceeNum(), false);
            Log.i("Data_Msg", "重置接收数组");
            refreshCount = 0;
        }
    }

    private synchronized boolean isRepeat(int dataSeq) {
        if (!linkMsg.getReceeNum()[dataSeq]) {
            linkMsg.getReceeNum()[dataSeq] = true;
            return false;
        }
        return true;
    }

    private synchronized boolean isWifiRepeat(int dataSeq) {
        if (!linkMsg.getWifiReceeNum()[dataSeq]) {
            linkMsg.getWifiReceeNum()[dataSeq] = true;
            return false;
        }
        return true;
    }

    private void waitForNetwork(String pathName) {
        synchronized (lock) {
            Log.i("Thread_Msg", pathName + " RecvThread waiting for network request.");
            try {
                lock.wait();
            } catch (InterruptedException e) {
                e.printStackTrace();
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * 更新下行接收速度统计
     */
    private void updateRecvSpeedStats(String pathName, int bytesReceived) {
        long now = System.currentTimeMillis();
        if (lastStatTime == 0) {
            lastStatTime = now;
            lastStatBytes = totalBytesReceived;
        } else if (now - lastStatTime >= 1000) {
            long bytesDelta = totalBytesReceived - lastStatBytes;
            long timeDelta = now - lastStatTime;
            double speedKBps = (bytesDelta * 1000.0) / (timeDelta * 1024.0);
            double speedMbps = (bytesDelta * 8.0 * 1000.0) / (timeDelta * 1000000.0);
            Log.i("DownlinkRecv", String.format("[%s] 从ProxyServer接收速度: %.2f KB/s (%.2f Mbps), 包数=%d, 总量=%.2f MB",
                    pathName.toUpperCase(), speedKBps, speedMbps, totalPacketsReceived, totalBytesReceived / 1024.0 / 1024.0));
            lastStatTime = now;
            lastStatBytes = totalBytesReceived;
        }
    }
}
