package com.neu.speedtest;

import android.net.Network;
import android.net.TrafficStats;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.BitSet;
import java.util.concurrent.atomic.AtomicBoolean;

final class SpeedTestClient {
    interface Progress {
        void update(long bytes, long elapsedMs);
    }

    private final AtomicBoolean cancelled = new AtomicBoolean();
    private volatile Socket activeTcp;
    private volatile DatagramSocket activeUdp;
    private final File workDir;

    SpeedTestClient(File workDir) {
        this.workDir = workDir;
        if (workDir != null) workDir.mkdirs();
    }

    void stop() {
        cancelled.set(true);
        closeQuietly(activeTcp);
        if (activeUdp != null) activeUdp.close();
    }

    SpeedTestResult runTcp(String host, int port, boolean upload, int totalBytes,
                           int blockSize, int uploadLimitMbps, Network network,
                           Progress progress) throws IOException {
        cancelled.set(false);
        Socket socket = new Socket();
        activeTcp = socket;
        socket.setSendBufferSize(1024 * 1024);
        socket.setReceiveBufferSize(1024 * 1024);
        socket.setTcpNoDelay(true);
        if (network != null) network.bindSocket(socket);
        socket.connect(new InetSocketAddress(host, port), 8000);
        socket.setSoTimeout(300000);
        try {
            return upload
                    ? protocolTcpUpload(socket, totalBytes, blockSize, uploadLimitMbps, progress)
                    : protocolTcpDownload(socket, totalBytes, blockSize, progress);
        } finally {
            closeQuietly(socket);
            activeTcp = null;
        }
    }

    private SpeedTestResult protocolTcpUpload(Socket socket, int totalBytes, int blockSize,
                                              int uploadLimitMbps, Progress progress) throws IOException {
        File source = createTestFile(totalBytes, blockSize);
        try (DataOutputStream out = new DataOutputStream(
                     new BufferedOutputStream(socket.getOutputStream(), 256 * 1024));
             DataInputStream in = new DataInputStream(
                     new BufferedInputStream(socket.getInputStream(), 64 * 1024));
             BufferedInputStream fileIn = new BufferedInputStream(
                     new FileInputStream(source), 256 * 1024)) {
            out.writeUTF(SpeedTestProtocol.TCP_MAGIC);
            out.writeByte(SpeedTestProtocol.UPLOAD);
            out.writeLong(totalBytes);
            out.writeInt(blockSize);
            out.flush();
            if (in.readUnsignedByte() != 1) throw new IOException("Server rejected test");

            byte[] data = new byte[Math.max(1024, Math.min(1024 * 1024, blockSize))];
            long bytes = 0;
            long packets = 0;
            long started = System.nanoTime();
            long nicTxStarted = uidTxBytes();
            long lastProgress = started;
            UploadPacer pacer = new UploadPacer(uploadLimitMbps, started);
            int read;
            while (!cancelled.get() && (read = fileIn.read(data)) != -1) {
                pacer.await(bytes + read);
                out.write(data, 0, read);
                bytes += read;
                packets++;
                long now = System.nanoTime();
                if (now - lastProgress >= 250_000_000L) {
                    progress.update(bytes, nanosToMs(now - started));
                    lastProgress = now;
                }
            }
            out.flush();
            if (cancelled.get()) throw new IOException("Test cancelled");
            long serverBytes = in.readLong();
            long serverPackets = in.readLong();
            long serverElapsed = in.readLong();
            progress.update(serverBytes, serverElapsed);
            return withNicTx(new SpeedTestResult("TCP FILE", "UPLOAD", serverBytes,
                    serverPackets, serverElapsed, 0, true), nicTxStarted, started);
        } finally {
            source.delete();
        }
    }
    private SpeedTestResult protocolTcpDownload(Socket socket, int requestedBytes,
                                                int requestedBlockSize, Progress progress)
            throws IOException {
        File target = new File(workDir, "download-" + System.currentTimeMillis() + ".bin");
        try (DataOutputStream out = new DataOutputStream(
                     new BufferedOutputStream(socket.getOutputStream(), 64 * 1024));
             DataInputStream in = new DataInputStream(
                     new BufferedInputStream(socket.getInputStream(), 256 * 1024));
             BufferedOutputStream fileOut = new BufferedOutputStream(
                     new FileOutputStream(target), 256 * 1024)) {
            out.writeUTF(SpeedTestProtocol.TCP_MAGIC);
            out.writeByte(SpeedTestProtocol.DOWNLOAD);
            out.writeLong(requestedBytes);
            out.writeInt(requestedBlockSize);
            out.flush();
            if (in.readUnsignedByte() != 1) throw new IOException("Server rejected test");
            long totalBytes = in.readLong();
            int blockSize = in.readInt();

            byte[] data = new byte[Math.max(1024, blockSize)];
            long bytes = 0;
            long packets = 0;
            long started = System.nanoTime();
            long lastProgress = started;
            while (!cancelled.get() && bytes < totalBytes) {
                int read = in.read(data, 0, (int) Math.min(data.length, totalBytes - bytes));
                if (read < 0) throw new EOFException("Download ended early");
                fileOut.write(data, 0, read);
                bytes += read;
                packets++;
                long now = System.nanoTime();
                if (now - lastProgress >= 250_000_000L) {
                    progress.update(bytes, nanosToMs(now - started));
                    lastProgress = now;
                }
            }
            fileOut.flush();
            long elapsed = nanosToMs(System.nanoTime() - started);
            progress.update(bytes, elapsed);
            if (cancelled.get()) throw new IOException("Test cancelled");
            return new SpeedTestResult("TCP FILE\n" + target.getAbsolutePath(), "DOWNLOAD", bytes, packets,
                    elapsed, 0, true);
        }
    }
    SpeedTestResult runUdp(String host, int port, boolean upload, int totalBytes,
                           int packetBytes, int uploadLimitMbps, Network network, Progress progress)
            throws IOException {
        cancelled.set(false);
        InetAddress address = network == null
                ? InetAddress.getByName(host) : network.getByName(host);
        DatagramSocket socket = new DatagramSocket(null);
        activeUdp = socket;
        socket.setReuseAddress(true);
        socket.bind(new InetSocketAddress(0));
        if (network != null) network.bindSocket(socket);
        socket.connect(address, port);
        socket.setSendBufferSize(1024 * 1024);
        socket.setReceiveBufferSize(1024 * 1024);
        socket.setSoTimeout(1000);
        int session = (int) (System.nanoTime() ^ System.currentTimeMillis());
        int safePacketBytes = Math.max(SpeedTestProtocol.UDP_HEADER_BYTES,
                Math.min(60000, packetBytes));
        int totalPackets = Math.max(1, (totalBytes + safePacketBytes - 1) / safePacketBytes);
        try {
            for (int i = 0; i < 3; i++) {
                sendUdp(socket, SpeedTestProtocol.udpPacket(session,
                        SpeedTestProtocol.UDP_START,
                        upload ? SpeedTestProtocol.UPLOAD : SpeedTestProtocol.DOWNLOAD,
                        0, totalPackets, safePacketBytes));
            }
            return upload
                    ? udpUpload(socket, session, totalPackets, safePacketBytes, uploadLimitMbps, progress)
                    : udpDownload(socket, session, totalPackets, progress);
        } finally {
            socket.close();
            activeUdp = null;
        }
    }

