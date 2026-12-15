/**
 * 1.从tun读取数据包
 * 2.根据收到数据包的映射ip，分配一个线程专门用于初始化发送线程
 * 3.遍历映射表，找到对应的队列并将数据包放入
 * 4.发送线程从对应的队列中取出数据包，发往客户端
 */

package com.neu.acceleration;

import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.*;
import com.neu.entities.HonHdr;
import com.neu.entities.node.ProxyServer;
import com.neu.acceleration.debug.Output;
import com.neu.utils.HexUtil;
import com.neu.utils.Util;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

public class Downlink {
    private static Downlink instance = null;
    private Thread recvThread = null;

    private LinkedBlockingQueue<HonData> downlinkWiFiQueue = null;
    private LinkedBlockingQueue<HonData> downlinkLTEQueue = null;
    private LinkedBlockingQueue<HonData> downlinkD2DQueue = null;  // D2D 路径队列
    private MappingTable downlinkD2DMap = null;
    private final ArrayList<MappingTable> activeD2DMaps = new ArrayList<>();

    public HashMap<InetAddress, AtomicInteger> listenerThreadList = new HashMap<>();

    private long timeTunRead = 0;
    public int groupIdCount = 0;
    public int wifiPkgSendCount = 0;
    public AtomicInteger wifiPkgRecvCount = new AtomicInteger(0);
    public int cellularPkgSendCount = 0;
    public AtomicInteger cellularPkgRecvCount = new AtomicInteger(0);
    public int wifiSpeed = 1;
    public int lteSpeed = 1;
    public boolean speedValid = false;
    public int count = -1;
    public boolean isWifiPath = false;

    // LTE + D2D 双路均衡调度
    private int lteD2dBatchCount = 0;    // 当前批次内的包计数
    private boolean isLtePath = true;    // true=LTE, false=D2D
    private static final int DUAL_PATH_BATCH_SIZE = 32;  // 每 32 个包切换路径

    private int d2dMultiBatchCount = 0;
    private int d2dMultiGroupIdCount = 0;

    private static final long PATH_STALE_MS = 6000;

    public static Downlink getInstance() {
        if (instance == null) {
            synchronized (Downlink.class) {
                if (instance == null) {
                    instance = new Downlink();
                }
            }
        }
        return instance;
    }

    /**
     * 根据每一个从tun中读到的包的mappedIP，分配一个listenerThread线程
     */
    private MappingTable initSend(InetAddress mappedIP) {
        MappingTable mappingTable = null;
        downlinkLTEQueue = null;
        downlinkWiFiQueue = null;
        downlinkD2DQueue = null;  // 重置 D2D 队列
        downlinkD2DMap = null;
        activeD2DMaps.clear();

        ArrayList<MappingTable> outputList = MappingTable.getByMappedIP(MappingTable.mapList, mappedIP);
        if (outputList.isEmpty())
            return null;

        LinkMsg linkMsg = outputList.get(0).getLinkMsg();
        byte forcedPath = linkMsg.getForcedDownlinkPath();
        byte forcedD2dMask = linkMsg.getForcedD2dPathMask();

        for (MappingTable map : outputList) {
            byte pathNum = map.getPathNum();
            if (forcedPath != 0) {
                if (HonHdr.isD2dPath(pathNum)) {
                    if (!linkMsg.isD2dPathForced(pathNum)) {
                        continue;
                    }
                } else if (pathNum != forcedPath) {
                    continue;
                }
            }
            if (forcedPath == HonHdr.PATH_D2D && forcedD2dMask != 0 && !HonHdr.isD2dPath(pathNum)) {
                continue;
            }
            if ((forcedPath == 0 || HonHdr.isD2dPath(pathNum)) && !map.isRecent(PATH_STALE_MS)) {
                continue;
            }
            mappingTable = map;
            if (pathNum == HonHdr.PATH_LTE) {
                downlinkLTEQueue = map.getQueue();
            } else if (HonHdr.isD2dPath(pathNum)) {
                downlinkD2DQueue = map.getQueue();  // D2D 路径
                downlinkD2DMap = map;
                activeD2DMaps.add(map);
            } else {
                downlinkWiFiQueue = map.getQueue();  // WiFi 或其他
            }
            if (!map.getSendThread().isAlive())
                map.getSendThread().start();
        }
        return mappingTable;
    }

