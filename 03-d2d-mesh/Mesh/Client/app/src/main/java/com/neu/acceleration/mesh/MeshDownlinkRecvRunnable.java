package com.neu.acceleration.mesh;

import android.util.Log;
import com.neu.acceleration.controller.Downlink;
import com.neu.acceleration.controller.UplinkScheduler;
import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.thread.SequenceSortRecv;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.LinkMsg;
import com.neu.entities.PacketAttribute;
import com.ustadmobile.mesh.vnet.AndroidVirtualNode;

import java.io.BufferedInputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Mesh缃戠粶涓嬭鏁版嵁鎺ユ敹绾跨▼
 * 鍔熻兘锛氱洃鍚琓CP杩炴帴锛屾帴鏀剁粍涓诲彂閫佺殑涓嬭鏁版嵁鍖咃紝鍐欏叆Downlink.queue
 * 鍙傜収DownlinkRecvRunnable鐨勮璁℃ā寮忥紝浼樺寲涓洪珮鏁堢殑TCP涓嬭鎺ユ敹鏈嶅姟鍣?
 */
public class MeshDownlinkRecvRunnable implements Runnable {
    
    private static final String TAG = "MeshDownlinkRecvRunnable";
    private static final int D2D_PORT = 18899; // 浣跨敤鏇撮珮鐨勭鍙ｉ伩鍏嶄笌Mesh鍐呴儴鏈嶅姟鍐茬獊
    private static final int BUFFER_SIZE = 8192;
    private static final int MAX_CLIENT_THREADS = 3;
    
    private final AndroidVirtualNode node;
    private final LinkedBlockingDeque<HonData> downlinkQueue;
    
    private ServerSocket serverSocket;
    private ExecutorService clientExecutor;
    private volatile boolean running = false;
    
    // 缁熻淇℃伅
    private int receivedPackets = 0;
    private int processedPackets = 0;
    
    // 閫熷害缁熻
    private long totalBytesReceived = 0;
    private long lastStatTime = 0;
    private long lastStatBytes = 0;
    
    public MeshDownlinkRecvRunnable(AndroidVirtualNode node) {
        this.node = node;
        this.downlinkQueue = Downlink.getInstance().queue;
        this.clientExecutor = Executors.newFixedThreadPool(MAX_CLIENT_THREADS);
    }
    
