package com.neu.acceleration.thread;

import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.HonData;
import com.neu.entities.MappingTable;
import com.neu.entities.HonHdr;
import com.neu.acceleration.debug.Output;
import com.neu.utils.HexUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.ArrayList;
import java.util.List;

public class DownlinkSendRunnable implements Runnable {
    private DatagramChannel sendChannel;
    private final MappingTable map;
    private final byte pathNum;
    private final boolean isWifi;

    // 批量取包的最大数量
    private static final int BATCH_SIZE = 100;
    // 复用发送缓冲区
    private final ByteBuffer sendBuffer = ByteBuffer.allocate(2048);
    // 等待 Channel 的间隔
    private static final long CHANNEL_WAIT_MS = 10;

    public DownlinkSendRunnable(MappingTable map) {
        this.map = map;
        this.pathNum = map.getPathNum();
        this.isWifi = (pathNum == HonHdr.PATH_WIFI);
    }

    @Override
    public void run() {
        String pathName = isWifi ? "wifi" : "lte";

        // 等待 Channel 建立，避免忙等待
        try {
            if (isWifi) {
                while (sendChannel == null && !Thread.currentThread().isInterrupted()) {
                    sendChannel = MyProxySocket.getWifiChannel();
                    if (sendChannel == null) Thread.sleep(CHANNEL_WAIT_MS);
                }
            } else {
                while (sendChannel == null && !Thread.currentThread().isInterrupted()) {
                    sendChannel = MyProxySocket.getLteChannel();
                    if (sendChannel == null) Thread.sleep(CHANNEL_WAIT_MS);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }

        if (Output.showThreadMsg)
            System.out.println("running SendThread in " + pathName + " path, Client Socket: " + map.getOrigAddr());

        // 复用批量列表
        List<HonData> batch = new ArrayList<>(BATCH_SIZE);

        while (!Thread.currentThread().isInterrupted()) {
            // 批量从队列中获取数据
            HonData first;
            try {
                first = map.getQueue().take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }

            batch.add(first);
            map.getQueue().drainTo(batch, BATCH_SIZE - 1);

            // 批量发送
            for (int i = 0; i < batch.size(); i++) {
                HonData honData = batch.get(i);
                sendPacket(honData, pathName);
            }

            batch.clear();
        }
    }

    private void sendPacket(HonData honData, String pathName) {
        HonHdr hdr = honData.getHdr();

        if (Output.showPacketDelay) {
            DelayCount.printDelay(DelayCount.getNanoDelay(hdr.getTimeStamp()), DelayCount.Type.downlink);
        }

        // 更新头部的时间戳
        hdr.setTimeStamp(System.nanoTime());

        byte[] sendData = honData.toByteArray();

        if (Output.showPacketDetail)
            System.out.println("Downlink_sendData: " + HexUtil.byteToHex(sendData));

        try {
            if (sendChannel.isOpen()) {
                // 复用 ByteBuffer
                sendBuffer.clear();
                sendBuffer.put(sendData);
                sendBuffer.flip();

                sendChannel.send(sendBuffer, map.getOrigAddr());

                if (Output.showDownlinkRecvMsg)
                    System.out.println("向客户端发送" + pathName + "包，在端口：" + sendChannel.socket().getLocalPort() +
                            "，数据序号为：" + hdr.getDataSeq());
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
