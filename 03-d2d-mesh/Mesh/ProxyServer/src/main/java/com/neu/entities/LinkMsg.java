package com.neu.entities;

import com.neu.acceleration.thread.DownlinkListenerRunnable;
import com.neu.acceleration.thread.DownlinkSendRunnable;
import com.neu.acceleration.thread.PingRunnable;
import com.neu.acceleration.thread.UplinkSequenceSortRecv;
import com.neu.acceleration.thread.BitmapUplinkSequenceSortRecv;
import com.neu.acceleration.thread.EtaV2UplinkSequenceSortRecv;
import com.neu.acceleration.bitmap.BitmapAckBatcher;
import com.neu.acceleration.bitmap.BitmapAckState;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 一条连接的多路所共用的信息
 * 支持 WiFi/LTE/D2D 三路聚合
 */
public class LinkMsg {
    public boolean[] receeNum = new boolean[1000001];                        //上行数据序号记录
    public long startTime=0;                                                 //连接的开始时间
    public AtomicInteger dataCount = new AtomicInteger(0);         //收到数据包数（保证不重复收包）
    public InetAddress dstIP= null;                                          //上行目的地址
    public float delay=0;                                                    //代理-服务器延迟
    Thread pingThread;                                                       //ping线程
    public AtomicInteger dataSeq = new AtomicInteger(1);           //下行数据序号（保证不重复收包）
    public long time_receive=0;                                              //最后一次收到数据包的时间
    public long time_accpeted=0;                                             //最后一次接收数据包的时间（去重之后）
    // 三路上行排序组件（每个客户端独立）
    private UplinkSequenceSortRecv uplinkSortRecv = null;
    /** Bitmap V2 state is shared by every path belonging to this logical link. */
    private BitmapAckState bitmapAckState = new BitmapAckState();
    private BitmapAckBatcher bitmapAckBatcher;
    private BitmapUplinkSequenceSortRecv bitmapUplinkSortRecv;
    /** ETA V2 reorderer; kept separate so legacy and ETA V1 remain frozen. */
    private EtaV2UplinkSequenceSortRecv etaV2UplinkSortRecv;
    private volatile byte forcedDownlinkPath = 0;
    private volatile byte forcedD2dPathMask = 0;
    public static final byte D2D_PATH_MASK_1 = 0x01;
    public static final byte D2D_PATH_MASK_2 = 0x02;
    public static final byte D2D_PATH_MASK_ALL = D2D_PATH_MASK_1 | D2D_PATH_MASK_2;

    public LinkMsg(){
        pingThread=new Thread(new PingRunnable(this));
        pingThread.start();
    }

    /**
     * 获取上行排序组件（懒加载）
     */
    public synchronized UplinkSequenceSortRecv getUplinkSortRecv() {
        if (uplinkSortRecv == null) {
            uplinkSortRecv = new UplinkSequenceSortRecv();
        }
        return uplinkSortRecv;
    }

    public synchronized BitmapAckState getBitmapAckState() {
        return bitmapAckState;
    }

    public synchronized BitmapAckBatcher getBitmapAckBatcher(BitmapAckBatcher.FlushListener listener) {
        if (bitmapAckBatcher == null) {
            bitmapAckBatcher = new BitmapAckBatcher(bitmapAckState, listener);
        }
        return bitmapAckBatcher;
    }

    public synchronized BitmapUplinkSequenceSortRecv getBitmapUplinkSortRecv() {
        if (bitmapUplinkSortRecv == null) {
            bitmapUplinkSortRecv = new BitmapUplinkSequenceSortRecv();
        }
        return bitmapUplinkSortRecv;
    }

    public synchronized EtaV2UplinkSequenceSortRecv getEtaV2UplinkSortRecv() {
        if (etaV2UplinkSortRecv == null) {
            etaV2UplinkSortRecv = new EtaV2UplinkSequenceSortRecv();
        }
        return etaV2UplinkSortRecv;
    }

    public byte getForcedDownlinkPath() {
        return forcedDownlinkPath;
    }

    public void setForcedDownlinkPath(byte forcedDownlinkPath) {
        this.forcedDownlinkPath = forcedDownlinkPath;
        if (forcedDownlinkPath == HonHdr.PATH_D2D) {
            this.forcedD2dPathMask = D2D_PATH_MASK_1;
        } else if (forcedDownlinkPath == 0) {
            this.forcedD2dPathMask = 0;
        }
    }

    public byte getForcedD2dPathMask() {
        return forcedD2dPathMask;
    }

    public void setForcedD2dPathMask(byte forcedD2dPathMask) {
        this.forcedD2dPathMask = forcedD2dPathMask;
        this.forcedDownlinkPath = forcedD2dPathMask == 0 ? 0 : HonHdr.PATH_D2D;
    }

    public boolean isD2dPathForced(byte pathNum) {
        if (!HonHdr.isD2dPath(pathNum)) {
            return false;
        }
        byte mask = pathNum == HonHdr.PATH_D2D_2 ? D2D_PATH_MASK_2 : D2D_PATH_MASK_1;
        return (forcedD2dPathMask & mask) != 0;
    }

    public void destroy(){
        pingThread.interrupt();
        synchronized (this) {
            bitmapAckState.reset();
            if (bitmapAckBatcher != null) {
                bitmapAckBatcher.reset();
            }
            if (bitmapUplinkSortRecv != null) {
                bitmapUplinkSortRecv.reset();
            }
            if (etaV2UplinkSortRecv != null) {
                etaV2UplinkSortRecv.reset();
            }
        }
    }
    public void recreate(){
        this.receeNum = new boolean[1000001];
        this.startTime=0;
        this.dataCount = new AtomicInteger(0);
        this.dstIP= null;
        this.delay=0;
        this.pingThread.interrupt();
        this.pingThread=new Thread(new PingRunnable(this));
        pingThread.start();
        this.dataSeq = new AtomicInteger(1);
        // 重置排序组件
        this.forcedDownlinkPath = 0;
        this.forcedD2dPathMask = 0;
        if (uplinkSortRecv != null) {
            uplinkSortRecv.reset();
        }
        bitmapAckState.reset();
        if (bitmapAckBatcher != null) {
            bitmapAckBatcher.reset();
        }
        if (bitmapUplinkSortRecv != null) {
            bitmapUplinkSortRecv.reset();
        }
        if (etaV2UplinkSortRecv != null) {
            etaV2UplinkSortRecv.reset();
        }
        System.out.println("重置连接信息");
    }
    public void refreshRcvNum(){
        this.receeNum = new boolean[1000001];
        System.out.println("重置接收数组");
    }
}
