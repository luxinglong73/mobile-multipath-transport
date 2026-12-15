package com.neu.acceleration.mesh;

import android.util.Log;
import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.controller.UplinkScheduler;
import com.neu.acceleration.d2d.PeerHelloCodec;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;
import com.ustadmobile.mesh.vnet.AndroidVirtualNode;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Mesh缃戠粶涓婅鏁版嵁鍙戦€佺嚎绋嬶紙闀胯繛鎺ユā寮忥級
 * 鍔熻兘锛氫粠Uplink.d2dQueue鍙栨暟鎹寘锛岄€氳繃鎸佷箙TCP杩炴帴鍙戦€佸埌閭诲眳鑺傜偣
 * 浼樺寲锛氫娇鐢ㄩ暱杩炴帴澶嶇敤銆佹壒閲忓彂閫併€佸紓姝CK鎺ユ敹
 */
public class MeshUplinkSendRunnable implements Runnable {
    
    private static final String TAG = "MeshUplinkSendRunnable";
    private static final int D2D_PORT = 18898;
    private static final int CONNECT_TIMEOUT = 5000;
    private static final int BUFFER_SIZE = 65536;  // 64KB 搴旂敤灞傜紦鍐?
    private static final int SOCKET_BUFFER_SIZE = 131072;  // 128KB Socket缂撳啿
    private static final int BATCH_SIZE = 20;  // 澧炲ぇ鎵归噺鍙戦€佹暟閲?
    private static final int RECONNECT_INTERVAL = 2000;  // 閲嶈繛闂撮殧
    private static final int SOCKET_TIMEOUT = 30000;  // Socket 瓒呮椂
    private static final long HELLO_INTERVAL_MS = 2000;
    private static final long HELLO_STALE_MS = 6000;
    
    private final AndroidVirtualNode node;
    private final MeshNeighborDiscovery neighborDiscovery;
    private final LinkedBlockingQueue<HonData> queue;
    private final Object lock;
    private final Object outputLock = new Object();
    private final byte d2dPath;
    
    // 闀胯繛鎺ョ浉鍏?
    private Socket persistentSocket;
    private BufferedOutputStream outputStream;
    private BufferedInputStream inputStream;
    private InetAddress currentNeighbor;
    private volatile boolean connectionValid = false;
    private long lastConnectAttempt = 0;
    
    // 澶嶇敤缂撳啿鍖?
    private final ByteBuffer lengthBuffer = ByteBuffer.allocate(2);
    private final List<HonData> batchBuffer = new ArrayList<>(BATCH_SIZE);
    
    // 寮傛 ACK 鎺ユ敹绾跨▼
    private ExecutorService ackReceiver;
    private ScheduledExecutorService heartbeatExecutor;
    private volatile boolean running = true;
    private volatile long lastPeerHelloAckAt;
    
    // 缁熻淇℃伅
    private int sentPackets = 0;
    private int acksReceived = 0;
    private boolean isExceptionPrinted = false;
    
    public MeshUplinkSendRunnable(AndroidVirtualNode node, MeshNeighborDiscovery neighborDiscovery, Object lock) {
        this(node, neighborDiscovery, lock, HonHdr.PATH_D2D_1);
    }

    public MeshUplinkSendRunnable(AndroidVirtualNode node, MeshNeighborDiscovery neighborDiscovery, Object lock, byte d2dPath) {
        this.node = node;
        this.neighborDiscovery = neighborDiscovery;
        this.lock = lock;
        this.d2dPath = d2dPath;
        this.queue = d2dPath == HonHdr.PATH_D2D_2 ? Uplink.getInstance().d2d2Queue : Uplink.getInstance().d2dQueue;
    }
    
