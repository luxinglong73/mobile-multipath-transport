package com.neu.acceleration.mesh;

import android.util.Log;

import com.neu.acceleration.d2d.RelaySessionRegistry;
import com.neu.acceleration.d2d.RelayTrafficRecorder;
import com.neu.acceleration.d2d.RelayTrafficStats;
import com.neu.entities.HonData;
import com.ustadmobile.mesh.vnet.AndroidVirtualNode;

import java.io.BufferedOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MeshRelayDownlinkSendRunnable implements Runnable {
    private static final String TAG = "MeshRelayDownlink";
    private static final int D2D_PORT = 18899;
    private static final int FAIR_QUANTUM = 32;
    private static final int MAX_BATCH = 64;
    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int SOCKET_BUFFER_SIZE = 131072;

    private final AndroidVirtualNode node;
    private final RelaySessionRegistry registry;
    private final RelayTrafficRecorder trafficRecorder;
    private final Map<Integer, ConnectionState> connections = new HashMap<>();
    private volatile boolean running = true;
    private long sentPackets;

    public MeshRelayDownlinkSendRunnable(AndroidVirtualNode node, RelaySessionRegistry registry) {
        this(node, registry, RelayTrafficStats.shared());
    }

    MeshRelayDownlinkSendRunnable(AndroidVirtualNode node, RelaySessionRegistry registry,
                                  RelayTrafficRecorder trafficRecorder) {
        this.node = node;
        this.registry = registry;
        this.trafficRecorder = trafficRecorder;
    }

    @Override
    public void run() {
        try {
            while (running && !Thread.currentThread().isInterrupted()) {
                registry.awaitDownlinkData(1000);
                List<RelaySessionRegistry.RoutedPacket> packets =
                        registry.drainDownlinkFair(FAIR_QUANTUM, MAX_BATCH);
                sendRoutedPackets(packets);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            closeAll();
        }
    }

    private void sendRoutedPackets(List<RelaySessionRegistry.RoutedPacket> packets)
            throws InterruptedException {
        int index = 0;
        while (index < packets.size() && running) {
            RelaySessionRegistry.RelaySession session = packets.get(index).getSession();
            List<RelaySessionRegistry.RoutedPacket> sessionBatch = new ArrayList<>();
            while (index < packets.size()
                    && packets.get(index).getSession().getConnSeq() == session.getConnSeq()) {
                sessionBatch.add(packets.get(index++));
            }
            try {
                ConnectionState connection = getOrCreateConnection(session);
                for (RelaySessionRegistry.RoutedPacket routed : sessionBatch) {
                    writeFrame(connection.output, routed.getPacket());
                }
                connection.output.flush();
                for (RelaySessionRegistry.RoutedPacket routed : sessionBatch) {
                    HonData packet = routed.getPacket();
                    trafficRecorder.record(RelayTrafficStats.Leg.D2D_DOWNLINK_SENT,
                            packet, RelayTrafficStats.wireBytes(packet), true);
                }
                sentPackets += sessionBatch.size();
            } catch (Exception e) {
                Log.w(TAG, "D2D downlink send failed for connSeq=" + session.getConnSeq(), e);
                registry.requeueDownlink(sessionBatch);
                closeConnection(session.getConnSeq());
                Thread.sleep(100);
            }
        }
    }

    private ConnectionState getOrCreateConnection(RelaySessionRegistry.RelaySession session)
            throws Exception {
        ConnectionState current = connections.get(session.getConnSeq());
        if (current != null && current.virtualAddress == session.getVirtualAddress()
                && current.socket.isConnected() && !current.socket.isClosed()) {
            return current;
        }
        closeConnection(session.getConnSeq());

        InetAddress neighbor = intToInet(session.getVirtualAddress());
        Socket socket = node.getSocketFactory().createSocket();
        socket.connect(new InetSocketAddress(neighbor, D2D_PORT), CONNECT_TIMEOUT_MS);
        socket.setTcpNoDelay(true);
        socket.setKeepAlive(true);
        socket.setSendBufferSize(SOCKET_BUFFER_SIZE);
        ConnectionState created = new ConnectionState(session.getVirtualAddress(), socket,
                new BufferedOutputStream(socket.getOutputStream(), 65536));
        connections.put(session.getConnSeq(), created);
        return created;
    }

    private void writeFrame(BufferedOutputStream output, HonData packet) throws Exception {
        byte[] payload = packet.toByteArray();
        if (payload.length > 0xffff) {
            throw new IllegalArgumentException("D2D frame is too large: " + payload.length);
        }
        output.write(ByteBuffer.allocate(2).putShort((short) payload.length).array());
        output.write(payload);
    }

    public void stop() {
        running = false;
        closeAll();
    }

    public long getSentPackets() {
        return sentPackets;
    }

    private void closeConnection(int connSeq) {
        ConnectionState state = connections.remove(connSeq);
        if (state != null) {
            try {
                state.socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void closeAll() {
        for (ConnectionState state : connections.values()) {
            try {
                state.socket.close();
            } catch (Exception ignored) {
            }
        }
        connections.clear();
    }

    private static InetAddress intToInet(int address) throws Exception {
        return InetAddress.getByAddress(new byte[]{
                (byte) ((address >> 24) & 0xff),
                (byte) ((address >> 16) & 0xff),
                (byte) ((address >> 8) & 0xff),
                (byte) (address & 0xff)
        });
    }

    private static final class ConnectionState {
        private final int virtualAddress;
        private final Socket socket;
        private final BufferedOutputStream output;

        private ConnectionState(int virtualAddress, Socket socket, BufferedOutputStream output) {
            this.virtualAddress = virtualAddress;
            this.socket = socket;
            this.output = output;
        }
    }
}
