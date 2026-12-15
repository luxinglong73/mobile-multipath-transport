package com.neu.acceleration.thread;

import android.util.Log;
import com.neu.acceleration.DTrafficStats;
import com.neu.acceleration.controller.Downlink;
import com.neu.acceleration.controller.UplinkScheduler;
import com.neu.acceleration.d2d.RelayTrafficRecorder;
import com.neu.acceleration.d2d.RelayTrafficStats;
import com.neu.acceleration.debug.DelayCount;
import com.neu.acceleration.debug.Output;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.MyClientSocket;
import com.neu.entities.components.SplbVpnService;
import com.neu.entities.node.ProxyServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;

public class UplinkSendRunnable implements Runnable {
    private DatagramChannel sendChannel;
    private final LinkedBlockingQueue<HonData> queue;
    private final byte pathNum;
    private final boolean isWifi;
    private final InetSocketAddress dstAddr;
    private final Object lock;
    private final RelayTrafficRecorder trafficRecorder;
    private boolean isExceptionPrinted = false;

    private static final int BATCH_SIZE = 100;
    private final ByteBuffer sendBuffer = ByteBuffer.allocate(2048);

    public UplinkSendRunnable(byte pathNum, LinkedBlockingQueue<HonData> queue, Object lock) {
        this(pathNum, queue, lock, RelayTrafficStats.shared());
    }

    UplinkSendRunnable(byte pathNum, LinkedBlockingQueue<HonData> queue, Object lock,
                       RelayTrafficRecorder trafficRecorder) {
        this.pathNum = pathNum;
        this.isWifi = (pathNum == HonHdr.PATH_WIFI);
        this.dstAddr = isWifi ? ProxyServer.getProxyWifiAddr() : ProxyServer.getProxyLteAddr();
        this.queue = queue;
        this.lock = lock;
        this.trafficRecorder = trafficRecorder;
    }

    @Override
    public void run() {
        String pathName = isWifi ? "wifi" : "lte";

        if (isWifi) {
            this.sendChannel = MyClientSocket.getWifiChannel();
            if (!MyClientSocket.isWifiReady) {
                waitForNetwork(pathName);
            }
        } else {
            this.sendChannel = MyClientSocket.getLteChannel();
            if (!MyClientSocket.isLteReady) {
                waitForNetwork(pathName);
            }
        }

        if (Output.showThreadMsg) {
            Log.i("Thread_Msg", "running SendThread in " + pathName + " path, Proxy Socket : " + dstAddr);
        }

        List<HonData> batch = new ArrayList<>(BATCH_SIZE);

        while (!Thread.currentThread().isInterrupted()) {
            HonData first;
            try {
                first = queue.take();
            } catch (InterruptedException e) {
                Log.i("Thread_Msg", "queue interrupted on " + pathName + " sendThread!");
                Thread.currentThread().interrupt();
                break;
            }

            batch.add(first);
            queue.drainTo(batch, BATCH_SIZE - 1);

            for (HonData honData : batch) {
                sendPacket(honData, pathName);
            }

            batch.clear();
        }

        Log.i("Thread_Msg", pathName + " sendThread closed!!");
    }

    private void sendPacket(HonData honData, String pathName) {
        try {
            HonHdr hdr = honData.getHdr();

            if (Output.showPacketDelay) {
                DelayCount.printDelay(DelayCount.getNanoDelay(hdr.getTimeStamp()), DelayCount.Type.uplink);
            }

            hdr.setTimeStamp(System.nanoTime());
            byte[] sendData = honData.toByteArray();

            if (Output.showPacketDetail) {
                System.out.println("Uplink_sendData: " + SplbVpnService.toHexString(sendData));
            }

            if (sendChannel.isOpen()) {
                sendBuffer.clear();
                sendBuffer.put(sendData);
                sendBuffer.flip();

                if (!Downlink.getInstance().isRelayOnly()) UplinkScheduler.getInstance().probeSent(hdr);
                int sentBytes = sendChannel.send(sendBuffer, dstAddr);
                boolean fullySent = sentBytes == sendData.length;
                if (!Downlink.getInstance().isRelayOnly()
                        && hdr.getType() == com.neu.entities.PacketAttribute.packetType.DATAPKG) {
                    if (fullySent) {
                        UplinkScheduler.getInstance().recordPacketSent(
                                hdr.getPathNum(), hdr.getDataSeq(), sendData.length);
                    } else {
                        UplinkScheduler.getInstance().recordPacketSendFailed(
                                hdr.getPathNum(), hdr.getDataSeq(), sendData.length);
                    }
                }

                if (isWifi) {
                    DTrafficStats.wifiTxBytes += sentBytes;
                } else {
                    DTrafficStats.lteTxBytes += sentBytes;
                    if (Downlink.getInstance().isRelayOnly()) {
                        trafficRecorder.record(RelayTrafficStats.Leg.LTE_UPLINK_SENT,
                                honData, sentBytes, fullySent);
                    }
                }

                if (Output.showUplinkSendMsg) {
                    System.out.println("Send " + pathName + " packet, srcPort=" + sendChannel.socket().getLocalPort()
                            + ", dstPort=" + dstAddr.getPort() + ", dataSeq=" + hdr.getDataSeq());
                }

                isExceptionPrinted = false;
            } else {
                throw new SocketException("Channel is closed");
            }
        } catch (SocketException e) {
            recordSendFailure(honData);
            if (!isExceptionPrinted) {
                System.out.println((isWifi ? "wifi" : "lte") + " socket unreachable");
                isExceptionPrinted = true;
            }
        } catch (IOException e) {
            recordSendFailure(honData);
            if (!isExceptionPrinted) {
                e.printStackTrace();
                isExceptionPrinted = true;
            }
        }
    }

    private void recordSendFailure(HonData packet) {
        if (Downlink.getInstance().isRelayOnly() || packet == null
                || packet.getHdr().getType() != com.neu.entities.PacketAttribute.packetType.DATAPKG) {
            return;
        }
        int bytes = 30 + (packet.getData() == null ? 0 : packet.getData().length);
        UplinkScheduler.getInstance().recordPacketSendFailed(
                packet.getHdr().getPathNum(), packet.getHdr().getDataSeq(), bytes);
    }

    private void waitForNetwork(String pathName) {
        synchronized (lock) {
            Log.i("Thread_Msg", pathName + " SendThread waiting for network request.");
            try {
                lock.wait();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
