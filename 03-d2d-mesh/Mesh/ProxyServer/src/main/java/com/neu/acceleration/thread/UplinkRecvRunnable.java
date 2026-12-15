package com.neu.acceleration.thread;

import com.neu.acceleration.Downlink;
import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.*;
import com.neu.entities.node.ProxyServer;
import com.neu.acceleration.debug.Output;
import com.neu.utils.HexUtil;
import com.neu.utils.Util;
import com.neu.acceleration.bitmap.BitmapAckBatcher;
import com.neu.acceleration.bitmap.BitmapAckState;
import com.neu.acceleration.bitmap.BitmapPayloadValidator;
import com.neu.acceleration.bitmap.BitmapWireCodec;
import com.neu.acceleration.eta.EtaV2AckCodec;
import com.neu.acceleration.eta.EtaV2DeliveryAckContext;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;

public class UplinkRecvRunnable implements Runnable {
    private final DatagramChannel recvChannel;
    private final byte pathNum;
    private final boolean isWifi;

    private double totalTime = 0;
    private long timeUplinkRecv = 0;
    private int refreshCount = 0;
    private long droppedBitmapOuter;

    // 复用 ByteBuffer
    private final ByteBuffer byteBuffer = ByteBuffer.allocate(PacketAttribute.BUF_LENGTH);
    private SocketAddress socketAddress = null;

    public UplinkRecvRunnable(byte pathNum) {
        this.pathNum = pathNum;
        this.isWifi = (pathNum == HonHdr.PATH_WIFI);
        this.recvChannel = isWifi ? MyProxySocket.getWifiChannel() : MyProxySocket.getLteChannel();
    }

    @Override
    public void run() {
        String pathName = isWifi ? "wifi" : "lte";

        if (Output.showThreadMsg)
            System.out.println("running " + pathName + " recvThread in Port:" + recvChannel.socket().getLocalPort());

        while (!Thread.currentThread().isInterrupted()) {
            byteBuffer.clear();
            try {
                socketAddress = recvChannel.receive(byteBuffer);
                byteBuffer.flip();

                if (Output.showPacketDelay) {
                    timeUplinkRecv = System.nanoTime();
                }

                // 只调用一次 buffer2byte
                byte[] bytes = Util.buffer2byte(byteBuffer);

                if (Output.showPacketDetail)
                    System.out.println("Uplink_" + pathName + "- msg:" + HexUtil.byteToHex(bytes));

                HonData honData = new HonData(bytes);

                switch (honData.getHdr().getType()) {
                    case LINK:
                        handleLink(honData, pathName);
                        break;
                    case RELINK:
                        handleRequestLink(honData);
                        break;
                    case PROBEPKG:
                        MrttProbeResponder.reply(honData, copyAddress(socketAddress), recvChannel);
                        break;
                    case ACKPKG:
                        handleAck();
                        break;
                    case PATHCTRL:
                        MappingTable.update(byteBuffer, socketAddress);
                        break;
                    case PEERHELLO:
                        // PEERHELLO is consumed by the phone-to-phone Mesh relay.
                        break;
                    default:
                        if (BitmapWireCodec.isBitmapPacket(honData.getHdr())
                                && honData.getHdr().getType() == PacketAttribute.packetType.DATAPKG) {
                            handleBitmapData(honData, socketAddress);
                            break;
                        }
                        MappingTable map = MappingTable.update(byteBuffer, socketAddress);
                        // IPv6包或其他异常的包直接转发
                        if (map == null) {
                            Util.calculateTcpChecksum(honData.getData());
                            ProxyServer.getTun().write(Util.byte2Byffer(honData.getData()));
                            break;
                        }
                        if (map.getConnSeq() != honData.getHdr().getConnSeq()) {
                            System.out.println("Drop stale uplink packet connSeq="
                                    + honData.getHdr().getConnSeq() + ", activeConnSeq="
                                    + map.getConnSeq());
                            break;
                        }
                        checkLink(map, pathName);

                        switch (honData.getHdr().getType()) {
                            case FIN:
                                handleFin(map, pathName);
                                break;  // 添加 break，修复 fall-through bug
                            case DATAPKG:
                                if (honData.getHdr().isEtaV2Packet()) {
                                    handleEtaV2Data(honData, map, pathName, socketAddress);
                                } else {
                                    handleData(honData, map, pathName);
                                }
                                break;
                        }
                }

            } catch (IOException e) {
                e.printStackTrace();
                // 不抛出 RuntimeException，继续循环
            }
        }

        if (Output.showThreadMsg)
            System.out.println((isWifi ? "wifi" : "lte") + " recvThread closed!");
    }