    private SpeedTestResult udpUpload(DatagramSocket socket, int session, int totalPackets,
                                      int packetBytes, int uploadLimitMbps,
                                      Progress progress) throws IOException {
        long bytes = 0;
        int seq = 0;
        long started = System.nanoTime();
        long nicTxStarted = uidTxBytes();
        long lastProgress = started;
        UploadPacer pacer = new UploadPacer(uploadLimitMbps, started);
        while (!cancelled.get() && seq < totalPackets) {
            pacer.await(bytes + packetBytes);
            sendUdp(socket, SpeedTestProtocol.udpPacket(session, SpeedTestProtocol.UDP_DATA,
                    SpeedTestProtocol.UPLOAD, seq++, totalPackets, packetBytes));
            bytes += packetBytes;
            long now = System.nanoTime();
            if (now - lastProgress >= 500_000_000L) {
                progress.update(bytes, nanosToMs(now - started));
                lastProgress = now;
            }
        }
        for (int i = 0; i < 3; i++) {
            sendUdp(socket, SpeedTestProtocol.udpPacket(session, SpeedTestProtocol.UDP_END,
                    SpeedTestProtocol.UPLOAD, seq, totalPackets, packetBytes));
        }
        SpeedTestProtocol.UdpResult result = receiveUdpResult(socket, session, 5000);
        if (result != null) {
            return withNicTx(new SpeedTestResult("UDP SPT2", "UPLOAD", result.bytes,
                    result.packets, result.elapsedMs,
                    Math.max(0, seq - result.packets), true), nicTxStarted, started);
        }
        long elapsed = nanosToMs(System.nanoTime() - started);
        return withNicTx(new SpeedTestResult("UDP SPT2", "UPLOAD", bytes, seq,
                elapsed, 0, false), nicTxStarted, started);
    }