    @Override
    public void run() {
        Log.i(TAG, "Mesh涓嬭鎺ユ敹绾跨▼鍚姩");
        running = true;
        
        try {
            // 鍒涘缓TCP鏈嶅姟鍣?- 鍙傜収Mesh鐨凜hainSocketServer鏂瑰紡
            serverSocket = new ServerSocket(D2D_PORT);
            Log.i(TAG, "涓嬭鎺ユ敹鏈嶅姟鍣ㄥ凡鍚姩锛岀鍙? " + D2D_PORT);
            
            while (running && !Thread.currentThread().isInterrupted()) {
                try {
                    // 绛夊緟瀹㈡埛绔繛鎺?
                    Socket clientSocket = serverSocket.accept();
                    
                    // 浣跨敤绾跨▼姹犲鐞嗗鎴风杩炴帴
                    clientExecutor.submit(() -> handleClient(clientSocket));
                    
                } catch (Exception e) {
                    if (running) {
                        Log.e(TAG, "Accept D2D downlink client failed", e);
                        try {
                            Thread.sleep(100);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                }
            }
            
        } catch (Exception e) {
            if (running) {
                Log.e(TAG, "D2D downlink receive server failed", e);
            }
        } finally {
            cleanup();
            Log.i(TAG, "D2D downlink receive stopped, received=" + receivedPackets + ", processed=" + processedPackets);
        }
    }
    
    /**
     * 澶勭悊鍗曚釜瀹㈡埛绔繛鎺?
     */
    private void handleClient(Socket clientSocket) {
        try (BufferedInputStream bis = new BufferedInputStream(clientSocket.getInputStream(), BUFFER_SIZE)) {
            
            byte[] lengthBuffer = new byte[2];
            
            while (running && !clientSocket.isClosed()) {
                // 璇诲彇甯ч暱搴?
                if (!readFully(bis, lengthBuffer, lengthBuffer.length)) {
                    break;
                }
                
                // 瑙ｆ瀽闀垮害
                int payloadLength = Short.toUnsignedInt(ByteBuffer.wrap(lengthBuffer).getShort());
                if (payloadLength <= 0) {
                    Log.w(TAG, "鏃犳晥鐨刾ayload闀垮害: " + payloadLength);
                    break;
                }
                
                // 璇诲彇瀹屾暣payload
                byte[] payload = new byte[payloadLength];
                if (!readFully(bis, payload, payloadLength)) {
                    break;
                }
                
                // 澶勭悊鎺ユ敹鍒扮殑涓嬭鏁版嵁鍖?
                handleDownlinkPacket(payload);
                receivedPackets++;
                
                // 鏇存柊瀛楄妭缁熻
                totalBytesReceived += payloadLength;
                
                // 姣忕杈撳嚭涓€娆￠€熷害缁熻
                long now = System.currentTimeMillis();
                if (lastStatTime == 0) {
                    lastStatTime = now;
                    lastStatBytes = totalBytesReceived;
                } else if (now - lastStatTime >= 1000) {
                    long bytesDelta = totalBytesReceived - lastStatBytes;
                    long timeDelta = now - lastStatTime;
                    double speedKBps = (bytesDelta * 1000.0) / (timeDelta * 1024.0);
                    double speedMbps = (bytesDelta * 8.0 * 1000.0) / (timeDelta * 1000000.0);
                    Log.i(TAG, String.format("D2D涓嬭閫熷害: %.2f KB/s (%.2f Mbps), 鍖呮暟=%d", 
                            speedKBps, speedMbps, receivedPackets));
                    lastStatTime = now;
                    lastStatBytes = totalBytesReceived;
                }
                
            }
            
        } catch (Exception e) {
            Log.w(TAG, "Handle D2D downlink client failed", e);
        } finally {
            try {
                clientSocket.close();
            } catch (Exception ignored) {}
        }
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
     * 澶勭悊鎺ユ敹鍒扮殑涓嬭鏁版嵁鍖?
     */
    private void handleDownlinkPacket(byte[] data) {
        try {
            // 瑙ｆ瀽HonData
            HonData receivedPacket = new HonData(data);
            if (receivedPacket.getHdr().getConnSeq() != Uplink.getInstance().getConnSeq()) {
                Log.w(TAG, "Ignoring downlink for another connSeq="
                        + receivedPacket.getHdr().getConnSeq());
                return;
            }
            PacketAttribute.packetType type = receivedPacket.getHdr().getType();

            if (type == PacketAttribute.packetType.PROBEPKG) {
                UplinkScheduler.getInstance().probeReply(receivedPacket.getHdr());
                return;
            }

            if (type == PacketAttribute.packetType.LINK) {
                handleLink(receivedPacket);
                processedPackets++;
                return;
            }

            if (type == PacketAttribute.packetType.PATHCTRL) {
                Log.i(TAG, "Received PATHCTRL response on D2D downlink");
                processedPackets++;
                return;
            }

            if (type == PacketAttribute.packetType.ACKPKG) {
                // Packets on this downlink connection came from the helper's
                // relay queue and therefore carry the proxy's end-to-end ACK.
                UplinkScheduler scheduler = UplinkScheduler.getInstance();
                if (!receivedPacket.getHdr().isEtaV2Packet()) {
                    scheduler.handleAck(
                            receivedPacket.getHdr().getPathNum(),
                            receivedPacket.getHdr().getDataSeq());
                }
                processedPackets++;
                return;
            }

            if (type == PacketAttribute.packetType.DELIVERY_ACK) {
                // Ignore delayed delivery feedback from retired V2 sessions.
                return;
            }
            
            // 楠岃瘉鏄惁涓轰笅琛屾暟鎹寘
            if (receivedPacket.getHdr().getPathNum() != HonHdr.PATH_DOWN
                    && !HonHdr.isD2dPath(receivedPacket.getHdr().getPathNum())) {
                Log.w(TAG, "鍦ㄤ笅琛屾帴鏀朵腑鏀跺埌闈炰笅琛屾暟鎹寘锛岃矾寰?" + receivedPacket.getHdr().getPathNum());
                return;
            }
            
            // 鎭㈠鍘熷璺緞淇℃伅骞跺啓鍏ヤ笅琛岄槦鍒?
            restoreAndEnqueuePacket(receivedPacket);
            processedPackets++;
            
            // 瀹氭湡杈撳嚭缁熻淇℃伅
            if (processedPackets % 50 == 0) {
                Log.d(TAG, "宸插鐞?" + processedPackets + " 涓笅琛屾暟鎹寘");
            }
            
        } catch (Exception e) {
            Log.e(TAG, "Handle D2D downlink packet failed", e);
        }
    }

    /**
     * 鎭㈠鍘熷璺緞淇℃伅骞跺皢鏁版嵁鍖呮斁鍏ヤ笅琛屾帓搴忛槦鍒?
     * 閫氳繃 SequenceSortRecv 涓?WiFi/LTE 涓嬭鏁版嵁姹囧悎
     */
    private void restoreAndEnqueuePacket(HonData downlinkPacket) {
        try {
            HonHdr originalHdr = downlinkPacket.getHdr();
            byte d2dPath = HonHdr.isD2dPath(originalHdr.getPathNum())
                    ? originalHdr.getPathNum()
                    : HonHdr.PATH_D2D_1;
            if (originalHdr.getGroupId() < 0) {
                if (originalHdr.getPathNum() == HonHdr.PATH_DOWN) {
                    originalHdr.setPathNum(d2dPath);
                }
                downlinkQueue.put(downlinkPacket);
                if (Log.isLoggable(TAG, Log.DEBUG)) {
                    Log.d(TAG, "D2D downlink packet enqueued directly");
                }
                return;
            }
            
            // 鍒涘缓鏍囪涓?D2D 璺緞鐨勬暟鎹寘
            HonHdr d2dHdr = new HonHdr(
                originalHdr.getType(),
                d2dPath,
                originalHdr.getProbeSeq(),
                originalHdr.getPathSeq(),
                originalHdr.getDataSeq(),
                originalHdr.getConnSeq(),
                originalHdr.getGroupId()
            );
            
            HonData d2dPacket = new HonData(d2dHdr, downlinkPacket.getData());
            
            // 閫氳繃 SequenceSortRecv.put() 鍙備笌涓?WiFi/LTE 鐨勪笁璺帓搴?
            SequenceSortRecv.getInstance().put(d2dPacket, HonHdr.getPathName(d2dPath));
            
            if (Log.isLoggable(TAG, Log.DEBUG)) {
                Log.d(TAG, "D2D涓嬭鏁版嵁鍖呭凡閫氳繃鎺掑簭鍣ㄥ鐞嗭紝groupId=" + originalHdr.getGroupId());
            }
            
        } catch (Exception e) {
            Log.e(TAG, "Restore D2D downlink packet failed", e);
        }
    }
    
    /**
     * 鍋滄鎺ユ敹鏈嶅姟
     */
    public void stop() {
        running = false;
        cleanup();
    }

    private void handleLink(HonData packet) {
        try {
            InetAddress mappedIP = InetAddress.getByAddress(packet.getData());
            LinkMsg.getInstance().setMappedIP(mappedIP.getHostAddress());
            LinkMsg.getInstance().setLastDataSeq(0);
            UplinkScheduler.getInstance().handlePathResponse(packet.getHdr().getPathNum());
            Log.i(TAG, "Mapped IP learned from D2D LINK: " + mappedIP.getHostAddress());
        } catch (UnknownHostException e) {
            Log.e(TAG, "Invalid D2D LINK mapped IP", e);
        }
    }
    
    /**
     * 娓呯悊璧勬簮
     */
    private void cleanup() {
        running = false;
        
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (Exception e) {
                Log.w(TAG, "鍏抽棴鏈嶅姟鍣⊿ocket寮傚父", e);
            }
        }
        
        if (clientExecutor != null && !clientExecutor.isShutdown()) {
            clientExecutor.shutdownNow();
        }
    }
    
    /**
     * 鑾峰彇鎺ユ敹缁熻淇℃伅
     */
    public int getReceivedPackets() {
        return receivedPackets;
    }
    
    public int getProcessedPackets() {
        return processedPackets;
    }
}
