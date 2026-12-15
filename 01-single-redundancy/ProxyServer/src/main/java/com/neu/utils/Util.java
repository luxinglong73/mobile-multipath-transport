package com.neu.utils;

import java.nio.ByteBuffer;

public class Util {
    public static byte[] byteMerger(byte[] bt1, byte[] bt2){
        byte[] bt3 = new byte[bt1.length+bt2.length];
        System.arraycopy(bt1, 0, bt3, 0, bt1.length);
        System.arraycopy(bt2, 0, bt3, bt1.length, bt2.length);
        return bt3;
    }


    //将byte数组拆成两截，前x位为第一截，x=position
    public static void byteSpliter(byte[] bt,int position,byte[] bt1, byte[] bt2){
        System.arraycopy(bt, 0, bt1, 0, position);
        System.arraycopy(bt, position, bt2, 0, bt.length-position);
    }

    public static void hon2Data(byte[] bt,int position,byte[] bt1, byte[] bt2){
        System.arraycopy(bt, 0, bt1, 0, position);
        System.arraycopy(bt, position, bt2, 0, bt.length-position);
    }



    public static byte[] Hex2Byte(String inHex) {

        String[] hex=inHex.split(" ");//将接收的字符串按空格分割成数组
        byte[] byteArray=new byte[hex.length];

        for(int i=0;i<hex.length;i++) {
            //parseInt()方法用于将字符串参数作为有符号的n进制整数进行解析
            byteArray[i]=(byte)Integer.parseInt(hex[i],16);
        }

        return byteArray;
    }


    /**
     * byteBuffer 转 byte数组
     * @param buffer
     * @return
     */
    public static byte[] buffer2byte(ByteBuffer buffer) {
        if (buffer.position()!=0){
            buffer.flip();
        }
        byte [] bytes=new byte[buffer.remaining()];
        buffer.get(bytes, 0, bytes.length);
        buffer.flip();
        return bytes;
    }


    /**
     * byte 数组转byteBuffer
     * @param byteArray
     */
    public static ByteBuffer byte2Byffer(byte[] byteArray) {

        //初始化一个和byte长度一样的buffer
        ByteBuffer buffer=ByteBuffer.allocate(byteArray.length);
        // 数组放到buffer中
        buffer.put(byteArray);
        //重置 limit 和postion 值 否则 buffer 读取数据不对
        buffer.flip();
        return buffer;
    }

    /**
     * ip报文重新计算tcp校验和
     * @param packet
     */
	public static void calculateTcpChecksum(byte[] packet) {
        // ip头部长度暂时确定为20字节，不带有option字段
        if(packet[9]!=6) return;

		packet[36] = 0;
		packet[37] = 0;

		int checksum = 6; // Protocol
		int localIp = 0;
		int remoteIp = 0;
		for(int i=0;i<4;i++) {
			localIp<<=8;
			localIp|=(packet[12+i]&0xff);
			remoteIp<<=8;
			remoteIp|=(packet[16+i]&0xff);
		}

		checksum += (localIp & 0xFFFF) + ((localIp >> 16) & 0xFFFF);
		checksum = (checksum & 0xFFFF) + (checksum >> 16);
		checksum += (remoteIp & 0xFFFF) + ((remoteIp >> 16) & 0xFFFF);
		checksum = (checksum & 0xFFFF) + (checksum >> 16);
		checksum += (packet.length - 20);
		checksum = (checksum & 0xFFFF) + (checksum >> 16);

		for (int i = 20; i < packet.length - 1; i += 2) {
			int newVal = ((packet[i] & 0xFF) << 8) | (packet[i + 1] & 0xFF);
			checksum += newVal;
			checksum = (checksum & 0xFFFF) + (checksum >> 16); // Add overflow
		}
		if (packet.length % 2 != 0) { // Add last byte
			checksum += (packet[packet.length - 1] & 0xFF) << 8;
			checksum = (checksum & 0xFFFF) + (checksum >> 16); // Add overflow
		}
        short check = (short)~checksum;
        packet[37] = (byte)(check & 0xff);
        packet[36] = (byte)((check & 0xff00) >> 8);
	}

}
