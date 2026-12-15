import java.io.PrintWriter;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.BitSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Companion server for NetworkSpeedTest.
 *
 * Compile: javac SpeedTestServer.java
 * Run:     java SpeedTestServer [tcpPort] [udpPort]
 * Default: TCP 17779, UDP 17778
 */
public final class SpeedTestServer {
    private static final String TCP_MAGIC = "SPT2";
    private static final int UDP_MAGIC = 0x53505432;
    private static final byte UPLOAD = 1;
    private static final byte DOWNLOAD = 2;
    private static final byte UDP_START = 1;
    private static final byte UDP_DATA = 2;
    private static final byte UDP_END = 3;
    private static final byte UDP_RESULT = 4;
    private static final int UDP_HEADER = 24;
    private static final int DEFAULT_BLOCK = 64 * 1024;
    private static final long SAMPLE_INTERVAL_NANOS = 250_000_000L;

    private final int tcpPort;
    private final int udpPort;
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private final File uploadDir = new File("uploads");
    private final File resultDir = new File("speed-results");
    private final Map<Integer, UdpSession> udpSessions = new ConcurrentHashMap<>();

    private SpeedTestServer(int tcpPort, int udpPort) {
        this.tcpPort = tcpPort;
        this.udpPort = udpPort;
        uploadDir.mkdirs();
        resultDir.mkdirs();
    }

    private void start() {
        workers.execute(this::runTcp);
        workers.execute(this::runUdp);
        System.out.println("SpeedTestServer listening on 0.0.0.0: TCP=" + tcpPort + ", UDP=" + udpPort);
        System.out.println("Temporary uploads: " + uploadDir.getAbsolutePath());
        System.out.println("Speed results: " + resultDir.getAbsolutePath());
    }

