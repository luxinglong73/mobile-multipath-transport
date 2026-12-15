package com.neu.entities;



public class HonData implements Comparable<HonData> {
    HonHdr hdr;
    byte[] data;

    public HonData(HonHdr hdr, byte[] data) {
        this.hdr = hdr;
        this.data = data;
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