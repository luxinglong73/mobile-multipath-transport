package com.neu.acceleration.debug;

import java.text.SimpleDateFormat;
import java.util.*;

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

    public void add(double delay){
        delayList.add(delay);
        delay_total+=delay;
    }
    public boolean remove(double delay){
        if (delayList.contains(delay)){
            delay_total-=delay;
        }
        return delayList.remove(delay);
    }
    public Double remove(int index){
        return delayList.remove(index);
    }
    //去除上下届各10%后的平均值
    public double getAvg(){
        double d=0;
        int count=0;
        List<Double> list=Collections.synchronizedList(new ArrayList<>());
        list.addAll(delayList);
        list.sort(Comparator.naturalOrder());
        //去掉最大和最小的1/10
        for (int i=0;i<list.size()/10;i++){
            d+=list.get(i);
            d+=list.get(list.size()-i-1);
            count+=2;
        }
        return (delay_total-d)/(list.size()-count);
    }

    //所有数值的平均值
    public double getTotalAvg(){
        return delay_total/(delayList.size());
    }
    public double getMin(){
        List<Double> list=Collections.synchronizedList(new ArrayList<>());
        list.addAll(delayList);
        list.sort(Comparator.naturalOrder());
        return list.get(0);
    }
    public double getMax(){
        List<Double> list=Collections.synchronizedList(new ArrayList<>());
        list.addAll(delayList);
        list.sort(Comparator.naturalOrder());
        list.sort(Comparator.reverseOrder());
        return list.get(0);
    }
    public double getMid(){
        List<Double> list=Collections.synchronizedList(new ArrayList<>());
        list.addAll(delayList);
        list.sort(Comparator.naturalOrder());
        return list.get(list.size()/2);
    }
    public int getCount(){
        return delayList.size();
    }
    public List<Double> getList(){
        return delayList;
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
