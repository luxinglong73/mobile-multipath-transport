package com.neu.Utils;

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
    public static byte[] byteBuffer2ByteArray(ByteBuffer buffer) {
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
}
