package com.neu.entities;

import com.neu.acceleration.Downlink;
import com.neu.acceleration.thread.DownlinkSendRunnable;
import com.neu.utils.HexUtil;
import com.neu.utils.Util;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;

public class MappingTable {
    int connSeq;
    byte pathNum;
    InetSocketAddress origAddr;
    InetAddress mappedIP;
    LinkedBlockingQueue<HonData> queue;
    LinkMsg linkMsg;
    Thread sendThread;
    long ackTime = 0;
    private volatile long lastSeenAt = System.currentTimeMillis();
    private volatile boolean active = true;

    public static CopyOnWriteArrayList<MappingTable> mapList = new CopyOnWriteArrayList<>();
    public static boolean[] addrPool = new boolean[256];
    public static ConcurrentHashMap<String, InetAddress> addrMap = new ConcurrentHashMap<>();

    static {
        addrPool[0] = true;
        addrPool[1] = true;
    }

    public MappingTable(int connSeq, byte pathNum, InetSocketAddress origAddr, InetAddress mappedIP,
                        LinkedBlockingQueue<HonData> queue, LinkMsg linkMsg) {
        this.connSeq = connSeq;
        this.pathNum = pathNum;
        this.origAddr = origAddr;
        this.mappedIP = mappedIP;
        this.queue = queue;
        this.linkMsg = linkMsg;
        this.sendThread = new Thread(new DownlinkSendRunnable(this));
    }

    public int getConnSeq() {
        return connSeq;
    }

    public void setConnSeq(int connSeq) {
        this.connSeq = connSeq;
    }

    public byte getPathNum() {
        return pathNum;
    }

    public InetSocketAddress getOrigAddr() {
        return origAddr;
    }

    public void setOrigAddr(InetSocketAddress origAddr) {
        this.origAddr = origAddr;
    }

    public InetAddress getOrigIp() {
        return origAddr.getAddress();
    }

    public int getOrigPort() {
        return origAddr.getPort();
    }

    public InetAddress getMappedIP() {
        return mappedIP;
    }

    public LinkedBlockingQueue<HonData> getQueue() {
        return queue;
    }

    public LinkMsg getLinkMsg() {
        return linkMsg;
    }

    public void setLinkMsg(LinkMsg linkMsg) {
        this.linkMsg = linkMsg;
    }

    public Thread getSendThread() {
        return sendThread;
    }

    public long getAckTime() {
        return ackTime;
    }

    public void setAckTime(long ackTime) {
        this.ackTime = ackTime;
    }

