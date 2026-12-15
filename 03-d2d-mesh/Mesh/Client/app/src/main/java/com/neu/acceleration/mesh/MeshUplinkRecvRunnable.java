package com.neu.acceleration.mesh;

import android.util.Log;
import com.neu.acceleration.d2d.ConnectionIdentity;
import com.neu.acceleration.d2d.PeerHelloCodec;
import com.neu.acceleration.d2d.RelaySessionRegistry;
import com.neu.acceleration.d2d.RelayTrafficRecorder;
import com.neu.acceleration.d2d.RelayTrafficStats;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;
import com.ustadmobile.mesh.vnet.AndroidVirtualNode;

import java.io.BufferedInputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Mesh缃戠粶涓婅鏁版嵁鎺ユ敹绾跨▼
 * 鍔熻兘锛氱洃鍚琓CP杩炴帴锛屾帴鏀堕偦灞呭彂閫佺殑鏁版嵁鍖咃紝鍒嗗彂鍒版湰鍦癠plink闃熷垪杩涜鍙岃矾杞彂
 * 鍙傜収DownlinkRecvRunnable鐨勮璁℃ā寮忥紝浼樺寲涓洪珮鏁堢殑TCP鏈嶅姟鍣?
 */
public class MeshUplinkRecvRunnable implements Runnable {
    
    private static final String TAG = "MeshUplinkRecvRunnable";
    private static final int D2D_PORT = 18898; // 浣跨敤鏇撮珮鐨勭鍙ｉ伩鍏嶄笌Mesh鍐呴儴鏈嶅姟鍐茬獊
    private static final int BUFFER_SIZE = 8192;
    private static final int MAX_CLIENT_THREADS = 5;
    
    private final AndroidVirtualNode node;
    private final RelaySessionRegistry sessionRegistry;
    private final RelayTrafficRecorder trafficRecorder;
    
    private ServerSocket serverSocket;
    private ExecutorService clientExecutor;
    private volatile boolean running = false;
    
    // 缁熻淇℃伅
    private int receivedPackets = 0;
    private int processedPackets = 0;
    private int acksSent = 0;  // 鐢ㄤ簬璺熻釜鍙戦€佺殑 ACK 鏁伴噺
    
    public MeshUplinkRecvRunnable(AndroidVirtualNode node) {
        this(node, RelaySessionRegistry.shared(), RelayTrafficStats.shared());
    }

    public MeshUplinkRecvRunnable(AndroidVirtualNode node, RelaySessionRegistry sessionRegistry) {
        this(node, sessionRegistry, RelayTrafficStats.shared());
    }

    MeshUplinkRecvRunnable(AndroidVirtualNode node, RelaySessionRegistry sessionRegistry,
                           RelayTrafficRecorder trafficRecorder) {
        this.node = node;
        this.sessionRegistry = sessionRegistry;
        this.trafficRecorder = trafficRecorder;
        this.clientExecutor = Executors.newFixedThreadPool(MAX_CLIENT_THREADS);
    }
    
