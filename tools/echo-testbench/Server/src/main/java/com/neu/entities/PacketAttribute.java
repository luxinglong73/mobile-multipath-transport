/**
 * 包类型
 */

package com.neu.entities;

public class PacketAttribute {
    public static enum packetType {
        DATAPKG((byte)0),   //数据包
        PROBEPKG((byte)1),  //探测包
        ACKPKG((byte)2),    //ACK报文
        NAKPKG((byte)3),   //NAK报文
        RETRANS((byte)4),   //重传包
        FIN((byte)5);


        public byte t;

        packetType(byte t) {
            this.t= t;
        }
    }

    public static final int TOTAL_PACKET =20000;
    public static final int BUF_LENGTH=1024;


}
