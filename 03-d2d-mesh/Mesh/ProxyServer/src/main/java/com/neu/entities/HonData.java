package com.neu.entities;


import com.neu.utils.Util;


public class HonData implements Comparable<HonData> {
    HonHdr hdr;
    byte[] data;

    public HonData(HonHdr hdr, byte[] data) {
        this.hdr = hdr;
        this.data = data;
    }

    //由字节数组直接生成HonData
    public HonData(byte[] msg) {
        this.hdr = new HonHdr(msg);
        byte[] realData=new byte[msg.length-hdr.toByteArray().length];
        Util.byteSpliter(msg,hdr.toByteArray().length,hdr.toByteArray(),realData);
        this.data = realData;
    }

    /**
     * 返回byte数组形式的HonData
     * */
    public byte[] toByteArray(){
        byte[] data = this.getData() == null ? new byte[0] : this.getData();
        byte[] msg= Util.byteMerger(this.getHdr().toByteArray(),data);
        return msg;
    }



    public HonHdr getHdr() {
        return hdr;
    }

    public void setHdr(HonHdr hdr) {
        this.hdr = hdr;
    }

    public byte[] getData() {
        return data;
    }

    public void setData(byte[] data) {
        this.data = data;
    }

    @Override
    public int compareTo(HonData o) {
        return hdr.getPathSeq() - o.hdr.getPathSeq();
    }
}