    public long getLastSeenAt() {
        return lastSeenAt;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public boolean isRecent(long timeoutMs) {
        return active && System.currentTimeMillis() - lastSeenAt <= timeoutMs;
    }

    public void markSeen(InetSocketAddress origAddr) {
        this.origAddr = origAddr;
        this.lastSeenAt = System.currentTimeMillis();
        this.active = true;
    }

    public static ArrayList<MappingTable> getByMappedIP(List<MappingTable> mapList, InetAddress mappedIP) {
        ArrayList<MappingTable> outputList = new ArrayList<>();
        for (MappingTable map : mapList) {
            if (map.getMappedIP() != null && map.getMappedIP().equals(mappedIP)) {
                outputList.add(map);
            }
        }
        return outputList;
    }

    public static ArrayList<MappingTable> getByConn(List<MappingTable> mapList, int connSeq) {
        ArrayList<MappingTable> outputList = new ArrayList<>();
        for (MappingTable map : mapList) {
            if (map.getConnSeq() == connSeq) {
                outputList.add(map);
            }
        }
        return outputList;
    }

    /**
     * Resolves a Bitmap V2 packet using only its authenticated outer identity.
     * Unlike update(), this method never inspects the inner IP packet and never
     * creates or rebinds a mapping.  A path is bound again only by LINK.
     */
    public static synchronized MappingTable resolveOuter(int connSeq, byte pathNum,
                                                           InetSocketAddress source) {
        if (source == null) {
            return null;
        }
        MappingTable result = null;
        for (MappingTable candidate : mapList) {
            if (!candidate.active || candidate.connSeq != connSeq
                    || candidate.pathNum != pathNum
                    || !source.equals(candidate.origAddr)) {
                continue;
            }
            // Duplicate active bindings are ambiguous and must not be guessed.
            if (result != null && result != candidate) {
                return null;
            }
            result = candidate;
        }
        return result;
    }

    /** Refreshes liveness without changing the already-bound source endpoint. */
    public synchronized void touchOuter(InetSocketAddress source) {
        if (source != null && source.equals(origAddr)) {
            lastSeenAt = System.currentTimeMillis();
            active = true;
        }
    }

    public static synchronized MappingTable update(ByteBuffer buffer, SocketAddress socketAddress) {
        InetSocketAddress origAddr = (InetSocketAddress) socketAddress;
        byte[] msg = Util.buffer2byte(buffer);
        HonData honData = new HonData(msg);
        HonHdr hdr = honData.getHdr();

        InetAddress mappedIP;
        InetAddress dstIP = null;
        byte pathNum = hdr.getPathNum();
        boolean pathControl = hdr.getType() == PacketAttribute.packetType.PATHCTRL;

        if (hdr.getType() == PacketAttribute.packetType.LINK) {
            String connID = new String(honData.getData(), StandardCharsets.UTF_8);
            mappedIP = addrMap.get(connID);
            if (mappedIP == null) {
                mappedIP = getIdleAddr();
                addrMap.put(connID, mappedIP);
            }
            System.out.println("Mapping LINK connID=" + connID + ", mappedIP=" + mappedIP);
        } else if (hdr.getType() == PacketAttribute.packetType.PATHCTRL) {
            byte[] data = honData.getData();
            if (data == null || data.length < 2) {
                return null;
            }
            int connOffset = data[0] == 2 ? 2 : 1;
            if (data.length <= connOffset) {
                return null;
            }
            String connID = new String(data, connOffset, data.length - connOffset, StandardCharsets.UTF_8);
            mappedIP = addrMap.get(connID);
            if (mappedIP == null) {
                System.out.println("PATHCTRL ignored, no mapped IP for connID=" + connID);
                return null;
            }
        } else {
            byte[] data = honData.getData();
            if (data == null || data.length < PacketAttribute.IP_HEADER || (data[0] & 0xFF) != 0x45) {
                return null;
            }
            String packetHex = HexUtil.byteToHex(data);
            mappedIP = HexUtil.hex2SrcIP(packetHex);
            dstIP = HexUtil.hex2DstIP(packetHex);
            if (!isMappedIP(mappedIP)) {
                return null;
            }
        }

        ArrayList<MappingTable> outputList = MappingTable.getByMappedIP(MappingTable.mapList, mappedIP);
        MappingTable map = getPathMap(outputList, pathNum);
        boolean exactPathMatch = map != null;

        // PATHCTRL updates the shared policy. It must never manufacture a D2D path or overwrite
        // a helper's UDP address when the control message arrives over the beneficiary's LTE.
        if (pathControl && map == null) {
            map = outputList.isEmpty() ? null : outputList.get(0);
        }

        if (map == null) {
            if (pathControl) {
                return null;
            }
            LinkMsg linkMsg = outputList.isEmpty() ? new LinkMsg() : outputList.get(0).getLinkMsg();
            if (!outputList.isEmpty()
                    && outputList.get(0).getConnSeq() != hdr.getConnSeq()) {
                if (hdr.getType() != PacketAttribute.packetType.LINK) {
                    return outputList.get(0);
                }
                linkMsg.recreate();
                for (MappingTable sibling : outputList) {
                    sibling.setConnSeq(hdr.getConnSeq());
                }
            }
            map = new MappingTable(hdr.getConnSeq(), pathNum, origAddr, mappedIP, new LinkedBlockingQueue<>(), linkMsg);
            MappingTable.mapList.add(map);
            System.out.println("Create mapping connSeq=" + map.getConnSeq() + ", path=" + map.getPathNum()
                    + ", origAddr=" + map.getOrigAddr() + ", mappedIP=" + map.getMappedIP()
                    + ", total=" + MappingTable.mapList.size());
        } else if (hdr.getType() == PacketAttribute.packetType.LINK) {
            if (map.getConnSeq() != hdr.getConnSeq()) {
                map.getLinkMsg().recreate();
                for (MappingTable sibling : outputList) {
                    sibling.setConnSeq(hdr.getConnSeq());
                }
            } else {
                map.setConnSeq(hdr.getConnSeq());
            }
            map.markSeen(origAddr);
        } else if (map.getConnSeq() != hdr.getConnSeq()) {
            System.out.println("Ignore stale packet connSeq=" + hdr.getConnSeq()
                    + ", activeConnSeq=" + map.getConnSeq() + ", mappedIP=" + mappedIP);
            return map;
        } else if (!pathControl || exactPathMatch) {
            map.markSeen(origAddr);
        }

        if (map.getLinkMsg() != null) {
            if (dstIP != null) {
                map.getLinkMsg().dstIP = dstIP;
            }
            if (hdr.getType() == PacketAttribute.packetType.PATHCTRL) {
                byte[] payload = honData.getData();
                byte mode = payload[0];
                if (mode == 2) {
                    byte mask = payload.length >= 2 ? payload[1] : LinkMsg.D2D_PATH_MASK_ALL;
                    map.getLinkMsg().setForcedD2dPathMask(mask);
                    System.out.println("PATHCTRL mappedIP=" + mappedIP + ", forcedD2dPathMask=" + mask);
                } else {
                    byte forcedPath = mode == 1 ? HonHdr.PATH_D2D : 0;
                    map.getLinkMsg().setForcedDownlinkPath(forcedPath);
                    System.out.println("PATHCTRL mappedIP=" + mappedIP + ", forcedDownlinkPath=" + forcedPath);
                }
            }
        }

        if ((!pathControl || exactPathMatch) && map.getConnSeq() == hdr.getConnSeq()) {
            map.markSeen(origAddr);
        }
        return map;
    }

    public static MappingTable getBroMap(MappingTable map) {
        ArrayList<MappingTable> mapList = getByMappedIP(MappingTable.mapList, map.getMappedIP());
        for (MappingTable m : mapList) {
            if (!m.equals(map)) {
                return m;
            }
        }
        return null;
    }

    private static MappingTable getPathMap(ArrayList<MappingTable> list, byte pathNum) {
        for (MappingTable m : list) {
            if (m.getPathNum() == pathNum) {
                return m;
            }
        }
        return null;
    }

    public static InetAddress getIdleAddr() {
        try {
            for (int i = 0; i < addrPool.length; i++) {
                if (!addrPool[i]) {
                    addrPool[i] = true;
                    return InetAddress.getByName("10.0.0." + i);
                }
            }
        } catch (UnknownHostException e) {
            throw new RuntimeException(e);
        }
        return null;
    }

    public static boolean isMappedIP(InetAddress inetAddress) {
        if (inetAddress == null) {
            return false;
        }
        String addr = inetAddress.getHostAddress();
        int pos = addr.indexOf(".", addr.indexOf(".", addr.indexOf(".") + 1) + 1);
        return pos > 0 && addr.substring(0, pos).equals("10.0.0");
    }

    public void refresh() {
        ackTime = 0;
        active = false;
        linkMsg.recreate();
        Downlink.getInstance().groupIdCount = 0;
        Downlink.getInstance().wifiPkgRecvCount.set(0);
        Downlink.getInstance().wifiPkgSendCount = 0;
        Downlink.getInstance().cellularPkgRecvCount.set(0);
        Downlink.getInstance().cellularPkgSendCount = 0;
        Downlink.getInstance().count = -1;
        Downlink.getInstance().isWifiPath = false;
        Downlink.getInstance().speedValid = false;
        Downlink.getInstance().lteSpeed = 1;
        Downlink.getInstance().wifiSpeed = 1;
    }
}