    /**
     * ETA V2 path.  V1/legacy deliberately continue through handleData(),
     * which retains their single ACK and original reorder implementation.
     */
    private void handleEtaV2Data(HonData honData, MappingTable map, String pathName,
                                 SocketAddress packetSource) {
        try {
            map.getLinkMsg().time_receive = System.currentTimeMillis();
            // Use this packet's source tuple, not the mutable MappingTable
            // endpoint: another path may refresh the mapping before a queued
            // packet reaches TUN.
            InetSocketAddress destination = copyAddress(packetSource);
            if (destination == null) {
                return;
            }
            EtaV2DeliveryAckContext context = new EtaV2DeliveryAckContext(
                    recvChannel, destination, honData.getHdr().getPathNum(),
                    map.getConnSeq(), honData.getHdr().getGroupId());

            // Arrival ACK is intentionally sent before the reorderer, as in
            // the V1 protocol, but it carries the explicit ETA V2 marker.
            sendEtaV2ReceiveAck(honData, context);

            boolean accepted = map.getLinkMsg().getEtaV2UplinkSortRecv().put(
                    honData, context, this::sendEtaV2DeliveryAck);
            if (accepted) {
                map.getLinkMsg().dataCount.incrementAndGet();
                map.getLinkMsg().time_accpeted = System.currentTimeMillis();
                if (map.getLinkMsg().startTime == 0) {
                    map.getLinkMsg().startTime = honData.getHdr().getTimeStamp();
                }
            }

            if (Output.showUplinkSendMsg) {
                System.out.println("收到ETA V2 " + pathName + "包，dataSeq="
                        + honData.getHdr().getDataSeq() + ", accepted=" + accepted);
            }
        } catch (IOException e) {
            // A failed TUN write is not acknowledged as delivered.  The
            // arrival ACK may already have been sent and remains independent.
            if (Output.showPacketDetail) {
                System.out.println("ETA V2写入TUN失败: " + e.getMessage());
            }
        }
    }

    private void sendEtaV2ReceiveAck(HonData honData, EtaV2DeliveryAckContext context) {
        HonHdr ackHdr = new HonHdr(PacketAttribute.packetType.ACKPKG,
                context.getPathNum(), HonHdr.ETA_V2_PROBE_MAGIC,
                HonHdr.ETA_V2_PATH_SEQ, honData.getHdr().getDataSeq(),
                context.getConnSeq(), context.getGroupId());
        sendAckPacket(ackHdr, new byte[0], context);
    }

    private void sendEtaV2DeliveryAck(EtaV2UplinkSequenceSortRecv.DeliveryEvent event) {
        EtaV2DeliveryAckContext context = event.getContext();
        EtaV2UplinkSequenceSortRecv.Feedback feedback = event.getFeedback();
        byte[] payload = EtaV2AckCodec.encode(feedback.nextExpectedSeq,
                feedback.reorderQueueLength, feedback.oldestGapWaitMs);
        HonHdr ackHdr = new HonHdr(PacketAttribute.packetType.DELIVERY_ACK,
                context.getPathNum(), HonHdr.ETA_V2_PROBE_MAGIC,
                HonHdr.ETA_V2_PATH_SEQ, event.getDataSeq(),
                context.getConnSeq(), context.getGroupId());
        sendAckPacket(ackHdr, payload, context);
    }

    private void sendAckPacket(HonHdr ackHdr, byte[] payload,
                               EtaV2DeliveryAckContext context) {
        try {
            DatagramChannel channel = context.getChannel();
            if (channel.isOpen()) {
                channel.send(ByteBuffer.wrap(new HonData(ackHdr, payload).toByteArray()),
                        context.getDestination());
            }
        } catch (IOException e) {
            if (Output.showPacketDetail) {
                System.out.println("发送ETA V2 ACK失败: " + e.getMessage());
            }
        }
    }

