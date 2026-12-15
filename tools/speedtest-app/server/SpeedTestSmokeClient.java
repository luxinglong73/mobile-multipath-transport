import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Optional local protocol smoke test.
 * Run SpeedTestServer first, then execute this class.
 */
public final class SpeedTestSmokeClient {
    private static final int MAGIC = 0x53505432;

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int tcp = args.length > 1 ? Integer.parseInt(args[1]) : 17779;
        int udp = args.length > 2 ? Integer.parseInt(args[2]) : 17778;
        tcpUpload(host, tcp);
        tcpDownload(host, tcp);
        udpUpload(host, udp);
        udpDownload(host, udp);
        System.out.println("SPT2 smoke test passed");
    }

    private static void tcpUpload(String host, int port) throws Exception {
        try (Socket socket = new Socket(host, port);
             DataOutputStream out = new DataOutputStream(
                     new BufferedOutputStream(socket.getOutputStream()));
             DataInputStream in = new DataInputStream(
                     new BufferedInputStream(socket.getInputStream()))) {
            out.writeUTF("SPT2");
            out.writeByte(1);
            out.writeLong(1024L * 1024L);
            out.writeInt(4096);
            out.flush();
            check(in.readByte() == 1, "TCP upload rejected");
            byte[] data = new byte[4096];
            for (int i = 0; i < 256; i++) out.write(data);
            out.flush();
            check(in.readLong() == 1024L * 1024L, "TCP upload byte mismatch");
            check(in.readLong() == 256, "TCP upload packet mismatch");
            check(in.readLong() > 0, "TCP upload elapsed time missing");
        }
    }

    private static void tcpDownload(String host, int port) throws Exception {
        try (Socket socket = new Socket(host, port);
             DataOutputStream out = new DataOutputStream(socket.getOutputStream());
             DataInputStream in = new DataInputStream(socket.getInputStream())) {
            out.writeUTF("SPT2");
            out.writeByte(2);
            out.writeLong(1024L * 1024L);
            out.writeInt(4096);
            out.flush();
            check(in.readByte() == 1, "TCP download rejected");
            check(in.readLong() == 1024L * 1024L, "TCP file size mismatch");
            check(in.readInt() == 4096, "TCP block mismatch");
            byte[] data = new byte[65536];
            long bytes = 0;
            int read;
            while ((read = in.read(data)) != -1) bytes += read;
            check(bytes > 0, "TCP download empty");
        }
    }

    private static void udpUpload(String host, int port) throws Exception {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(InetAddress.getByName(host), port);
            socket.setSoTimeout(3000);
            int session = 1001;
            send(socket, packet(session, 1, 1, 0, 100, 256));
            for (int i = 0; i < 100; i++) {
                send(socket, packet(session, 2, 1, i, 100, 256));
            }
            send(socket, packet(session, 3, 1, 100, 100, 256));
            DatagramPacket response = receive(socket);
            ByteBuffer buffer = ByteBuffer.wrap(response.getData(), 0, response.getLength())
                    .order(ByteOrder.BIG_ENDIAN);
            check(buffer.getInt() == MAGIC, "UDP upload result magic");
            buffer.position(8);
            check(buffer.get() == 4, "UDP upload result type");
            buffer.position(24);
            check(buffer.getLong() > 0, "UDP upload result bytes");
            check(buffer.getLong() == 100, "UDP upload result packets");
        }
    }

    private static void udpDownload(String host, int port) throws Exception {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(InetAddress.getByName(host), port);
            socket.setSoTimeout(3000);
            int session = 1002;
            send(socket, packet(session, 1, 2, 0, 200, 256));
            int dataPackets = 0;
            while (true) {
                DatagramPacket response = receive(socket);
                ByteBuffer buffer = ByteBuffer.wrap(response.getData(), 0, response.getLength())
                        .order(ByteOrder.BIG_ENDIAN);
                if (buffer.getInt() != MAGIC || buffer.getInt() != session) continue;
                byte type = buffer.get();
                if (type == 2) dataPackets++;
                if (type == 4) break;
            }
            check(dataPackets > 0, "UDP download empty");
        }
    }

    private static byte[] packet(int session, int type, int direction,
                                 int seq, int duration, int size) {
        ByteBuffer buffer = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN);
        buffer.putInt(MAGIC).putInt(session).put((byte) type).put((byte) direction)
                .putShort((short) 0).putInt(seq).putInt(duration).putInt(size);
        return buffer.array();
    }

    private static void send(DatagramSocket socket, byte[] data) throws Exception {
        socket.send(new DatagramPacket(data, data.length));
    }

    private static DatagramPacket receive(DatagramSocket socket) throws Exception {
        DatagramPacket packet = new DatagramPacket(new byte[65535], 65535);
        socket.receive(packet);
        return packet;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
