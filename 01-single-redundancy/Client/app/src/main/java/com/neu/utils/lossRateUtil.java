package com.neu.utils;

public class lossRateUtil {

    float cal(int recvSeq){
        int recvSum=0;
        int lossSum=0;
        int beginSeq;
        int endSeq=0;
        if (recvSeq>endSeq){
            lossSum+=recvSeq-(endSeq+1); //收到5号包，endSeq在2号，即丢了5-3=2个包
            endSeq=recvSeq; //更新endSeq
        }
        else if (recvSeq<endSeq){
            lossSum--;  //收到乱序到达的包，是否接收？
        }
        else {
            System.out.println("收到重复包！");
        }
        beginSeq=endSeq>100?endSeq-100:0;
        recvSum=endSeq-beginSeq;
        float lossRate= (float) (lossSum/recvSum);
        return lossRate;
    }



}