    /**
     * 直接从IP头提取目的地址（IPv4），避免hex转换开销
     */
    private InetAddress extractDstIP(byte[] data) {
        if (data.length < 20) return null;
        try {
            byte[] addr = new byte[]{data[16], data[17], data[18], data[19]};
            return InetAddress.getByAddress(addr);
        } catch (UnknownHostException e) {
            return null;
        }
    }

    /**
     * 创建 HonData 包，封装通用逻辑
     */
    private HonData createHonData(byte pathNum, MappingTable map, byte[] msg, int groupId) {
        HonHdr hdr = new HonHdr(PacketAttribute.packetType.DATAPKG, pathNum, 1, 1,
                map.getLinkMsg().dataSeq.get(), map.getConnSeq(), groupId);

        // 若包序号到达阈值，重置包序号
        if (map.getLinkMsg().dataSeq.get() >= 1000000) {
            map.getLinkMsg().dataSeq.set(0);  // 正确使用 set() 而不是 new
            hdr.setType(PacketAttribute.packetType.NAKPKG);
        }

        if (Output.showPacketDelay)
            hdr.setTimeStamp(timeTunRead);

        return new HonData(hdr, msg);
    }

    public void run() {
        recvThread = new Thread(() -> {
            if (Output.showThreadMsg)
                System.out.println("running downlinkRecvThread!");

            // ByteBuffer 移到循环外，避免重复分配
            ByteBuffer byteBuffer = ByteBuffer.allocate(1600);

            while (!Thread.currentThread().isInterrupted()) {
                try {
                    byteBuffer.clear();
                    ProxyServer.getTun().read(byteBuffer);

                    if (Output.showPacketDelay) {
                        timeTunRead = System.nanoTime();
                    }

                    // 非阻塞式读tun，如果读到空值就跳过本次循环
                    if (byteBuffer.position() == 0) continue;

                    byteBuffer.flip();

                    // 只调用一次 buffer2byte
                    byte[] msg = Util.buffer2byte(byteBuffer);

                    // 时延分解测试
                    if (Output.showKernelDelay) {
                        handleKernelDelay(msg);
                    }

                    if (Output.showPacketDetail) {
                        System.out.println("Down_bytebuffer.position: " + byteBuffer.position());
                        System.out.println("Down_bytebuffer.limit: " + byteBuffer.limit());
                        System.out.println("Down_bytebuffer.capacity: " + byteBuffer.capacity());
                        System.out.println("接收到服务端数据包,Downlink_tun:" + HexUtil.byteToHex(msg));
                    }

                    // 直接从 IP 头解析目的地址，避免 hex 转换
                    InetAddress mappedIP = extractDstIP(msg);
                    if (mappedIP == null) continue;

                    MappingTable map = initSend(mappedIP);
                    if (map == null) continue;

                    // 处理双路/单路发送逻辑
                    handlePacketSend(map, msg);

                } catch (IOException e) {
                    e.printStackTrace();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }

            if (Output.showThreadMsg)
                System.out.println("downlinkRecvThread closed!");
        });
        recvThread.start();
    }

    private void handlePacketSend(MappingTable map, byte[] msg) throws InterruptedException {
        if (msg.length == 0) return;
        if (map.getLinkMsg().getForcedDownlinkPath() == HonHdr.PATH_D2D) {
            MappingTable d2dMap = chooseD2DMap();
            if (d2dMap != null) {
                int groupId = activeD2DMaps.size() > 1 ? d2dMultiGroupIdCount : -1;
                d2dMap.getQueue().put(createHonData(d2dMap.getPathNum(), d2dMap, msg, groupId));
                map.getLinkMsg().dataSeq.incrementAndGet();
                if (activeD2DMaps.size() > 1) {
                    advanceD2dGroup();
                }
            }
            return;
        }

        // 统计可用路径数量
        int availablePaths = 0;
        if (downlinkWiFiQueue != null) availablePaths++;
        if (downlinkLTEQueue != null) availablePaths++;
        if (!activeD2DMaps.isEmpty()) availablePaths++;

        if (availablePaths >= 2 && downlinkWiFiQueue != null && downlinkLTEQueue != null) {
            // WiFi + LTE 双路可用，进行调度
            updateScheduling();

            if (isWifiPath) {
                wifiPkgSendCount++;
                downlinkWiFiQueue.put(createHonData(HonHdr.PATH_WIFI, map, msg, groupIdCount));
            } else {
                cellularPkgSendCount++;
                downlinkLTEQueue.put(createHonData(HonHdr.PATH_LTE, map, msg, groupIdCount));
            }
        } else if (availablePaths >= 2 && downlinkLTEQueue != null && !activeD2DMaps.isEmpty()) {
            // LTE + D2D 双路可用，均衡调度
            lteD2dBatchCount++;
            if (lteD2dBatchCount > DUAL_PATH_BATCH_SIZE) {
                lteD2dBatchCount = 1;
                isLtePath = !isLtePath;  // 切换路径
            }

            if (isLtePath) {
                cellularPkgSendCount++;
                downlinkLTEQueue.put(createHonData(HonHdr.PATH_LTE, map, msg, groupIdCount));
            } else {
                MappingTable d2dMap = chooseD2DMap();
                if (d2dMap != null) {
                    d2dMap.getQueue().put(createHonData(d2dMap.getPathNum(), d2dMap, msg, groupIdCount));
                }
            }
        } else if (!activeD2DMaps.isEmpty()) {
            // 只有 D2D 路径可用
            MappingTable d2dMap = chooseD2DMap();
            if (d2dMap != null) {
                int groupId = activeD2DMaps.size() > 1 ? d2dMultiGroupIdCount : -1;
                d2dMap.getQueue().put(createHonData(d2dMap.getPathNum(), d2dMap, msg, groupId));
                if (activeD2DMaps.size() > 1) {
                    advanceD2dGroup();
                }
            }
        } else if (downlinkWiFiQueue != null) {
            // 只有 WiFi 可用
            downlinkWiFiQueue.put(createHonData(HonHdr.PATH_WIFI, map, msg, -1));
        } else if (downlinkLTEQueue != null) {
            // 只有 LTE 可用
            downlinkLTEQueue.put(createHonData(HonHdr.PATH_LTE, map, msg, -1));
        }

        map.getLinkMsg().dataSeq.incrementAndGet();
    }

    private MappingTable chooseD2DMap() {
        if (activeD2DMaps.isEmpty()) {
            return null;
        }
        if (activeD2DMaps.size() == 1) {
            return activeD2DMaps.get(0);
        }
        return activeD2DMaps.get(d2dMultiGroupIdCount % activeD2DMaps.size());
    }

    private void advanceD2dGroup() {
        d2dMultiBatchCount++;
        if (d2dMultiBatchCount >= DUAL_PATH_BATCH_SIZE) {
            d2dMultiBatchCount = 0;
            d2dMultiGroupIdCount++;
        }
    }

    private void updateScheduling() {
        if (count == 31) {
            count = 0;
            groupIdCount++;

            if (wifiSpeed > 50 && lteSpeed > 50) {
                speedValid = true;
            }

            String logPrefix = speedValid ?
                    "(wifiCount-wifiRecvCount)/wifiSpeed (lteCount-lteRecvCount)/lteSpeed" :
                    "(wifiCount-wifiRecvCount) (lteCount-lteRecvCount)";

            System.out.println(logPrefix + "  (" + wifiPkgSendCount + "-" + wifiPkgRecvCount.get() + ")" +
                    (speedValid ? "/" + wifiSpeed : "") +
                    "  (" + cellularPkgSendCount + "-" + cellularPkgRecvCount.get() + ")" +
                    (speedValid ? "/" + lteSpeed : ""));

            if ((wifiPkgSendCount - wifiPkgRecvCount.get()) / 4 <= (cellularPkgSendCount - cellularPkgRecvCount.get()) / 6) {
                isWifiPath = true;
                wifiSpeed++;
            } else {
                isWifiPath = false;
                lteSpeed++;
            }
        } else {
            count++;
        }
    }

    private void handleKernelDelay(byte[] packet) {
        int headerLen = PacketAttribute.IP_HEADER + PacketAttribute.UDP_HEADER;
        if (packet.length <= headerLen) return;

        byte[] data = new byte[packet.length - headerLen];
        Util.byteSpliter(packet, headerLen, new byte[headerLen], data);
        ByteBuffer buffer = Util.byte2Byffer(data);

        if (buffer.remaining() == TestData.length()) {
            TestData testData = new TestData(buffer);
            if (testData.getCRC() == 114514) {
                long time = testData.getBackTime();
                DelayCount.printDelay(DelayCount.getNanoDelay(time), DelayCount.Type.kernel);
            }
        }
    }
}
