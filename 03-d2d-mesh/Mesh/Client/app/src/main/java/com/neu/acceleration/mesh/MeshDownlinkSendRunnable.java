package com.neu.acceleration.mesh;

import android.util.Log;
import com.neu.acceleration.controller.Downlink;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;
import com.ustadmobile.mesh.vnet.AndroidVirtualNode;

import java.io.BufferedOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Mesh缃戠粶涓嬭鏁版嵁鍙戦€佺嚎绋?- 瀹屾暣浼樺寲鐗堟湰
 * 
 * 鎬ц兘浼樺寲鐗规€э細
 * 1. 杩炴帴澶嶇敤锛氶伩鍏嶉绻佸缓绔婽CP杩炴帴
 * 2. 鎵归噺鍙戦€侊細鍑忓皯缃戠粶寰€杩旀鏁?
 * 3. 蹇€熻秴鏃讹細浼樺寲杩炴帴寤虹珛鏃堕棿
 * 4. 鏅鸿兘缂撳啿锛氬ぇ缂撳啿鍖烘彁鍗囧悶鍚愰噺
 * 5. 璇︾粏鐩戞帶锛氬疄鏃舵€ц兘鍒嗘瀽
 */
public class MeshDownlinkSendRunnable implements Runnable {
    
    private static final String TAG = "MeshDownlinkSendOptimized";
    private static final int D2D_PORT = 18899;
    
    // 浼樺寲閰嶇疆
    private static final int CONNECT_TIMEOUT = 800;           // 蹇€熻繛鎺ヨ秴鏃?
    private static final int BUFFER_SIZE = 65536;             // 64KB 搴旂敤灞傜紦鍐插尯
    private static final int SOCKET_BUFFER_SIZE = 131072;     // 128KB Socket缂撳啿鍖?
    private static final int BATCH_SIZE = 20;                 // 澧炲ぇ鎵归噺鍙戦€佸寘鏁?
    private static final long BATCH_TIMEOUT_MS = 8;           // 鎵归噺瓒呮椂鏃堕棿
    private static final long CONNECTION_IDLE_TIMEOUT = 25000; // 杩炴帴绌洪棽瓒呮椂
    private static final int SPEED_REPORT_INTERVAL_MS = 500;   // 閫熷害鎶ュ憡闂撮殧
    
    private final AndroidVirtualNode node;
    private final MeshNeighborDiscovery neighborDiscovery;
    private final LinkedBlockingDeque<HonData> queue;
    private final Object lock;
    private final byte d2dPath;
    
    // 杩炴帴澶嶇敤
    private Socket persistentSocket = null;
    private BufferedOutputStream persistentOutputStream = null;
    private long lastSocketUseTime = 0;
    private final AtomicBoolean socketInUse = new AtomicBoolean(false);
    
    // 鎵归噺鍙戦€?
    private final List<HonData> batchBuffer = new ArrayList<>(BATCH_SIZE);
    private long lastBatchSendTime = 0;
    
    // 缂撳啿鍖哄鐢?
    private final ByteBuffer lengthBuffer = ByteBuffer.allocate(2);
    
    // 閭诲眳绠＄悊
    private InetAddress currentNeighbor;
    private long lastConnectTime = 0;
    private static final long RECONNECT_INTERVAL = 1000;
    
    // 鎬ц兘缁熻
    private int sentPackets = 0;
    private long totalSentBytes = 0;
    private int totalBatches = 0;
    private long speedMeasureStartTime = 0;
    private long lastSpeedReportTime = 0;
    private long lastReportBytes = 0;
    private boolean isExceptionPrinted = false;
    
    // 杩炴帴鎬ц兘缁熻
    private int connectionReuses = 0;
    private int newConnections = 0;
    private long totalConnectionTime = 0;
    
    public MeshDownlinkSendRunnable(AndroidVirtualNode node, MeshNeighborDiscovery neighborDiscovery, Object lock) {
        this(node, neighborDiscovery, lock, HonHdr.PATH_D2D_1);
    }