    private void runTcp() {
        try (ServerSocket server = new ServerSocket()) {
            server.setReceiveBufferSize(1024 * 1024);
            server.bind(new InetSocketAddress("0.0.0.0", tcpPort));
            while (!Thread.currentThread().isInterrupted()) {
                Socket socket = server.accept();
                workers.execute(() -> handleTcp(socket));
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private void handleTcp(Socket socket) {
        String peer = String.valueOf(socket.getRemoteSocketAddress());
        try (Socket client = socket;
             DataInputStream in = new DataInputStream(
                     new BufferedInputStream(client.getInputStream(), 256 * 1024));
             DataOutputStream out = new DataOutputStream(
                     new BufferedOutputStream(client.getOutputStream(), 256 * 1024))) {
            client.setReceiveBufferSize(1024 * 1024);
            client.setSendBufferSize(1024 * 1024);
            if (!TCP_MAGIC.equals(in.readUTF())) throw new IOException("Client/server protocol mismatch; deploy the latest JAR and APK");
            byte direction = in.readByte();
            long requestedBytes = in.readLong();
            int requestedBlock = in.readInt();
            long totalBytes = Math.max(1, Math.min(1024L * 1024 * 1024, requestedBytes));
            int blockSize = requestedBlock > 0
                    ? Math.min(1024 * 1024, requestedBlock) : DEFAULT_BLOCK;
            out.writeByte(1);
            if (direction == UPLOAD) {
                out.flush();
                receiveTcpUpload(in, out, peer, totalBytes, blockSize);
            } else if (direction == DOWNLOAD) {
                out.writeLong(totalBytes);
                out.writeInt(blockSize);
                out.flush();
                sendTcpDownload(out, peer, totalBytes, blockSize);
            } else {
                throw new IOException("Unknown direction " + direction);
            }
        } catch (EOFException ignored) {
        } catch (IOException e) {
            System.err.println("TCP " + peer + ": " + e.getMessage());
        }
    }

    private void receiveTcpUpload(DataInputStream in, DataOutputStream out,
                                  String peer, long totalBytes, int blockSize) throws IOException {
        long id = System.currentTimeMillis();
        File target = new File(uploadDir, "upload-" + id + ".bin");
        byte[] buffer = new byte[Math.max(8192, blockSize)];
        List<SpeedSample> samples = new ArrayList<>();
        long bytes = 0;
        long started = System.nanoTime();
        long lastSampleAt = started;
        long lastSampleBytes = 0;
        try {
            try (BufferedOutputStream fileOut = new BufferedOutputStream(
                    new FileOutputStream(target), 256 * 1024)) {
                while (bytes < totalBytes) {
                    int read = in.read(buffer, 0,
                            (int) Math.min(buffer.length, totalBytes - bytes));
                    if (read < 0) throw new EOFException("Upload ended early");
                    fileOut.write(buffer, 0, read);
                    bytes += read;
                    long now = System.nanoTime();
                    if (now - lastSampleAt >= SAMPLE_INTERVAL_NANOS) {
                        samples.add(sample(started, now, lastSampleAt,
                                bytes, lastSampleBytes));
                        lastSampleAt = now;
                        lastSampleBytes = bytes;
                    }
                }
            }
            long finished = System.nanoTime();
            if (samples.isEmpty() || lastSampleBytes != bytes) {
                samples.add(sample(started, finished, lastSampleAt,
                        bytes, lastSampleBytes));
            }
            long elapsed = Math.max(1L, (finished - started) / 1_000_000L);
            long packets = (bytes + blockSize - 1) / blockSize;
            try {
                saveSpeedArtifacts("tcp-upload", id, peer, bytes, elapsed, samples);
            } catch (IOException artifactError) {
                System.err.println("Could not save speed artifacts: "
                        + artifactError.getMessage());
            }
            out.writeLong(bytes);
            out.writeLong(packets);
            out.writeLong(elapsed);
            out.flush();
            log("TCP FILE UP", peer, bytes, elapsed, 0);
        } finally {
            if (target.exists() && !target.delete()) {
                System.err.println("Could not delete uploaded file "
                        + target.getAbsolutePath());
            } else {
                System.out.println("Deleted uploaded file "
                        + target.getAbsolutePath());
            }
        }
    }
    private void sendTcpDownload(DataOutputStream out, String peer,
                                 long totalBytes, int blockSize) throws IOException {
        byte[] data = payload(blockSize);
        long bytes = 0;
        long started = System.nanoTime();
        while (bytes < totalBytes) {
            int count = (int) Math.min(data.length, totalBytes - bytes);
            out.write(data, 0, count);
            bytes += count;
        }
        out.flush();
        log("TCP FILE DOWN", peer, bytes, elapsedMs(started), 0);
    }
    private void runUdp() {
        try (DatagramSocket socket = new DatagramSocket(new InetSocketAddress("0.0.0.0", udpPort))) {
            socket.setReceiveBufferSize(4 * 1024 * 1024);
            byte[] data = new byte[65535];
            DatagramPacket packet = new DatagramPacket(data, data.length);
            while (!Thread.currentThread().isInterrupted()) {
                packet.setLength(data.length);
                socket.receive(packet);
                UdpHeader header = readHeader(data, packet.getLength());
                if (header == null) continue;
                if (header.type == UDP_START) {
                    UdpSession session = new UdpSession(header.session,
                            packet.getSocketAddress(), header.direction,
                            Math.max(1, header.durationMs),
                            normalizePacketSize(header.packetBytes));
                    UdpSession existing = udpSessions.putIfAbsent(header.session, session);
                    if (existing == null && header.direction == DOWNLOAD) {
                        workers.execute(() -> sendUdpDownload(socket, session));
                    }
                } else if (header.type == UDP_DATA && header.direction == UPLOAD) {
                    UdpSession session = udpSessions.get(header.session);
                    if (session != null) session.receive(header.seq, packet.getLength());
                } else if (header.type == UDP_END && header.direction == UPLOAD) {
                    UdpSession session = udpSessions.remove(header.session);
                    if (session != null) {
                        session.finishSamples();
                        try {
                            saveSpeedArtifacts("udp-upload",
                                    session.session & 0xffffffffL,
                                    String.valueOf(session.peer), session.bytes,
                                    session.elapsedMs(), session.samples);
                        } catch (IOException artifactError) {
                            System.err.println("Could not save UDP speed artifacts: "
                                    + artifactError.getMessage());
                        }
                        for (int i = 0; i < 3; i++) {
                            sendResult(socket, session, session.bytes,
                                    session.received.cardinality(), session.elapsedMs());
                        }
                        log("UDP UP", String.valueOf(session.peer), session.bytes,
                                session.elapsedMs(), Math.max(0,
                                        header.seq - session.received.cardinality()));
                    }
                }
            }
        } catch (SocketException e) {
            e.printStackTrace();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private void sendUdpDownload(DatagramSocket socket, UdpSession session) {
        int seq = 0;
        long bytes = 0;
        long started = System.nanoTime();
        int totalPackets = session.durationMs;
        try {
            while (seq < totalPackets) {
                byte[] data = udpPacket(session.session, UDP_DATA, DOWNLOAD,
                        seq++, session.durationMs, session.packetSize);
                socket.send(new DatagramPacket(data, data.length, session.peer));
                bytes += data.length;
            }
            long elapsed = elapsedMs(started);
            for (int i = 0; i < 3; i++) {
                sendResult(socket, session, bytes, seq, elapsed);
            }
            log("UDP DOWN", String.valueOf(session.peer), bytes, elapsed, 0);
        } catch (IOException e) {
            System.err.println("UDP download " + session.peer + ": " + e.getMessage());
        } finally {
            udpSessions.remove(session.session);
        }
    }

    private static void sendResult(DatagramSocket socket, UdpSession session,
                                   long bytes, long packets, long elapsedMs)
            throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(UDP_HEADER + 24).order(ByteOrder.BIG_ENDIAN);
        putHeader(buffer, session.session, UDP_RESULT, session.direction,
                0, (int) Math.min(Integer.MAX_VALUE, elapsedMs), UDP_HEADER + 24);
        buffer.putLong(bytes).putLong(packets).putLong(elapsedMs);
        byte[] data = buffer.array();
        socket.send(new DatagramPacket(data, data.length, session.peer));
    }

    private static byte[] udpPacket(int session, byte type, byte direction,
                                    int seq, int durationMs, int size) {
        ByteBuffer buffer = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN);
        putHeader(buffer, session, type, direction, seq, durationMs, size);
        while (buffer.hasRemaining()) buffer.put((byte) (seq * 31 + buffer.position()));
        return buffer.array();
    }

    private static void putHeader(ByteBuffer buffer, int session, byte type,
                                  byte direction, int seq, int durationMs, int size) {
        buffer.putInt(UDP_MAGIC).putInt(session).put(type).put(direction)
                .putShort((short) 0).putInt(seq).putInt(durationMs).putInt(size);
    }

    private static UdpHeader readHeader(byte[] data, int length) {
        if (length < UDP_HEADER) return null;
        ByteBuffer buffer = ByteBuffer.wrap(data, 0, length).order(ByteOrder.BIG_ENDIAN);
        if (buffer.getInt() != UDP_MAGIC) return null;
        return new UdpHeader(buffer.getInt(), buffer.get(), buffer.get(),
                buffer.getInt(12), buffer.getInt(16), buffer.getInt(20));
    }

    private static int normalizePacketSize(int value) {
        return Math.max(UDP_HEADER, Math.min(60000, value));
    }

    private static SpeedSample sample(long started, long now, long intervalStarted,
                                      long totalBytes, long intervalStartedBytes) {
        long elapsedNanos = Math.max(1L, now - started);
        long intervalNanos = Math.max(1L, now - intervalStarted);
        long intervalBytes = totalBytes - intervalStartedBytes;
        double elapsedSeconds = elapsedNanos / 1_000_000_000.0;
        double intervalMbps = intervalBytes * 8.0 / intervalNanos * 1000.0;
        double averageMbps = totalBytes * 8.0 / elapsedNanos * 1000.0;
        return new SpeedSample(elapsedSeconds, intervalBytes, intervalMbps,
                averageMbps, totalBytes);
    }

    private void saveSpeedArtifacts(String type, long id, String peer, long totalBytes,
                                    long elapsedMs, List<SpeedSample> samples)
            throws IOException {
        String safePeer = peer.replaceAll("[^0-9A-Za-z.-]", "_");
        String base = type + "-" + id + "-" + safePeer;
        File csv = new File(resultDir, base + ".csv");
        File png = new File(resultDir, base + ".png");
        try (PrintWriter writer = new PrintWriter(csv, "UTF-8")) {
            writer.println("elapsed_seconds,interval_bytes,interval_mbps,average_mbps,total_bytes");
            for (SpeedSample value : samples) {
                writer.printf(java.util.Locale.US, "%.6f,%d,%.6f,%.6f,%d%n",
                        value.elapsedSeconds, value.intervalBytes,
                        value.intervalMbps, value.averageMbps, value.totalBytes);
            }
        }
        drawSpeedChart(png, type, peer, totalBytes, elapsedMs, samples);
        System.out.println("Speed CSV: " + csv.getAbsolutePath());
        System.out.println("Speed chart: " + png.getAbsolutePath());
    }

    private static void drawSpeedChart(File output, String type, String peer, long totalBytes,
                                       long elapsedMs, List<SpeedSample> samples)
            throws IOException {
        final int width = 1200;
        final int height = 700;
        final int left = 90;
        final int right = 45;
        final int top = 75;
        final int bottom = 80;
        final int graphWidth = width - left - right;
        final int graphHeight = height - top - bottom;
        double maxTime = Math.max(0.001, elapsedMs / 1000.0);
        double maxMbps = 1.0;
        for (SpeedSample value : samples) {
            maxMbps = Math.max(maxMbps,
                    Math.max(value.intervalMbps, value.averageMbps));
        }
        maxMbps *= 1.10;

        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, width, height);
            graphics.setFont(new Font("SansSerif", Font.BOLD, 22));
            graphics.setColor(new Color(30, 45, 65));
            graphics.drawString(type.toUpperCase(java.util.Locale.US) + " receive speed", left, 32);
            graphics.setFont(new Font("SansSerif", Font.PLAIN, 14));
            graphics.drawString(String.format(java.util.Locale.US,
                    "%s   %.2f MB   %.3f s", peer,
                    totalBytes / 1024.0 / 1024.0, elapsedMs / 1000.0), left, 55);

            graphics.setFont(new Font("SansSerif", Font.PLAIN, 12));
            for (int i = 0; i <= 5; i++) {
                int y = top + graphHeight - i * graphHeight / 5;
                double speed = maxMbps * i / 5.0;
                graphics.setColor(new Color(225, 230, 235));
                graphics.drawLine(left, y, left + graphWidth, y);
                graphics.setColor(Color.DARK_GRAY);
                graphics.drawString(String.format(java.util.Locale.US, "%.1f", speed),
                        38, y + 5);
            }
            for (int i = 0; i <= 5; i++) {
                int x = left + i * graphWidth / 5;
                double seconds = maxTime * i / 5.0;
                graphics.setColor(new Color(225, 230, 235));
                graphics.drawLine(x, top, x, top + graphHeight);
                graphics.setColor(Color.DARK_GRAY);
                graphics.drawString(String.format(java.util.Locale.US, "%.2f", seconds),
                        x - 15, top + graphHeight + 22);
            }
            graphics.setColor(Color.BLACK);
            graphics.drawRect(left, top, graphWidth, graphHeight);
            graphics.drawString("Time (s)", left + graphWidth / 2 - 24,
                    height - 25);
            graphics.rotate(-Math.PI / 2);
            graphics.drawString("Receive speed (Mbps)",
                    -(top + graphHeight / 2 + 65), 22);
            graphics.rotate(Math.PI / 2);

            drawSeries(graphics, samples, true, new Color(220, 65, 55),
                    left, top, graphWidth, graphHeight, maxTime, maxMbps);
            drawSeries(graphics, samples, false, new Color(35, 105, 210),
                    left, top, graphWidth, graphHeight, maxTime, maxMbps);
            graphics.setStroke(new BasicStroke(3f));
            graphics.setColor(new Color(220, 65, 55));
            graphics.drawLine(width - 330, 35, width - 290, 35);
            graphics.setColor(Color.DARK_GRAY);
            graphics.drawString("Interval speed", width - 280, 40);
            graphics.setColor(new Color(35, 105, 210));
            graphics.drawLine(width - 165, 35, width - 125, 35);
            graphics.setColor(Color.DARK_GRAY);
            graphics.drawString("Average", width - 115, 40);
        } finally {
            graphics.dispose();
        }
        if (!ImageIO.write(image, "png", output)) {
            throw new IOException("PNG writer unavailable");
        }
    }

    private static void drawSeries(Graphics2D graphics, List<SpeedSample> samples,
                                   boolean interval, Color color,
                                   int left, int top, int graphWidth, int graphHeight,
                                   double maxTime, double maxMbps) {
        graphics.setColor(color);
        graphics.setStroke(new BasicStroke(3f));
        int previousX = -1;
        int previousY = -1;
        for (SpeedSample value : samples) {
            double speed = interval ? value.intervalMbps : value.averageMbps;
            int x = left + (int) Math.round(value.elapsedSeconds / maxTime * graphWidth);
            int y = top + graphHeight
                    - (int) Math.round(Math.min(maxMbps, speed) / maxMbps * graphHeight);
            if (previousX >= 0) graphics.drawLine(previousX, previousY, x, y);
            graphics.fillOval(x - 3, y - 3, 7, 7);
            previousX = x;
            previousY = y;
        }
    }
    private static byte[] payload(int size) {
        byte[] data = new byte[size];
        int value = 0x2468ACE;
        for (int i = 0; i < data.length; i++) {
            value = value * 1103515245 + 12345;
            data[i] = (byte) (value >>> 24);
        }
        return data;
    }

    private static long elapsedMs(long startedNanos) {
        return Math.max(1, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private static void log(String type, String peer, long bytes,
                            long elapsedMs, long lost) {
        double mbps = bytes * 8.0 / Math.max(1, elapsedMs) / 1000.0;
        System.out.printf("%s %s: %.3f Mbps, %.2f MB, %.3f s, lost=%d%n",
                type, peer, mbps, bytes / 1024.0 / 1024.0,
                elapsedMs / 1000.0, lost);
    }

    public static void main(String[] args) throws Exception {
        int tcp = args.length > 0 ? Integer.parseInt(args[0]) : 17779;
        int udp = args.length > 1 ? Integer.parseInt(args[1]) : 17778;
        SpeedTestServer server = new SpeedTestServer(tcp, udp);
        server.start();
        Thread.currentThread().join();
    }

    private static final class SpeedSample {
        final double elapsedSeconds;
        final long intervalBytes;
        final double intervalMbps;
        final double averageMbps;
        final long totalBytes;

        SpeedSample(double elapsedSeconds, long intervalBytes,
                    double intervalMbps, double averageMbps, long totalBytes) {
            this.elapsedSeconds = elapsedSeconds;
            this.intervalBytes = intervalBytes;
            this.intervalMbps = intervalMbps;
            this.averageMbps = averageMbps;
            this.totalBytes = totalBytes;
        }
    }
    private static final class UdpHeader {
        final int session;
        final byte type;
        final byte direction;
        final int seq;
        final int durationMs;
        final int packetBytes;

        UdpHeader(int session, byte type, byte direction,
                  int seq, int durationMs, int packetBytes) {
            this.session = session;
            this.type = type;
            this.direction = direction;
            this.seq = seq;
            this.durationMs = durationMs;
            this.packetBytes = packetBytes;
        }
    }

    private static final class UdpSession {
        final int session;
        final SocketAddress peer;
        final byte direction;
        final int durationMs;
        final int packetSize;
        final long started = System.nanoTime();
        final BitSet received = new BitSet();
        final List<SpeedSample> samples = new ArrayList<>();
        long lastSampleAt = started;
        long lastSampleBytes;
        long bytes;

        UdpSession(int session, SocketAddress peer, byte direction,
                   int durationMs, int packetSize) {
            this.session = session;
            this.peer = peer;
            this.direction = direction;
            this.durationMs = durationMs;
            this.packetSize = packetSize;
        }

        synchronized void receive(int seq, int packetBytes) {
            if (!received.get(seq)) {
                received.set(seq);
                bytes += packetBytes;
                long now = System.nanoTime();
                if (now - lastSampleAt >= SAMPLE_INTERVAL_NANOS) {
                    samples.add(sample(started, now, lastSampleAt,
                            bytes, lastSampleBytes));
                    lastSampleAt = now;
                    lastSampleBytes = bytes;
                }
            }
        }

        synchronized void finishSamples() {
            long now = System.nanoTime();
            if (samples.isEmpty() || lastSampleBytes != bytes) {
                samples.add(sample(started, now, lastSampleAt,
                        bytes, lastSampleBytes));
                lastSampleAt = now;
                lastSampleBytes = bytes;
            }
        }
        long elapsedMs() {
            return SpeedTestServer.elapsedMs(started);
        }
    }
}
