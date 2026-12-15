/**
 * 包类型
 */

package com.neu.entities;

public class PacketAttribute {
    public static enum packetType {
        DATAPKG((byte)0),   //数据包
        PROBEPKG((byte)1),  //探测包
        ACKPKG((byte)2),    //代理确认包
        NAKPKG((byte)3),   //NAK报文
        RETRANS((byte)4),   //重传包
        FIN((byte)5),       //结束包
        LINK((byte)6),        //连接包
        RELINK((byte)7);      //重连包

        public byte t;
        packetType(byte t) {
            this.t= t;
        }
    }

    public static final int TOTAL_PACKET =20000;
    public static final int BUF_LENGTH=65535;
    public static final int IP_HEADER=20;
    public static final int TCP_HEADER=20;
    public static final int UDP_HEADER=8;


}