    public MeshDownlinkSendRunnable(AndroidVirtualNode node, MeshNeighborDiscovery neighborDiscovery, Object lock, byte d2dPath) {
        this.node = node;
        this.neighborDiscovery = neighborDiscovery;
        this.queue = Downlink.getInstance().d2dQueue;
        this.lock = lock;
        this.d2dPath = d2dPath;
    }
    
    @Override
    public void run() {
        Log.i(TAG, "Mesh涓嬭鍙戦€佺嚎绋嬪惎鍔?- 瀹屾暣浼樺寲鐗堟湰");
        
        try {
            // 绛夊緟閭诲眳鍙戠幇
            waitForNeighbor();
            
            // 娓呯┖闃熷垪涓殑鏃ф暟鎹?
            queue.clear();
            
            // 鍒濆鍖栨€ц兘娴嬮噺
            initializePerformanceMeasurement();
            
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    // 闃诲寮忓彇绗竴涓暟鎹?
                    HonData firstData = queue.take();
                    
                    // 妫€鏌ラ偦灞呰繛鎺ョ姸鎬?
                    if (!ensureNeighborConnection()) {
                        continue;
                    }
                    
                    // 娣诲姞绗竴涓寘鍒版壒閲忕紦鍐?
                    addToBatch(firstData);
                    
                    // 鎵归噺鍙栧嚭鏇村鏁版嵁锛堥潪闃诲锛? 鍏抽敭浼樺寲锛?
                    List<HonData> drainedData = new ArrayList<>(BATCH_SIZE);
                    queue.drainTo(drainedData, BATCH_SIZE - 1);
                    for (HonData honData : drainedData) {
                        addToBatch(honData);
                    }
                    
                    // 绔嬪嵆鍙戦€佹壒閲忔暟鎹?
                    checkAndSendBatch(true);  // forceFlush = true
                    
                    isExceptionPrinted = false;
                    
                } catch (InterruptedException e) {
                    Log.i(TAG, "涓嬭鍙戦€佺嚎绋嬭涓柇");
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    if (!isExceptionPrinted) {
                        Log.e(TAG, "鍙戦€佷笅琛屾暟鎹寘澶辫触", e);
                        isExceptionPrinted = true;
                    }
                    // 杩炴帴鍙兘宸叉崯鍧忥紝鍏抽棴骞堕噸璇?
                    closeConnection();
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            
            // 鍙戦€佸墿浣欑殑鎵归噺鏁版嵁
            checkAndSendBatch(true);
            
        } catch (Exception e) {
            Log.e(TAG, "D2D downlink send thread failed", e);
        } finally {
            closeConnection();
            reportFinalStatistics();
        }
    }
    
    /**
     * 绛夊緟閭诲眳鍙戠幇
     */
    private void waitForNeighbor() throws InterruptedException {
        while (!Thread.currentThread().isInterrupted()) {
            Integer neighborAddr = neighborDiscovery.waitForNeighbor(d2dPath);
            if (neighborAddr != null) {
                try {
                    currentNeighbor = intToInet(neighborAddr);
                    Log.i(TAG, "D2D downlink neighbor for " + HonHdr.getPathName(d2dPath)
                            + ": " + currentNeighbor.getHostAddress());
                    return;
                } catch (Exception e) {
                    throw new RuntimeException("Failed to convert D2D neighbor address", e);
                }
            }

            Log.w(TAG, "No D2D downlink neighbor for " + HonHdr.getPathName(d2dPath) + "; retrying");
            Thread.sleep(RECONNECT_INTERVAL);
        }
        throw new InterruptedException("D2D downlink neighbor wait interrupted");
    }
    
    /**
     * 纭繚閭诲眳杩炴帴鍙敤
     */
    private boolean ensureNeighborConnection() {
        if (currentNeighbor == null) {
            long now = System.currentTimeMillis();
            if (now - lastConnectTime > RECONNECT_INTERVAL) {
                lastConnectTime = now;
                Integer neighborAddr = neighborDiscovery.getCurrentNeighbor(d2dPath);
                if (neighborAddr != null) {
                    try {
                        currentNeighbor = intToInet(neighborAddr);
                        Log.i(TAG, "閲嶆柊杩炴帴閭诲眳: " + currentNeighbor.getHostAddress());
                        // 閭诲眳鍦板潃鍙樺寲锛屽叧闂幇鏈夎繛鎺?
                        closeConnection();
                        return true;
                    } catch (Exception e) {
                        Log.w(TAG, "閭诲眳鍦板潃杞崲澶辫触", e);
                    }
                }
                return false;
            }
        }
        return currentNeighbor != null;
    }
    
