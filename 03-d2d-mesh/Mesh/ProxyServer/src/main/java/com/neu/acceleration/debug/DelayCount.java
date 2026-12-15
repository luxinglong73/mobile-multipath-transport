package com.neu.acceleration.debug;


import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.logging.*;

//由于时间粒度较小，因此用System.nanoTiome()统计时延
public class DelayCount {
    List<Double> delayList=Collections.synchronizedList(new ArrayList<Double>());
    double delay_total=0;
//    static Logger logger;

    public static enum Type{uplink,downlink,kernel,transfer};
    static public DelayCount uplinkCount=new DelayCount();
    static public DelayCount downlinkCount=new DelayCount();
    static public DelayCount kernelCount=new DelayCount();
    static public DelayCount transferCount=new DelayCount();

//    static Logger logger=Logger.getLogger("DelayTest");
//    static {
//        FileHandler fileHandler= null;
//        try {
//            fileHandler = new FileHandler("delaytest.log");
//            fileHandler.setFormatter(new SimpleFormatter());
//            logger.addHandler(fileHandler);
//        } catch (IOException e) {
//            throw new RuntimeException(e);
//        }
//    }


    public void add(double delay){
        delayList.add(delay);
        delay_total+=delay;
    }
    public double getAvg(){
        double d=0;
        int count=0;
        delayList.sort(Comparator.naturalOrder());
        //去掉最大和最小的1/10
        for (int i=0;i<delayList.size()/10;i++){
            d+=delayList.get(i);
            d+=delayList.get(delayList.size()-i-1);
            count+=2;
        }
        return (delay_total-d)/(delayList.size()-count);
    }
    public double getMin(){
        delayList.sort(Comparator.naturalOrder());
        return delayList.get(0);
    }
    public double getMax(){
        delayList.sort(Comparator.naturalOrder());
        delayList.sort(Comparator.reverseOrder());
        return delayList.get(0);
    }
    public double getMid(){
        delayList.sort(Comparator.naturalOrder());
        return delayList.get(delayList.size()/2);
    }

    static public void printDelay(double delay,Type type){
//        double delay=(System.nanoTime()- preTime)/1e6;
        DelayCount delayCount;
        String str;
        if (type==Type.uplink){
            delayCount=uplinkCount;
            str="上行处理流程";
        }
        else if (type==Type.downlink){
            delayCount=downlinkCount;
            str="下行处理流程";
        }
        else if (type==Type.transfer){
            delayCount=transferCount;
            str="双路传输流程";
        }
        else{
            delayCount=kernelCount;
            str="协议栈";
        }
        delayCount.add(delay);
        System.out.println( str+"的平均时延为: "+delayCount.getAvg()+" ms,中位数时延为" +delayCount.getMid() +" ms,本次时延为" +delay +" ms,最小时延为："
                +delayCount.getMin()+" ms,最大时延为："+delayCount.getMax()+" ms");//单包耗时

    }

    static public double getNanoDelay(long preTime){
        return  (System.nanoTime()- preTime)/1e6;
    }

    static public double getMillDelay(long preTime){
        return  System.currentTimeMillis()-preTime;
    }


}