    @Override
    public void run() {
        Log.i(TAG, "Mesh涓婅鎺ユ敹绾跨▼鍚姩");
        running = true;
        
        try {
            // 鍒涘缓TCP鏈嶅姟鍣?- 鍙傜収Mesh鐨凜hainSocketServer鏂瑰紡
            serverSocket = new ServerSocket(D2D_PORT);
            Log.i(TAG, "涓婅鎺ユ敹鏈嶅姟鍣ㄥ凡鍚姩锛岀鍙? " + D2D_PORT);
            
            while (running && !Thread.currentThread().isInterrupted()) {
                try {
                    // 绛夊緟瀹㈡埛绔繛鎺?
                    Socket clientSocket = serverSocket.accept();
                    
                    // 浣跨敤绾跨▼姹犲鐞嗗鎴风杩炴帴锛屾彁楂樺苟鍙戞€ц兘
                    clientExecutor.submit(() -> handleClient(clientSocket));
                    
                } catch (Exception e) {
                    if (running) {
                        Log.e(TAG, "Accept D2D uplink client failed", e);
                        // 鐭殏绛夊緟鍚庣户缁?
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
                Log.e(TAG, "D2D uplink receive server failed", e);
            }
        } finally {
            cleanup();
            Log.i(TAG, "D2D uplink receive stopped, received=" + receivedPackets + ", processed=" + processedPackets);
        }
    }
    
    /**
     * 澶勭悊鍗曚釜瀹㈡埛绔繛鎺?
     */
    private void handleClient(Socket clientSocket) {
        try (BufferedInputStream bis = new BufferedInputStream(clientSocket.getInputStream(), BUFFER_SIZE)) {
            PeerConnectionContext context = new PeerConnectionContext();
            byte[] lengthBuffer = new byte[2];
            
            while (running && !clientSocket.isClosed()) {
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

                if (!handleReceivedPacket(payload, clientSocket, context)) {
                    break;
                }
                receivedPackets++;
                
            }
            
        } catch (Exception e) {
            Log.w(TAG, "Handle D2D uplink client failed", e);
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
     * 澶勭悊鎺ユ敹鍒扮殑鏁版嵁鍖?
     */
    private boolean handleReceivedPacket(byte[] data, Socket clientSocket, PeerConnectionContext context) {
        try {
            HonData receivedPacket = new HonData(data);
            HonHdr hdr = receivedPacket.getHdr();

            if (hdr.getType() == PacketAttribute.packetType.PEERHELLO) {
                return handlePeerHello(receivedPacket, clientSocket, context);
            }
            if (context.connSeq == null || context.connSeq != hdr.getConnSeq()) {
                Log.w(TAG, "Dropping packet before PEERHELLO or with mismatched connSeq="
                        + hdr.getConnSeq());
                return false;
            }

            // ==== D2D ACK 鍥炰紶锛氱珛鍗冲彂閫?ACK 缁欎富璁惧 ====
            if (HonHdr.isD2dPath(hdr.getPathNum()) && hdr.getGroupId() >= 0) {
                sendD2dAck(receivedPacket, clientSocket);
            }

            
            // 鍒嗗彂鍒版湰鍦伴槦鍒楄繘琛屽弻璺浆鍙?
            distributeToLocalQueues(receivedPacket);
            processedPackets++;
            
            // 瀹氭湡杈撳嚭缁熻淇℃伅
            if (processedPackets % 100 == 0) {
                Log.d(TAG, "宸插鐞?" + processedPackets + " 涓笂琛屾暟鎹寘锛屽彂閫?" + acksSent + " 涓?D2D ACK");
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Handle D2D uplink packet failed", e);
            return false;
        }
    }

    private boolean handlePeerHello(HonData packet, Socket clientSocket, PeerConnectionContext context) {
        PeerHelloCodec.Status status;
        try {
            PeerHelloCodec.Request request = PeerHelloCodec.decodeRequest(packet.getData());
            int expectedConnSeq = ConnectionIdentity.deriveConnSeq(request.getSessionId(), request.getAndroidId());
            status = expectedConnSeq == packet.getHdr().getConnSeq()
                    ? sessionRegistry.register(expectedConnSeq, request)
                    : PeerHelloCodec.Status.IDENTITY_CONFLICT;
            if (status == PeerHelloCodec.Status.ACCEPTED) {
                context.connSeq = expectedConnSeq;
            }
        } catch (IllegalArgumentException e) {
            Log.w(TAG, "Invalid PEERHELLO request", e);
            status = PeerHelloCodec.Status.IDENTITY_CONFLICT;
        }

        HonHdr requestHdr = packet.getHdr();
        HonHdr responseHdr = new HonHdr(PacketAttribute.packetType.PEERHELLO,
                requestHdr.getPathNum(), requestHdr.getProbeSeq(), requestHdr.getPathSeq(),
                requestHdr.getDataSeq(), requestHdr.getConnSeq(), -1);
        HonData response = new HonData(responseHdr,
                PeerHelloCodec.encodeResponse(new PeerHelloCodec.Response(status)));
        try {
            writeFramed(clientSocket.getOutputStream(), response.toByteArray());
        } catch (Exception e) {
            Log.w(TAG, "Failed to send PEERHELLO response", e);
            return false;
        }
        return status == PeerHelloCodec.Status.ACCEPTED;
    }

    private void writeFramed(OutputStream output, byte[] payload) throws Exception {
        ByteBuffer lengthBuffer = ByteBuffer.allocate(2);
        lengthBuffer.putShort((short) payload.length);
        output.write(lengthBuffer.array());
        output.write(payload);
        output.flush();
    }
    
    /**
     * 鍙戦€?D2D ACK 缁欎富璁惧
     * 杈呭姪璁惧鏀跺埌涓昏澶囩殑 D2D 鏁版嵁鍚庯紝绔嬪嵆鍥炰紶 ACK
     */
    private void sendD2dAck(HonData receivedPacket, Socket clientSocket) {
        try {
            HonHdr originalHdr = receivedPacket.getHdr();
            
            // 鍒涘缓 ACK 鍖?
            HonHdr ackHdr = new HonHdr(
                PacketAttribute.packetType.ACKPKG,
                originalHdr.getPathNum(),
                originalHdr.getProbeSeq(),
                originalHdr.getPathSeq(),
                originalHdr.getDataSeq(),
                originalHdr.getConnSeq(),
                originalHdr.getGroupId()
            );
            
            HonData ackPacket = new HonData(ackHdr, new byte[0]);
            byte[] ackData = ackPacket.toByteArray();
            
            // 閫氳繃 TCP 杩炴帴鍙戦€?ACK
            if (clientSocket != null && !clientSocket.isClosed()) {
                writeFramed(clientSocket.getOutputStream(), ackData);
                acksSent++;
            }
            
        } catch (Exception e) {
            Log.w(TAG, "鍙戦€?D2D ACK 澶辫触", e);
        }
    }
    
    /**
     * 灏嗘暟鎹寘鍒嗗彂鍒版湰鍦伴槦鍒?
     * 淇濈暀鍘熷璺緞鏍囪瘑 PATH_D2D锛岃浠ｇ悊鏈嶅姟鍣ㄨ兘姝ｇ‘璇嗗埆涓夎矾鏁版嵁
     * 杈呭姪璁惧鍙湁 LTE 鍙互杩炲缃戯紝鎵€浠ラ€氳繃 LTE 闃熷垪鍙戦€?
     */
    boolean distributeToLocalQueues(HonData originalPacket) {
        try {
            boolean accepted = sessionRegistry.offerUplink(originalPacket);
            trafficRecorder.record(RelayTrafficStats.Leg.D2D_UPLINK_RECEIVED,
                    originalPacket, RelayTrafficStats.wireBytes(originalPacket), accepted);
            if (!accepted) {
                Log.w(TAG, "Relay session uplink queue unavailable, connSeq="
                        + originalPacket.getHdr().getConnSeq());
            }
            return accepted;
        } catch (Exception e) {
            Log.e(TAG, "鍒嗗彂鏁版嵁鍖呭埌鏈湴闃熷垪澶辫触", e);
            return false;
        }
    }
    
    /**
     * 涓烘寚瀹氳矾寰勫垱寤烘暟鎹寘
     */
    private HonData createPacketForPath(HonData originalPacket, byte pathType) {
        try {
            HonHdr originalHdr = originalPacket.getHdr();
            HonHdr newHdr = new HonHdr(
                originalHdr.getType(),
                pathType,
                originalHdr.getProbeSeq(),
                originalHdr.getPathSeq(),
                originalHdr.getDataSeq(),
                originalHdr.getConnSeq(),
                originalHdr.getGroupId()  // 娣诲姞 groupId 鍙傛暟
            );
            return new HonData(newHdr, originalPacket.getData());
        } catch (Exception e) {
            Log.e(TAG, "Create packet for path failed", e);
            throw e;
        }
    }
    
    /**
     * 鍋滄鎺ユ敹鏈嶅姟
     */
    public void stop() {
        running = false;
        cleanup();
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

    private static final class PeerConnectionContext {
        private Integer connSeq;
    }
}