    private SpeedTestResult udpDownload(DatagramSocket socket, int session, int totalPackets,
                                        Progress progress) throws IOException {
        byte[] data = new byte[65535];
        DatagramPacket packet = new DatagramPacket(data, data.length);
        BitSet received = new BitSet();
        long bytes = 0;
        int highestSeq = -1;
        long started = System.nanoTime();
        long deadline = started + 300_000_000_000L;
        long lastProgress = started;
        SpeedTestProtocol.UdpResult serverResult = null;
        while (!cancelled.get() && System.nanoTime() < deadline) {
            try {
                packet.setLength(data.length);
                socket.receive(packet);
            } catch (SocketTimeoutException e) {
                continue;
            }
            SpeedTestProtocol.UdpHeader header =
                    SpeedTestProtocol.readUdpHeader(data, packet.getLength());
            if (header == null || header.session != session) continue;
            if (header.type == SpeedTestProtocol.UDP_RESULT) {
                serverResult = SpeedTestProtocol.readUdpResult(data, packet.getLength());
                break;
            }
            if (header.type == SpeedTestProtocol.UDP_DATA && !received.get(header.seq)) {
                received.set(header.seq);
                highestSeq = Math.max(highestSeq, header.seq);
                bytes += packet.getLength();
            }
            long now = System.nanoTime();
            if (now - lastProgress >= 500_000_000L) {
                progress.update(bytes, nanosToMs(now - started));
                lastProgress = now;
            }
        }
        long elapsed = nanosToMs(System.nanoTime() - started);
        long expected = serverResult == null ? highestSeq + 1L : serverResult.packets;
        long lost = Math.max(0L, expected - received.cardinality());
        return new SpeedTestResult("UDP SPT2", "DOWNLOAD", bytes,
                received.cardinality(), elapsed, lost, true);
    }

    private SpeedTestProtocol.UdpResult receiveUdpResult(DatagramSocket socket,
                                                         int session, int timeoutMs)
            throws IOException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        byte[] data = new byte[256];
        DatagramPacket packet = new DatagramPacket(data, data.length);
        while (System.currentTimeMillis() < deadline && !cancelled.get()) {
            try {
                packet.setLength(data.length);
                socket.receive(packet);
            } catch (SocketTimeoutException e) {
                continue;
            }
            SpeedTestProtocol.UdpHeader header =
                    SpeedTestProtocol.readUdpHeader(data, packet.getLength());
            if (header != null && header.session == session
                    && header.type == SpeedTestProtocol.UDP_RESULT) {
                return SpeedTestProtocol.readUdpResult(data, packet.getLength());
            }
        }
        return null;
    }

    private static void sendUdp(DatagramSocket socket, ByteBuffer buffer) throws IOException {
        DatagramPacket packet = new DatagramPacket(buffer.array(), buffer.remaining());
        socket.send(packet);
    }

    private File createTestFile(int totalBytes, int blockSize) throws IOException {
        File file = File.createTempFile("upload-", ".bin", workDir);
        byte[] data = payload(blockSize);
        int remaining = totalBytes;
        try (BufferedOutputStream out = new BufferedOutputStream(
                new FileOutputStream(file), 256 * 1024)) {
            while (remaining > 0) {
                int count = Math.min(remaining, data.length);
                out.write(data, 0, count);
                remaining -= count;
            }
        }
        return file;
    }
    private static byte[] payload(int blockSize) {
        byte[] data = new byte[Math.max(1024, Math.min(1024 * 1024, blockSize))];
        int value = 0x13579BDF;
        for (int i = 0; i < data.length; i++) {
            value = value * 1103515245 + 12345;
            data[i] = (byte) (value >>> 24);
        }
        return data;
    }

    private static long uidTxBytes() {
        long value = TrafficStats.getUidTxBytes(android.os.Process.myUid());
        return value == TrafficStats.UNSUPPORTED ? -1 : value;
    }

    private static SpeedTestResult withNicTx(SpeedTestResult result,
                                             long startedBytes,
                                             long startedNanos) {
        long finishedBytes = uidTxBytes();
        if (startedBytes < 0 || finishedBytes < startedBytes) return result;
        return result.withNicTx(finishedBytes - startedBytes,
                nanosToMs(System.nanoTime() - startedNanos));
    }
    private static final class UploadPacer {
        private final int limitMbps;
        private final long startedNanos;

        UploadPacer(int limitMbps, long startedNanos) {
            this.limitMbps = Math.max(0, limitMbps);
            this.startedNanos = startedNanos;
        }

        void await(long bytesAfterWrite) throws IOException {
            if (limitMbps == 0) return;
            long targetElapsed = (long) (bytesAfterWrite * 8000.0 / limitMbps);
            while (true) {
                long remaining = startedNanos + targetElapsed - System.nanoTime();
                if (remaining <= 0) return;
                try {
                    long millis = remaining / 1_000_000L;
                    int nanos = (int) (remaining % 1_000_000L);
                    Thread.sleep(millis, nanos);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Upload pacing interrupted", e);
                }
            }
        }
    }
    private static long nanosToMs(long nanos) {
        return Math.max(1L, nanos / 1_000_000L);
    }

    private static void closeQuietly(Socket socket) {
        if (socket == null) return;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}