    /**
     * 娣诲姞鏁版嵁鍖呭埌鎵归噺鍙戦€佺紦鍐插尯
     */
    private void addToBatch(HonData originalPacket) {
        HonHdr originalHdr = originalPacket.getHdr();
        if (originalHdr.getType() != PacketAttribute.packetType.DATAPKG) {
            synchronized (batchBuffer) {
                batchBuffer.add(originalPacket);
                if (batchBuffer.size() == 1) {
                    lastBatchSendTime = System.currentTimeMillis();
                }
            }
            return;
        }
        HonHdr downlinkHdr = new HonHdr(
            originalHdr.getType(),
            HonHdr.isD2dPath(originalHdr.getPathNum()) ? originalHdr.getPathNum() : HonHdr.PATH_DOWN,
            originalHdr.getProbeSeq(),
            originalHdr.getPathSeq(),
            originalHdr.getDataSeq(),
            originalHdr.getConnSeq(),
            originalHdr.getGroupId()  // 7涓弬鏁?
        );
        
        HonData meshPacket = new HonData(downlinkHdr, originalPacket.getData());
        
        synchronized (batchBuffer) {
            batchBuffer.add(meshPacket);
            if (batchBuffer.size() == 1) {
                lastBatchSendTime = System.currentTimeMillis();
            }
        }
    }
    
    /**
     * 妫€鏌ュ苟鍙戦€佹壒閲忔暟鎹?
     */
    private void checkAndSendBatch(boolean forceFlush) {
        synchronized (batchBuffer) {
            boolean shouldSend = forceFlush || 
                               batchBuffer.size() >= BATCH_SIZE ||
                               (batchBuffer.size() > 0 && 
                                System.currentTimeMillis() - lastBatchSendTime > BATCH_TIMEOUT_MS);
            
            if (shouldSend && !batchBuffer.isEmpty()) {
                try {
                    int sentBytes = sendBatch(new ArrayList<>(batchBuffer));
                    
                    // 鏇存柊缁熻
                    sentPackets += batchBuffer.size();
                    totalSentBytes += sentBytes;
                    totalBatches++;
                    
                    batchBuffer.clear();
                    
                    // 瀹氭湡杈撳嚭缁熻淇℃伅
                    if (sentPackets % 100 == 0) {
                        Log.d(TAG, String.format("Sent %d packets in %d batches, connectionReuses=%d",
                              sentPackets, totalBatches, connectionReuses));
                    }
                    
                    // 瀹氭湡鎶ュ憡鍙戦€侀€熷害
                    reportSpeedIfNeeded();
                    
                } catch (Exception e) {
                    Log.e(TAG, "Batch downlink send failed", e);
                    closeConnection(); // 杩炴帴鍙兘鎹熷潖
                    throw new RuntimeException(e);
                }
            }
        }
    }
    
    /**
     * 鎵归噺鍙戦€佹暟鎹寘
     */
    private int sendBatch(List<HonData> batch) throws Exception {
        if (batch.isEmpty()) return 0;
        
        Socket socket = getOrCreateConnection();
        BufferedOutputStream bos = persistentOutputStream;
        
        int totalBytes = 0;
        
        // 鎵归噺鍐欏叆鎵€鏈夋暟鎹寘
        for (HonData packet : batch) {
            byte[] payload = packet.toByteArray();
            if (payload.length > 65535) {
                Log.w(TAG, "鏁版嵁鍖呰繃澶э紝璺宠繃: " + payload.length + " bytes");
                continue;
            }
            
            // 鍐欏叆闀垮害澶?
            lengthBuffer.clear();
            lengthBuffer.putShort((short) payload.length);
            bos.write(lengthBuffer.array());
            
            // 鍐欏叆鏁版嵁
            bos.write(payload);
            
            totalBytes += 2 + payload.length; // 闀垮害澶?+ 鏁版嵁
        }
        
        // 涓€娆℃€у埛鏂版墍鏈夋暟鎹?
        bos.flush();
        lastSocketUseTime = System.currentTimeMillis();
        
        if (Log.isLoggable(TAG, Log.VERBOSE)) {
            Log.v(TAG, String.format("鎵归噺鍙戦€?%d 涓寘锛屾€诲瓧鑺? %d", batch.size(), totalBytes));
        }
        
        return totalBytes;
    }
    