    private static InetSocketAddress copyAddress(SocketAddress address) {
        if (!(address instanceof InetSocketAddress)) {
            return null;
        }
        InetSocketAddress value = (InetSocketAddress) address;
        return value.isUnresolved()
                ? new InetSocketAddress(value.getHostString(), value.getPort())
                : new InetSocketAddress(value.getAddress(), value.getPort());
    }

    private void handleData(HonData honData, MappingTable map, String pathName) {
        try {
            handleException_RecvNum(honData, map);
            map.getLinkMsg().time_receive = System.currentTimeMillis();

            if (!isRepeat(honData, map)) {
                map.getLinkMsg().dataCount.getAndIncrement();
                map.getLinkMsg().time_accpeted = System.currentTimeMillis();

                if (map.getLinkMsg().startTime == 0) {
                    map.getLinkMsg().startTime = honData.getHdr().getTimeStamp();
                }

                if (Output.showPacketDetail)
                    System.out.println("Uplink_realData: " + HexUtil.byteToHex(honData.getData()));

                // 发送上行 ACK 反馈给 Client
                sendUplinkAck(honData, map);

                // 根据 groupId 决定处理方式
                int groupId = honData.getHdr().getGroupId();
                if (groupId < 0) {
                    // 无 groupId，直接写入 TUN
                    ByteBuffer writeBuffer = Util.byte2Byffer(honData.getData());
                    if (Output.showPacketDetail) {
                        System.out.println("Uplink_tun: " + HexUtil.byteToHex(Util.buffer2byte(writeBuffer)));
                    }
                    ProxyServer.getTun().write(writeBuffer);
                } else {
                    // 有 groupId，通过排序组件处理（从 LinkMsg 获取，每个客户端独立）
                    UplinkSequenceSortRecv sortRecv = map.getLinkMsg().getUplinkSortRecv();
                    String pathName2 = UplinkSequenceSortRecv.getPathName(honData.getHdr().getPathNum());
                    sortRecv.put(honData, pathName2);
                }

                if (Output.showPacketDelay) {
                    DelayCount.printDelay(DelayCount.getNanoDelay(timeUplinkRecv), DelayCount.Type.uplink);
                }

                totalTime = (System.nanoTime() - map.getLinkMsg().startTime) / 1e6;
                if (Output.showUplinkSendMsg)
                    System.out.println("收到" + pathName + "包，dataSeq=" + honData.getHdr().getDataSeq() +
                            ", groupId=" + groupId + ", 总数：" + map.getLinkMsg().dataCount + ", 耗时：" + totalTime + "ms");
            }

        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /**
     * Bitmap V2 deliberately resolves the logical path from the outer UDP
     * tuple before looking at the inner IP packet.  The legacy branch above is
     * intentionally left unchanged for comparison experiments.
     */
    private void handleBitmapData(HonData honData, SocketAddress socketAddress) {
        if (!(socketAddress instanceof java.net.InetSocketAddress)) {
            return;
        }
        java.net.InetSocketAddress source = (java.net.InetSocketAddress) socketAddress;
        HonHdr hdr = honData.getHdr();
        MappingTable map = MappingTable.resolveOuter(hdr.getConnSeq(), hdr.getPathNum(), source);
        if (map == null) {
            droppedBitmapOuter++;
            if (droppedBitmapOuter == 1 || droppedBitmapOuter % 256 == 0) {
                System.out.println("Drop unknown Bitmap V2 outer tuple: connSeq=" + hdr.getConnSeq()
                        + ", path=" + hdr.getPathNum() + ", source=" + source
                        + ", count=" + droppedBitmapOuter);
            }
            return;
        }
        map.touchOuter(source);

        byte[] payload = honData.getData();
        boolean valid = BitmapPayloadValidator.isValidIpv4(payload, map.getMappedIP());
        BitmapAckState.AcceptResult result = map.getLinkMsg().getBitmapAckState()
                .accept(hdr.getDataSeq(), !valid);
        if (result.getSnapshot().getEchoSeq() == 0 && hdr.getDataSeq() > 0) {
            // The state snapshot is immutable; the batcher generates the
            // final snapshot with the explicit trigger sequence below.
        }

        if (result.isFirstSeen()) {
            try {
                if (valid) {
                    InetAddress dst = BitmapPayloadValidator.destination(payload);
                    if (dst != null) {
                        map.getLinkMsg().dstIP = dst;
                    }
                }
                // Bitmap has its own bounded reorderer. A null payload is a
                // consumed tombstone and advances the delivery sequence.
                map.getLinkMsg().getBitmapUplinkSortRecv().put(
                        hdr.getDataSeq(), valid ? payload : null);
                if (valid) {
                    map.getLinkMsg().dataCount.incrementAndGet();
                }
                map.getLinkMsg().time_accpeted = System.currentTimeMillis();
                if (map.getLinkMsg().startTime == 0) {
                    map.getLinkMsg().startTime = hdr.getTimeStamp();
                }
            } catch (IOException e) {
                // Do not positively acknowledge a valid packet that never
                // reached TUN; a later retransmission must be accepted again.
                map.getLinkMsg().getBitmapAckState().rollbackFirstSeen(hdr.getDataSeq());
                e.printStackTrace();
                return;
            }
        }

        map.getLinkMsg().time_receive = System.currentTimeMillis();
        BitmapAckBatcher batcher = map.getLinkMsg().getBitmapAckBatcher(this::flushBitmapAck);
        boolean outOfWindow = (result.getSnapshot().getFlags()
                & BitmapWireCodec.FLAG_OUT_OF_WINDOW) != 0;
        // A newly received slow-path packet may already be below the rotating
        // bitmap. It must be echoed immediately; otherwise batching would echo
        // only the last such packet and the rest would be retransmitted despite
        // already being present at the proxy.
        boolean belowBitmap = result.isFirstSeen()
                && hdr.getDataSeq() < result.getSnapshot().getWindowBase();
        boolean immediate = result.isDuplicate() || result.isOldSequence()
                || outOfWindow || belowBitmap;
        int ackEchoSeq = outOfWindow ? 0 : hdr.getDataSeq();
        BitmapAckBatcher.AckTarget target = new BitmapAckBatcher.AckTarget(
                recvChannel, source, hdr.getPathNum(), ackEchoSeq, hdr.getConnSeq());
        batcher.onPacket(result.isFirstSeen(), immediate, target, System.nanoTime());
    }

    private void flushBitmapAck(BitmapAckState state, BitmapAckBatcher.AckTarget target,
                                long echoReceiveNano, int echoSeq) {
        if (target == null || !target.getChannel().isOpen()) {
            return;
        }
        BitmapAckState.Snapshot snapshot = state.snapshot(
                echoSeq, System.nanoTime(), echoReceiveNano);
        HonHdr ackHdr = new HonHdr(PacketAttribute.packetType.ACKPKG,
                target.getPathNum(), BitmapWireCodec.MAGIC,
                BitmapWireCodec.HEADER_PATH_SEQ, echoSeq,
                target.getConnSeq(), -1);
        try {
            target.getChannel().send(ByteBuffer.wrap(new HonData(
                    ackHdr, BitmapWireCodec.encodeAck(snapshot)).toByteArray()),
                    target.getAddress());
        } catch (IOException e) {
            if (Output.showPacketDetail) {
                System.out.println("发送Bitmap V2 ACK失败: " + e.getMessage());
            }
        }
    }

    /**
     * 发送上行 ACK 反馈给 Client
     */
    private void sendUplinkAck(HonData honData, MappingTable map) {
        HonHdr ackHdr = new HonHdr(
            PacketAttribute.packetType.ACKPKG,
            HonHdr.isD2dPath(honData.getHdr().getPathNum()) ? honData.getHdr().getPathNum() : pathNum,
            1, 1,
            honData.getHdr().getDataSeq(),
            map.getConnSeq(),
            honData.getHdr().getGroupId()
        );
        ByteBuffer ackBuffer = ByteBuffer.wrap(new HonData(ackHdr, new byte[0]).toByteArray());
        try {
            recvChannel.send(ackBuffer, map.getOrigAddr());
        } catch (Exception e) {
            // ACK 发送失败不影响主流程
            if (Output.showPacketDetail) {
                System.out.println("发送上行ACK失败: " + e.getMessage());
            }
        }
    }

    private void handleLink(HonData honData, String pathName) {
        String connID = new String(honData.getData());

        if (MappingTable.addrMap.get(connID) == null) {
            InetAddress mappedIP = MappingTable.getIdleAddr();
            MappingTable.addrMap.put(connID, mappedIP);
            System.out.println("更新哈希表，映射表项为：" + MappingTable.addrMap.entrySet());
        }

        // 回传一个 LINK 包
        byte[] sendData = MappingTable.addrMap.get(connID).getAddress();
        ByteBuffer sendBuffer = ByteBuffer.wrap(new HonData(honData.getHdr(), sendData).toByteArray());
        MappingTable map = MappingTable.update(byteBuffer, socketAddress);

        if (map != null) {
            try {
                recvChannel.send(sendBuffer, map.getOrigAddr());
            } catch (IOException e) {
                e.printStackTrace();
            }
        } else {
            System.out.println("Link Error");
        }
    }

    private void handleRequestLink(HonData honData) {
        String connID = new String(honData.getData());
        String addr = "10.0.0" + honData.getHdr().getDataSeq();
        try {
            MappingTable.addrMap.put(connID, InetAddress.getByName(addr));
            System.out.println("更新哈希表，映射表项为：" + MappingTable.addrMap.entrySet());
        } catch (UnknownHostException e) {
            e.printStackTrace();
        }
    }

    private void handleFin(MappingTable map, String pathName) {
        totalTime = (System.nanoTime() - map.getLinkMsg().startTime) / 1e6;
        System.out.println("收到" + pathName + "的Fin包，收到的数据包总数为：" + map.getLinkMsg().dataCount + ",总耗时为：" + totalTime);
    }

    private void handleNak(HonData honData, MappingTable map) {
        if (honData.getHdr().getType() == PacketAttribute.packetType.NAKPKG)
            map.getLinkMsg().refreshRcvNum();
    }

    private void handleAck() {
        if (isWifi) {
            Downlink.getInstance().wifiPkgRecvCount.incrementAndGet();
        } else {
            Downlink.getInstance().cellularPkgRecvCount.incrementAndGet();
        }
    }

    private void handleException_RecvNum(HonData honData, MappingTable map) {
        handleNak(honData, map);
        if (map.getLinkMsg().time_receive - map.getLinkMsg().time_accpeted > 3000) {
            refreshCount++;
        } else {
            refreshCount = 0;
        }
        if (refreshCount > 5) {
            map.getLinkMsg().refreshRcvNum();
            refreshCount = 0;
        }
    }

    private void checkLink(MappingTable map, String pathName) {
        InetAddress mappedIP = map.getMappedIP();
        if (MappingTable.isMappedIP(mappedIP)) {
            int number = Integer.parseInt(mappedIP.getHostAddress().split("\\.")[3]);
            if (number >= MappingTable.addrPool.length) {
                return;
            }
            if (!MappingTable.addrPool[number]) {
                System.out.println("发现未被记录的映射地址： 10.0.0." + number);
                MappingTable.addrPool[number] = true;
                HonHdr hdr = new HonHdr(PacketAttribute.packetType.RELINK, map.getPathNum(),
                        1, 1, number, map.getConnSeq(), -1);
                HonData sendData = new HonData(hdr, new byte[5]);
                ByteBuffer sendBuffer = ByteBuffer.wrap(sendData.toByteArray());
                try {
                    recvChannel.send(sendBuffer, map.getOrigAddr());
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
    }

    private synchronized boolean isRepeat(HonData honData, MappingTable map) {
        int dataSeq = honData.getHdr().getDataSeq();
        if (!map.getLinkMsg().receeNum[dataSeq]) {
            map.getLinkMsg().receeNum[dataSeq] = true;
            return false;
        }
        return true;
    }
}
