package com.neu.entities;

import java.nio.ByteBuffer;

public class TestData {
    int CRC=114514;
    int baoliu=0;
    long sendTime;
    long testTime;
    long backTime;

    public int getCRC() {
        return CRC;
    }

    public long getSendTime() {
        return sendTime;
    }

    public void setSendTime(long sendTime) {
        this.sendTime = sendTime;
    }

    public long getTestTime() {
        return testTime;
    }

    public void setTestTime(long testTime) {
        this.testTime = testTime;
    }

    public long getBackTime() {
        return backTime;
    }

    public void setBackTime(long backTime) {
        this.backTime = backTime;
    }

    public TestData(ByteBuffer byteBuffer){
        this.CRC = byteBuffer.getInt();
        this.baoliu = byteBuffer.getInt();
        this.sendTime = byteBuffer.getLong();
        this.testTime=byteBuffer.getLong();
        this.backTime=byteBuffer.getLong();
    }

    public TestData(long sendTime, long testTime, long backTime){
        this.sendTime = sendTime;
        this.testTime=testTime;
        this.backTime=backTime;
    }

    public byte[] toByteArray() {
        ByteBuffer buf = ByteBuffer.allocate(TestData.length());
        buf.putInt(this.CRC);
        buf.putInt(this.baoliu);
        buf.putLong(this.sendTime);
        buf.putLong(this.testTime);
        buf.putLong(this.backTime);
        return buf.array();
    }

    static public int length(){
        return (Integer.SIZE+Integer.SIZE+Long.SIZE+Long.SIZE+Long.SIZE)/8;
    }

}