    /**
     * 鑾峰彇鎴栧垱寤鸿繛鎺ワ紙杩炴帴澶嶇敤浼樺寲锛?
     */
    private Socket getOrCreateConnection() throws Exception {
        // 妫€鏌ョ幇鏈夎繛鎺ユ槸鍚﹀彲鐢?
        if (persistentSocket != null && persistentSocket.isConnected() && !persistentSocket.isClosed()) {
            long idleTime = System.currentTimeMillis() - lastSocketUseTime;
            if (idleTime < CONNECTION_IDLE_TIMEOUT) {
                connectionReuses++;
                return persistentSocket;
            } else {
                Log.d(TAG, "Connection idle timeout; closing existing socket");
                closeConnection();
            }
        }
        
        // 鍒涘缓鏂拌繛鎺?
        long connectStart = System.currentTimeMillis();
        persistentSocket = node.getSocketFactory().createSocket();
        persistentSocket.connect(new InetSocketAddress(currentNeighbor, D2D_PORT), CONNECT_TIMEOUT);
        persistentSocket.setTcpNoDelay(true);                   // 绂佺敤 Nagle 绠楁硶
        persistentSocket.setKeepAlive(true);                    // 寮€鍚?TCP 淇濇椿
        persistentSocket.setSendBufferSize(SOCKET_BUFFER_SIZE);     // 澧炲ぇ鍙戦€佺紦鍐插尯
        persistentSocket.setReceiveBufferSize(SOCKET_BUFFER_SIZE);  // 澧炲ぇ鎺ユ敹缂撳啿鍖?
        persistentOutputStream = new BufferedOutputStream(persistentSocket.getOutputStream(), BUFFER_SIZE);
        
        long connectTime = System.currentTimeMillis() - connectStart;
        totalConnectionTime += connectTime;
        newConnections++;
        lastSocketUseTime = System.currentTimeMillis();
        
        Log.d(TAG, String.format("寤虹珛鏂拌繛鎺ョ敤鏃? %d ms", connectTime));
        
        return persistentSocket;
    }
    
    /**
     * 鍏抽棴杩炴帴
     */
    private void closeConnection() {
        if (socketInUse.compareAndSet(false, true)) {
            try {
                if (persistentOutputStream != null) {
                    try {
                        persistentOutputStream.close();
                    } catch (Exception ignored) {}
                    persistentOutputStream = null;
                }
                if (persistentSocket != null && !persistentSocket.isClosed()) {
                    try {
                        persistentSocket.close();
                    } catch (Exception ignored) {}
                    persistentSocket = null;
                }
            } finally {
                socketInUse.set(false);
            }
        }
    }
    
    /**
     * 鍒濆鍖栨€ц兘娴嬮噺
     */
    private void initializePerformanceMeasurement() {
        long currentTime = System.currentTimeMillis();
        speedMeasureStartTime = currentTime;
        lastSpeedReportTime = currentTime;
        totalSentBytes = 0;
        lastReportBytes = 0;
        Log.i(TAG, "寮€濮嬫€ц兘娴嬮噺 - 瀹屾暣浼樺寲鐗堟湰");
    }
    
