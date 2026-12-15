package com.neu.acceleration.mesh;

import android.util.Log;
import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.controller.UplinkScheduler;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.ustadmobile.mesh.vnet.AndroidVirtualNode;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Mesh缃戠粶涓婅鏁版嵁鍙戦€佺嚎绋嬶紙UDP 妯″紡锛?
 * 浣跨敤 lib-mesh 鐨勮櫄鎷?UDP Socket 鐩存帴鍙戦€佹暟鎹寘
 * 绫讳技 lib-mesh 鍘熷娑堟伅鐨勫彂閫佹柟寮忥紝楂樻晥浣庡欢杩?
 */
public class MeshUplinkSendUdpRunnable implements Runnable {
    
    private static final String TAG = "MeshUplinkSendUDP";
    private static final int D2D_PORT = 18898;
    private static final int BATCH_SIZE = 20;
    private static final int MAX_UDP_PAYLOAD = 65000;  // UDP 鏈€澶ц礋杞?
    private static final int SPEED_REPORT_INTERVAL_MS = 500;
    
    private final AndroidVirtualNode node;
    private final MeshNeighborDiscovery neighborDiscovery;
    private final LinkedBlockingQueue<HonData> queue;
    private final Object lock;
    
    // UDP Socket
    private DatagramSocket udpSocket;
    private InetAddress currentNeighbor;
    
    // 鎵归噺鍙戦€佺紦鍐?
    private final List<HonData> batchBuffer = new ArrayList<>(BATCH_SIZE);
    
    // 缁熻淇℃伅
    private volatile boolean running = true;
    private int sentPackets = 0;
    private long totalSentBytes = 0;
    private long speedMeasureStartTime = 0;
    private long lastSpeedReportTime = 0;
    private long lastReportBytes = 0;
    private boolean isExceptionPrinted = false;
    
    public MeshUplinkSendUdpRunnable(AndroidVirtualNode node, MeshNeighborDiscovery neighborDiscovery, Object lock) {
        this.node = node;
        this.neighborDiscovery = neighborDiscovery;
        this.queue = Uplink.getInstance().d2dQueue;
        this.lock = lock;
    }
    