    @Override
    public void run() {
        Log.i(TAG, "Mesh涓婅鍙戦€佺嚎绋嬪惎鍔紙闀胯繛鎺ユā寮忥級");
        
        try {
            // 绛夊緟閭诲眳鍙戠幇
            waitForNeighbor();
            
            // 寤虹珛鎸佷箙杩炴帴
            if (!establishConnection()) {
                Log.e(TAG, "鏃犳硶寤虹珛鍒濆杩炴帴");
                return;
            }
            
            // 鍚姩寮傛 ACK 鎺ユ敹绾跨▼
            startAckReceiver();
            startHeartbeat();
            
            while (running && !Thread.currentThread().isInterrupted()) {
                try {
                    // 闃诲寮忓彇绗竴涓暟鎹?
                    HonData firstData = queue.poll(1000, TimeUnit.MILLISECONDS);
                    if (firstData == null) {
                        ensureConnection();
                        continue;
                    }
                    batchBuffer.add(firstData);
                    
                    // 鎵归噺鍙栧嚭鏇村鏁版嵁锛堥潪闃诲锛?
                    queue.drainTo(batchBuffer, BATCH_SIZE - 1);
                    
                    // 纭繚杩炴帴鏈夋晥
                    if (!ensureConnection()) {
                        requeueBatch();
                        batchBuffer.clear();
                        Thread.sleep(100);
                        continue;
                    }
                    
                    // 鎵归噺鍙戦€?
                    sendBatch();
                    
                    batchBuffer.clear();
                    isExceptionPrinted = false;
                    
                } catch (InterruptedException e) {
                    Log.i(TAG, "涓婅鍙戦€佺嚎绋嬭涓柇");
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    if (!isExceptionPrinted) {
                        Log.e(TAG, "Send D2D uplink packet failed, will reconnect", e);
                        isExceptionPrinted = true;
                    }
                    // 杩炴帴鍙兘鏂紑锛屾爣璁颁负鏃犳晥
                    connectionValid = false;
                    requeueBatch();
                    batchBuffer.clear();
                    
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            
        } catch (Exception e) {
            Log.e(TAG, "D2D uplink send thread failed", e);
        } finally {
            cleanup();
            Log.i(TAG, "涓婅鍙戦€佺嚎绋嬬粨鏉燂紝鍏卞彂閫?" + sentPackets + " 涓暟鎹寘锛屾敹鍒?" + acksReceived + " 涓?ACK");
        }
    }
    
    /**
     * 绛夊緟閭诲眳鍙戠幇
     */
    private void waitForNeighbor() throws InterruptedException {
        while (running && !Thread.currentThread().isInterrupted()) {
            Integer neighborAddr = neighborDiscovery.waitForNeighbor(d2dPath);
            if (neighborAddr != null) {
                try {
                    currentNeighbor = intToInet(neighborAddr);
                    Log.i(TAG, "D2D uplink neighbor for " + HonHdr.getPathName(d2dPath)
                            + ": " + currentNeighbor.getHostAddress());
                    return;
                } catch (Exception e) {
                    throw new RuntimeException("Failed to convert D2D neighbor address", e);
                }
            }

            Log.w(TAG, "No D2D uplink neighbor for " + HonHdr.getPathName(d2dPath) + "; retrying");
            Thread.sleep(RECONNECT_INTERVAL);
        }
        throw new InterruptedException("D2D uplink neighbor wait interrupted");
    }
    
    /**
     * 寤虹珛鎸佷箙杩炴帴
     */
    private boolean establishConnection() {
        long now = System.currentTimeMillis();
        if (now - lastConnectAttempt < RECONNECT_INTERVAL) {
            return false;  // 閬垮厤棰戠箒閲嶈繛
        }
        lastConnectAttempt = now;
        
        // 鍏抽棴鏃ц繛鎺?
        closeConnection();
        
        try {
            Log.i(TAG, "寤虹珛闀胯繛鎺ュ埌 " + currentNeighbor.getHostAddress() + ":" + D2D_PORT);
            
            persistentSocket = node.getSocketFactory().createSocket();
            persistentSocket.connect(new InetSocketAddress(currentNeighbor, D2D_PORT), CONNECT_TIMEOUT);
            persistentSocket.setSoTimeout(CONNECT_TIMEOUT);
            persistentSocket.setTcpNoDelay(true);  // 绂佺敤 Nagle 绠楁硶锛屽噺灏戝欢杩?
            persistentSocket.setKeepAlive(true);   // 寮€鍚?TCP 淇濇椿
            persistentSocket.setSendBufferSize(SOCKET_BUFFER_SIZE);     // 澧炲ぇ鍙戦€佺紦鍐插尯
            persistentSocket.setReceiveBufferSize(SOCKET_BUFFER_SIZE);  // 澧炲ぇ鎺ユ敹缂撳啿鍖?
            
            outputStream = new BufferedOutputStream(persistentSocket.getOutputStream(), BUFFER_SIZE);
            inputStream = new BufferedInputStream(persistentSocket.getInputStream(), BUFFER_SIZE);

            performInitialPeerHello();
            persistentSocket.setSoTimeout(SOCKET_TIMEOUT);
            connectionValid = true;
            Log.i(TAG, "Persistent D2D uplink connection established");
            return true;
            
        } catch (Exception e) {
            Log.e(TAG, "寤虹珛杩炴帴澶辫触: " + e.getMessage());
            closeConnection();
            return false;
        }
    }
    
    /**
     * 纭繚杩炴帴鏈夋晥
     */
    private boolean ensureConnection() {
        if (connectionValid && persistentSocket != null && !persistentSocket.isClosed()) {
            return true;
        }
        
        Integer neighborAddr = neighborDiscovery.getCurrentNeighbor(d2dPath);
        if (neighborAddr != null) {
            try {
                InetAddress newNeighbor = intToInet(neighborAddr);
                if (!newNeighbor.equals(currentNeighbor)) {
                    currentNeighbor = newNeighbor;
                    Log.i(TAG, "D2D uplink neighbor changed: " + currentNeighbor.getHostAddress());
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to convert D2D neighbor address", e);
            }
        }

        if (currentNeighbor == null) {
            return false;
        }
        
        return establishConnection();
    }
    
    /**
     * 鎵归噺鍙戦€佹暟鎹寘
     */
    private void sendBatch() throws Exception {
        if (outputStream == null || batchBuffer.isEmpty()) {
            return;
        }
        
        List<HonData> written = new ArrayList<>(batchBuffer.size());
        synchronized (outputLock) {
            for (HonData honData : batchBuffer) {
                byte[] payload = honData.toByteArray();
                if (payload.length > 65535) {
                    Log.w(TAG, "鏁版嵁鍖呰繃澶э紝璺宠繃: " + payload.length + " bytes");
                    if (honData.getHdr().getType() == PacketAttribute.packetType.DATAPKG) {
                        UplinkScheduler.getInstance().recordPacketSendFailed(
                                d2dPath, honData.getHdr().getDataSeq(), payload.length);
                    }
                    continue;
                }
                UplinkScheduler.getInstance().probeSent(honData.getHdr());
                writeFrame(payload);
                written.add(honData);
                sentPackets++;
            }
            outputStream.flush();
        }
        // A frame is considered sent only after the stream flush succeeds.
        for (HonData honData : written) {
            if (honData.getHdr().getType() == PacketAttribute.packetType.DATAPKG) {
                int bytes = 30 + (honData.getData() == null ? 0 : honData.getData().length);
                UplinkScheduler.getInstance().recordPacketSent(
                        d2dPath, honData.getHdr().getDataSeq(), bytes);
            }
        }
        
        // 瀹氭湡杈撳嚭缁熻
        if (sentPackets % 100 == 0) {
            Log.d(TAG, "宸插彂閫?" + sentPackets + " 涓笂琛屾暟鎹寘");
        }
    }
    
    /**
     * 鍚姩寮傛 ACK 鎺ユ敹绾跨▼
     */
    private void startAckReceiver() {
        ackReceiver = Executors.newSingleThreadExecutor();
        ackReceiver.submit(() -> {
            byte[] lengthBytes = new byte[2];
            
            while (running && !Thread.currentThread().isInterrupted()) {
                try {
                    if (inputStream == null || !connectionValid) {
                        Thread.sleep(100);
                        continue;
                    }
                    
                    // 璇诲彇 ACK 闀垮害
                    if (!readFully(inputStream, lengthBytes, lengthBytes.length)) {
                        connectionValid = false;
                        continue;
                    }
                    
                    short ackLength = ByteBuffer.wrap(lengthBytes).getShort();
                    if (ackLength <= 0 || ackLength > 1024) {
                        continue;
                    }
                    
                    // 璇诲彇 ACK 鏁版嵁
                    byte[] ackData = new byte[ackLength];
                    if (!readFully(inputStream, ackData, ackLength)) {
                        continue;
                    }
                    
                    // 瑙ｆ瀽 ACK
                    HonData ackPacket = new HonData(ackData);
                    HonHdr ackHdr = ackPacket.getHdr();
                    
                    if (ackHdr.getType() == PacketAttribute.packetType.PEERHELLO) {
                        PeerHelloCodec.Response response = PeerHelloCodec.decodeResponse(ackPacket.getData());
                        if (response.getStatus() == PeerHelloCodec.Status.ACCEPTED
                                && ackHdr.getConnSeq() == Uplink.getInstance().getConnSeq()) {
                            lastPeerHelloAckAt = System.currentTimeMillis();
                        }
                    } else if (ackHdr.getType() == PacketAttribute.packetType.ACKPKG
                        && ackHdr.getPathNum() == d2dPath) {
                        acksReceived++;

                        if (acksReceived % 100 == 0) {
                            Log.d(TAG, "宸叉帴鏀?" + acksReceived + " 涓?D2D ACK");
                        }
                    }
                    
                } catch (SocketTimeoutException e) {
                    // 瓒呮椂姝ｅ父锛岀户缁?
                } catch (Exception e) {
                    if (running) {
                        connectionValid = false;
                    }
                }
            }
        });
    }

    private void requeueBatch() {
        for (HonData packet : batchBuffer) {
            queue.offer(packet);
        }
    }

    private void performInitialPeerHello() throws Exception {
        HonData hello = createPeerHelloPacket();
        synchronized (outputLock) {
            writeFrame(hello.toByteArray());
            outputStream.flush();
        }
        byte[] responseBytes = readFrame(inputStream);
        HonData responsePacket = new HonData(responseBytes);
        if (responsePacket.getHdr().getType() != PacketAttribute.packetType.PEERHELLO
                || responsePacket.getHdr().getConnSeq() != Uplink.getInstance().getConnSeq()) {
            throw new IllegalStateException("Invalid PEERHELLO response header");
        }
        PeerHelloCodec.Response response = PeerHelloCodec.decodeResponse(responsePacket.getData());
        if (response.getStatus() != PeerHelloCodec.Status.ACCEPTED) {
            throw new IllegalStateException("PEERHELLO rejected: " + response.getStatus());
        }
        lastPeerHelloAckAt = System.currentTimeMillis();
    }

    private HonData createPeerHelloPacket() {
        byte[] address = node.getAddress().getAddress();
        if (address.length != 4) {
            throw new IllegalStateException("Mesh virtual address must be IPv4");
        }
        int virtualAddress = ByteBuffer.wrap(address).getInt();
        Uplink uplink = Uplink.getInstance();
        String androidId = new String(uplink.ANDROID_ID, StandardCharsets.UTF_8);
        PeerHelloCodec.Request request = new PeerHelloCodec.Request(
                virtualAddress, uplink.getSessionId(), androidId);
        HonHdr header = new HonHdr(PacketAttribute.packetType.PEERHELLO, d2dPath,
                1, 1, 0, uplink.getConnSeq(), -1);
        return new HonData(header, PeerHelloCodec.encodeRequest(request));
    }

    private void startHeartbeat() {
        heartbeatExecutor = Executors.newSingleThreadScheduledExecutor();
        heartbeatExecutor.scheduleAtFixedRate(() -> {
            if (!running || !connectionValid || outputStream == null) {
                return;
            }
            if (System.currentTimeMillis() - lastPeerHelloAckAt > HELLO_STALE_MS) {
                connectionValid = false;
                return;
            }
            try {
                synchronized (outputLock) {
                    writeFrame(createPeerHelloPacket().toByteArray());
                    outputStream.flush();
                }
                queueProxyLinkHeartbeat();
            } catch (Exception e) {
                connectionValid = false;
            }
        }, HELLO_INTERVAL_MS, HELLO_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private void queueProxyLinkHeartbeat() {
        Uplink uplink = Uplink.getInstance();
        HonHdr header = new HonHdr(PacketAttribute.packetType.LINK, d2dPath,
                1, 1, 0, uplink.getConnSeq(), -1);
        uplink.sendPacket(new HonData(header, uplink.ANDROID_ID));
    }

    private void writeFrame(byte[] payload) throws Exception {
        lengthBuffer.clear();
        lengthBuffer.putShort((short) payload.length);
        outputStream.write(lengthBuffer.array());
        outputStream.write(payload);
    }

    private byte[] readFrame(BufferedInputStream input) throws Exception {
        byte[] size = new byte[2];
        if (!readFully(input, size, size.length)) {
            throw new IllegalStateException("PEERHELLO connection closed");
        }
        int length = Short.toUnsignedInt(ByteBuffer.wrap(size).getShort());
        if (length <= 0 || length > 4096) {
            throw new IllegalArgumentException("Invalid PEERHELLO frame length: " + length);
        }
        byte[] payload = new byte[length];
        if (!readFully(input, payload, length)) {
            throw new IllegalStateException("Incomplete PEERHELLO response");
        }
        return payload;
    }

    private boolean readFully(BufferedInputStream input, byte[] buffer, int length) throws Exception {
        int offset = 0;
        while (offset < length) {
            int read = input.read(buffer, offset, length - offset);
            if (read < 0) {
                return false;
            }
            offset += read;
        }
        return true;
    }
    
    /**
     * 鍏抽棴杩炴帴
     */
    private void closeConnection() {
        connectionValid = false;
        
        if (outputStream != null) {
            try {
                outputStream.close();
            } catch (Exception ignored) {}
            outputStream = null;
        }
        
        if (inputStream != null) {
            try {
                inputStream.close();
            } catch (Exception ignored) {}
            inputStream = null;
        }
        
        if (persistentSocket != null && !persistentSocket.isClosed()) {
            try {
                persistentSocket.close();
            } catch (Exception ignored) {}
            persistentSocket = null;
        }
    }
    
    /**
     * 娓呯悊璧勬簮
     */
    private void cleanup() {
        running = false;
        closeConnection();
        
        if (ackReceiver != null && !ackReceiver.isShutdown()) {
            ackReceiver.shutdownNow();
        }
        if (heartbeatExecutor != null && !heartbeatExecutor.isShutdown()) {
            heartbeatExecutor.shutdownNow();
        }
    }
    
    /**
     * 鏁存暟鍦板潃杞崲涓篒netAddress
     */
    private static InetAddress intToInet(int addr) throws Exception {
        byte[] bytes = new byte[]{
            (byte)((addr >> 24) & 0xFF),
            (byte)((addr >> 16) & 0xFF),
            (byte)((addr >> 8) & 0xFF),
            (byte)(addr & 0xFF)
        };
        return InetAddress.getByAddress(bytes);
    }
    
    /**
     * 鑾峰彇鍙戦€佺粺璁′俊鎭?
     */
    public int getSentPackets() {
        return sentPackets;
    }
    
    /**
     * 鍋滄鍙戦€佺嚎绋?
     */
    public void stop() {
        running = false;
        cleanup();
    }
}