    /**
     * 瀹氭湡鎶ュ憡鍙戦€侀€熷害
     */
    private void reportSpeedIfNeeded() {
        long currentTime = System.currentTimeMillis();
        if (currentTime - lastSpeedReportTime >= SPEED_REPORT_INTERVAL_MS) {
            // 璁＄畻褰撳墠闃舵閫熷害
            long intervalBytes = totalSentBytes - lastReportBytes;
            long intervalTime = currentTime - lastSpeedReportTime;
            double intervalSpeedKBps = (intervalBytes / 1024.0) / (intervalTime / 1000.0);
            
            // 璁＄畻鎬讳綋骞冲潎閫熷害
            long totalTime = currentTime - speedMeasureStartTime;
            double avgSpeedKBps = 0;
            if (totalTime > 0) {
                avgSpeedKBps = (totalSentBytes / 1024.0) / (totalTime / 1000.0);
            }
            
//            Log.i(TAG, String.format("涓嬭鍙戦€侀€熷害 - 褰撳墠: %.2f KB/s, 骞冲潎: %.2f KB/s, 鎬诲瓧鑺? %d, 鍖呮暟: %d, 鎵规: %d, 澶嶇敤: %d",
//                  intervalSpeedKBps, avgSpeedKBps, totalSentBytes, sentPackets, totalBatches, connectionReuses));
            
            // 鏇存柊璁板綍
            lastSpeedReportTime = currentTime;
            lastReportBytes = totalSentBytes;
        }
    }
    
    /**
     * 杈撳嚭鏈€缁堢粺璁′俊鎭?
     */
    private void reportFinalStatistics() {
        long totalTime = System.currentTimeMillis() - speedMeasureStartTime;
        double avgSpeedKBps = 0;
        double avgSpeedMBps = 0;
        
        if (totalTime > 0) {
            avgSpeedKBps = (totalSentBytes / 1024.0) / (totalTime / 1000.0);
            avgSpeedMBps = (totalSentBytes / (1024.0 * 1024.0)) / (totalTime / 1000.0);
        }
        
        Log.i(TAG, "=== 涓嬭鍙戦€佹渶缁堢粺璁★紙浼樺寲鐗堟湰锛?===");
        Log.i(TAG, String.format("鎬诲彂閫佸寘鏁? %d", sentPackets));
        Log.i(TAG, String.format("鎬诲彂閫佹壒娆? %d (骞冲潎 %.1f 鍖?鎵?", totalBatches, 
              totalBatches > 0 ? (double)sentPackets / totalBatches : 0));
        Log.i(TAG, String.format("鎬诲彂閫佸瓧鑺? %d bytes (%.2f KB, %.2f MB)", 
              totalSentBytes, totalSentBytes / 1024.0, totalSentBytes / (1024.0 * 1024.0)));
        Log.i(TAG, String.format("Total time: %.2f seconds", totalTime / 1000.0));
        Log.i(TAG, String.format("骞冲潎鍙戦€侀€熷害: %.2f KB/s (%.3f MB/s)", avgSpeedKBps, avgSpeedMBps));
        Log.i(TAG, String.format("杩炴帴缁熻: 鏂板缓 %d 娆? 澶嶇敤 %d 娆?(澶嶇敤鐜? %.1f%%)", 
              newConnections, connectionReuses, 
              newConnections + connectionReuses > 0 ? 100.0 * connectionReuses / (newConnections + connectionReuses) : 0));
        Log.i(TAG, String.format("骞冲潎杩炴帴寤虹珛鏃堕棿: %.1f ms", 
              newConnections > 0 ? (double)totalConnectionTime / newConnections : 0));
        if (sentPackets > 0) {
            Log.i(TAG, String.format("骞冲潎鍖呭ぇ灏? %.2f bytes", (double)totalSentBytes / sentPackets));
        }
        Log.i(TAG, "=========================================");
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
    
    // 鍏紑API
    public int getSentPackets() { return sentPackets; }
    public long getTotalSentBytes() { return totalSentBytes; }
    public int getTotalBatches() { return totalBatches; }
    public int getConnectionReuses() { return connectionReuses; }
    public double getCurrentSpeedKBps() {
        long totalTime = System.currentTimeMillis() - speedMeasureStartTime;
        return totalTime > 0 ? (totalSentBytes / 1024.0) / (totalTime / 1000.0) : 0;
    }
}
