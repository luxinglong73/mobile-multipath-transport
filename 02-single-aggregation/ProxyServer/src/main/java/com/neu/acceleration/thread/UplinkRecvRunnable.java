package com.neu.acceleration.thread;

import com.neu.entities.*;
import com.neu.acceleration.debug.ProxyUplinkTrafficMonitor;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.charset.StandardCharsets;

public class UplinkRecvRunnable implements Runnable {
    private final byte pathNum;
    private final DatagramChannel channel;
    private final ProxyUplinkTrafficMonitor monitor = ProxyUplinkTrafficMonitor.getInstance();

    public UplinkRecvRunnable(byte pathNum) {
        this(pathNum, pathNum == HonHdr.PATH_WIFI ? MyProxySocket.getWifiChannel() : MyProxySocket.getLteChannel());
    }
    public UplinkRecvRunnable(byte pathNum, DatagramChannel channel) {
        this.pathNum = pathNum;
        this.channel = channel;
    }
    public void run() {
        ByteBuffer buffer = ByteBuffer.allocate(PacketAttribute.BUF_LENGTH);
        while (!Thread.currentThread().isInterrupted() && channel.isOpen()) {
            try {
                buffer.clear();
                SocketAddress origin = channel.receive(buffer);
                if (origin == null || buffer.position() < 26) continue;
                byte[] wire = new byte[buffer.position()];
                buffer.flip(); buffer.get(wire);
                HonData packet = new HonData(wire);
                HonHdr hdr = packet.getHdr();
                if (hdr.getType() == null || hdr.getPathNum() != pathNum) continue;
                monitor.recordReceive(pathNum, packet, wire.length);
                if (hdr.getType() == PacketAttribute.packetType.LINK) {
                    if (packet.getData().length == 0 || packet.getData().length > 256) continue;
                    MappingTable map = MappingTable.link(new String(packet.getData(), StandardCharsets.UTF_8), hdr, (InetSocketAddress) origin);
                    if (map != null) channel.send(ByteBuffer.wrap(new HonData(hdr, map.getMappedIP().getAddress()).toByteArray()), origin);
                    continue;
                }
                if (hdr.getType() != PacketAttribute.packetType.DATAPKG && hdr.getType() != PacketAttribute.packetType.RETRANS) continue;
                MappingTable map;
                synchronized (MappingTable.class) {
                    if (!MappingTable.acceptsSession(packet)) continue;
                    map = MappingTable.update(ByteBuffer.wrap(wire), origin);
                }
                if (map == null) continue;
                LinkMsg link = map.getLinkMsg();
                synchronized (link) {
                    final int session = hdr.getConnSeq();
                    if (session != link.getSession()) continue;
                    // ACK echoes the physical path and timestamp even for a duplicate.
                    HonHdr ack = new HonHdr(hdr.toByteArray());
                    ack.setType(PacketAttribute.packetType.ACKPKG);
                    try { monitor.recordAckSent(pathNum, channel.send(ByteBuffer.wrap(ack.toByteArray()), origin)); }
                    catch (IOException e) { monitor.recordAckFailure(pathNum); }
                    if (link.markReceived(hdr.getDataSeq())) { monitor.recordDuplicate(pathNum); continue; }
                    monitor.recordAccepted(pathNum, packet.getData().length);
                    link.dataCount.incrementAndGet();
                    link.time_receive = System.currentTimeMillis();
                    link.reorderBuffer.setDeliverCallback(entry -> {
                        monitor.recordReorderDelivered(entry.getValue().length);
                        UplinkTunWriter.getInstance().submit(entry.getKey(), entry.getValue(), link, session);
                    });
                    monitor.recordReorderAccepted(packet.getData().length);
                    link.reorderBuffer.addAndDeliver(hdr.getDataSeq(), packet.getData());
                }
            } catch (IOException | IllegalArgumentException e) {
                if (!channel.isOpen()) break;
                System.err.println("Uplink path " + pathNum + ": " + e);
            }
        }
    }
}