    @Override
    public void run() {
        Log.i(TAG, "Mesh uplink send thread started (UDP mode)");
        
        try {
            // 绛夊緟閭诲眳鍙戠幇
            waitForNeighbor();
            
            // 鍒涘缓铏氭嫙 UDP Socket
            createUdpSocket();
            
            // 娓呯┖闃熷垪涓殑鏃ф暟鎹?
            queue.clear();
            
            // 鍒濆鍖栨€ц兘娴嬮噺
            initializePerformanceMeasurement();
            
            while (running && !Thread.currentThread().isInterrupted()) {
                try {
                    // 闃诲寮忓彇绗竴涓暟鎹?
                    HonData firstData = queue.take();
                    batchBuffer.add(firstData);
                    
                    // 鎵归噺鍙栧嚭鏇村鏁版嵁锛堥潪闃诲锛?
                    queue.drainTo(batchBuffer, BATCH_SIZE - 1);
                    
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
                        Log.e(TAG, "鍙戦€佹暟鎹寘澶辫触", e);
                        isExceptionPrinted = true;
                    }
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
            Log.e(TAG, "D2D UDP uplink send thread failed", e);
        } finally {
            cleanup();
            reportFinalStatistics();
        }
    }
    
    /**
     * 绛夊緟閭诲眳鍙戠幇
     */
    private void waitForNeighbor() throws InterruptedException {
        Integer neighborAddr = neighborDiscovery.waitForNeighbor();
        if (neighborAddr == null) {
            throw new RuntimeException("No neighbor found for D2D UDP uplink sender");
        }
        
        try {
            currentNeighbor = intToInet(neighborAddr);
            Log.i(TAG, "鐩爣閭诲眳: " + currentNeighbor.getHostAddress());
        } catch (Exception e) {
            throw new RuntimeException("閭诲眳鍦板潃杞崲澶辫触", e);
        }
    }
    
    /**
     * 鍒涘缓铏氭嫙 UDP Socket
     */
    private void createUdpSocket() throws Exception {
        Log.i(TAG, "鍒涘缓 lib-mesh 铏氭嫙 UDP Socket");
        udpSocket = node.createDatagramSocket();
        Log.i(TAG, "lib-mesh UDP Socket 鍒涘缓鎴愬姛锛屾湰鍦扮鍙? " + udpSocket.getLocalPort());
    }
    
    /**
     * 鎵归噺鍙戦€佹暟鎹寘
     */
    private void sendBatch() throws Exception {
        if (udpSocket == null || batchBuffer.isEmpty()) {
            return;
        }
        
        // 妫€鏌ラ偦灞呮槸鍚﹀彉鍖?
        checkNeighborChange();
        
        for (HonData honData : batchBuffer) {
            byte[] payload = honData.toByteArray();
            if (payload.length > MAX_UDP_PAYLOAD) {
                Log.w(TAG, "鏁版嵁鍖呰繃澶э紝璺宠繃: " + payload.length + " bytes");
                continue;
            }
            
            // 鐩存帴閫氳繃 UDP 鍙戦€侊紝涓嶉渶瑕侀暱搴﹀ご
            DatagramPacket packet = new DatagramPacket(
                payload, payload.length, 
                currentNeighbor, D2D_PORT
            );
            UplinkScheduler.getInstance().probeSent(honData.getHdr());
            udpSocket.send(packet);
            
            sentPackets++;
            totalSentBytes += payload.length;
            if (honData.getHdr().getType() == com.neu.entities.PacketAttribute.packetType.DATAPKG)
                UplinkScheduler.getInstance().incrementSendCount(HonHdr.PATH_D2D);
        }
        
        // 瀹氭湡鎶ュ憡鍙戦€侀€熷害
        reportSpeedIfNeeded();
    }
    
    /**
     * 妫€鏌ラ偦灞呮槸鍚﹀彉鍖?
     */
    private void checkNeighborChange() {
        Integer neighborAddr = neighborDiscovery.getCurrentNeighbor();
        if (neighborAddr != null) {
            try {
                InetAddress newNeighbor = intToInet(neighborAddr);
                if (!newNeighbor.equals(currentNeighbor)) {
                    currentNeighbor = newNeighbor;
                    Log.i(TAG, "閭诲眳鍦板潃鍙樺寲: " + currentNeighbor.getHostAddress());
                }
            } catch (Exception e) {
                Log.w(TAG, "閭诲眳鍦板潃杞崲澶辫触", e);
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
        Log.i(TAG, "寮€濮嬫€ц兘娴嬮噺 - UDP 妯″紡");
    }
    
    /**
     * 瀹氭湡鎶ュ憡鍙戦€侀€熷害
     */
    private void reportSpeedIfNeeded() {
        long currentTime = System.currentTimeMillis();
        if (currentTime - lastSpeedReportTime >= SPEED_REPORT_INTERVAL_MS) {
            long intervalBytes = totalSentBytes - lastReportBytes;
            long intervalTime = currentTime - lastSpeedReportTime;
            double intervalSpeedKBps = (intervalBytes / 1024.0) / (intervalTime / 1000.0);
            
            long totalTime = currentTime - speedMeasureStartTime;
            double avgSpeedKBps = totalTime > 0 ? (totalSentBytes / 1024.0) / (totalTime / 1000.0) : 0;
            
            Log.i(TAG, String.format("D2D涓婅鍙戦€侀€熷害 - 褰撳墠: %.2f KB/s, 骞冲潎: %.2f KB/s, 鍖呮暟: %d",
                  intervalSpeedKBps, avgSpeedKBps, sentPackets));
            
            lastSpeedReportTime = currentTime;
            lastReportBytes = totalSentBytes;
        }
    }
    
    /**
     * 杈撳嚭鏈€缁堢粺璁′俊鎭?
     */
    private void reportFinalStatistics() {
        long totalTime = System.currentTimeMillis() - speedMeasureStartTime;
        double avgSpeedKBps = totalTime > 0 ? (totalSentBytes / 1024.0) / (totalTime / 1000.0) : 0;
        
        Log.i(TAG, "=== D2D涓婅鍙戦€佹渶缁堢粺璁★紙UDP妯″紡锛?===");
        Log.i(TAG, String.format("鎬诲彂閫佸寘鏁? %d", sentPackets));
        Log.i(TAG, String.format("鎬诲彂閫佸瓧鑺? %d bytes (%.2f KB)", totalSentBytes, totalSentBytes / 1024.0));
        Log.i(TAG, String.format("Total time: %.2f seconds", totalTime / 1000.0));
        Log.i(TAG, String.format("骞冲潎鍙戦€侀€熷害: %.2f KB/s", avgSpeedKBps));
        Log.i(TAG, "=========================================");
    }
    
    /**
     * 娓呯悊璧勬簮
     */
    private void cleanup() {
        running = false;
        if (udpSocket != null && !udpSocket.isClosed()) {
            try {
                udpSocket.close();
            } catch (Exception ignored) {}
            udpSocket = null;
        }
    }
    
    /**
     * 鍋滄绾跨▼
     */
    public void stop() {
        running = false;
        cleanup();
    }
    
    /**
     * 鑾峰彇宸插彂閫佸寘鏁?
     */
    public int getSentPackets() {
        return sentPackets;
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
}
