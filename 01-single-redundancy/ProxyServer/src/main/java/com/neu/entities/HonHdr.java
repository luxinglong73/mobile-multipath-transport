package com.neu.entities;

import com.neu.utils.Util;

import java.nio.ByteBuffer;


/**
 *
 * Splb头部
 * 新增两个标识：
 * 1.设备连接标识connSeq--标识一台设备的连接，即便地址端口或者路径发生变化，只要connSeq一致则表明包来自同一个客户端
 * 2.路径标识pathNum--置1表示wifi一路，置2表示lte一路,默认置0表示没有在多路径上传输
 *
 */
public class HonHdr implements Comparable<HonHdr>{
    long timeStamp = 0L; //时间戳
    int probeSeq;   //探测序号
    int pathSeq;    //路径序号
    int dataSeq;    //数据序号
    int connSeq;    //连接序号
    PacketAttribute.packetType type; //包类型
    byte pathNum=0;   //子路径编码

    public static final byte PATH_WIFI=1;
    public static final byte PATH_LTE=2;
    public static final byte PATH_DUAL=3;


    public HonHdr(PacketAttribute.packetType t, byte pathNum, int probeSeq, int pathSeq, int dataSeq,int connSeq){
        this.type = t;
        this.pathNum = pathNum;
        this.probeSeq = probeSeq;
        this.pathSeq = pathSeq;
        this.dataSeq = dataSeq;
        this.connSeq = connSeq;
    }
    public HonHdr(byte[] hdr){
        if (hdr == null || hdr.length < 26) throw new IllegalArgumentException("Short 26-byte header");
        ByteBuffer byteBuffer = ByteBuffer.wrap(hdr);
        this.timeStamp = byteBuffer.getLong();
        this.probeSeq = byteBuffer.getInt();
        this.pathSeq = byteBuffer.getInt();
        this.dataSeq = byteBuffer.getInt();
        this.connSeq=byteBuffer.getInt();
        byte t = byteBuffer.get();
        switch (t){
            case (byte)0:
                this.type = PacketAttribute.packetType.DATAPKG;break;
            case (byte)1:
                this.type = PacketAttribute.packetType.PROBEPKG;break;
            case (byte)2:
                this.type = PacketAttribute.packetType.ACKPKG;break;
            case (byte)3:
                this.type = PacketAttribute.packetType.NAKPKG;break;
            case (byte)4:
                this.type = PacketAttribute.packetType.RETRANS;break;
            case (byte)5:
                this.type = PacketAttribute.packetType.FIN;break;
            case (byte)6:
                this.type = PacketAttribute.packetType.LINK;break;
            case (byte)7:
                this.type = PacketAttribute.packetType.RELINK;break;
        }
        if (this.type == null) throw new IllegalArgumentException("Unknown packet type");
        this.pathNum = byteBuffer.get();

    }
    public byte[] toByteArray() {
        ByteBuffer buf = ByteBuffer.allocate(26);
        buf.putLong(this.timeStamp);
        buf.putInt(this.probeSeq);
        buf.putInt(this.pathSeq);
        buf.putInt(this.dataSeq);
        buf.putInt(this.connSeq);
        buf.put(this.type.t);
        buf.put(this.pathNum);
        buf.flip();
        return Util.buffer2byte(buf);
    }

    public long getTimeStamp() {
        return timeStamp;
    }

    public void setTimeStamp(long timeStamp) {
        this.timeStamp = timeStamp;
    }

    public int getProbeSeq() {
        return probeSeq;
    }

    public void setProbeSeq(int probeSeq) {
        this.probeSeq = probeSeq;
    }

    public int getPathSeq() {
        return pathSeq;
    }

    public void setPathSeq(int pathSeq) {
        this.pathSeq = pathSeq;
    }

    public int getDataSeq() {
        return dataSeq;
    }

    public void setDataSeq(int dataSeq) {
        this.dataSeq = dataSeq;
    }

    public int getConnSeq() {return connSeq;}

    public void setConnSeq(int connSeq) {this.connSeq = connSeq;}

    public PacketAttribute.packetType getType() {
        return type;
    }

    public void setType(PacketAttribute.packetType type) {
        this.type = type;
    }

    public byte getPathNum() {
        return pathNum;
    }

    public void setPathNum(byte pathNum) {
        this.pathNum = pathNum;
    }


    @Override
    public int compareTo(HonHdr o) {
        return this.probeSeq - o.probeSeq;
    }


}
