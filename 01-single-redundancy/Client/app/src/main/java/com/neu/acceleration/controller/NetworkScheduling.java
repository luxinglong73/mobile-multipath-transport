package com.neu.acceleration.controller;

import com.neu.entities.components.ChartActivity;

import java.net.SocketException;
import java.net.UnknownHostException;

/**
 * 四个网络变化情况：
 * 1.wifi延迟变高
 * 2.lte延迟变高
 * 3.wifi延迟变低
 * 4.lte延迟变低
 *
 * 三个网络状态：（变化前/变化后）
 * 1.只有wifi一路
 * 2.只有lte一路
 * 3，wifi/lte双路
 *
 */

public class NetworkScheduling {

    public enum networkStatus {
        wifi,
        lte,
        dual;
    }
    public static networkStatus mstatus=networkStatus.dual;
    static int delayCountBad=0;
    static int lossCountBad=0;
    static int rssiCountBad=0;
    static int relativeCountBad=0;
    static int countGood=0;
    public static float lossScheduleTime=0;
    //TODO  时延判断
    public static void delaySchedule(float pathDelay){
        //判断wifi时延
        if (pathDelay>80){ //若网络变差
            if (delayCountBad<0)
                delayCountBad=1;
            else
                delayCountBad+=1;
        }
        else if (pathDelay<60) { //若网络变好
            if (delayCountBad>0)
                delayCountBad=-1;
            else
                delayCountBad-=1;
        }
        else {
            delayCountBad=0;
        }
    }
    //TODO  相对时延判断
    public static void relativeDelaySchedule(float minDelay,float delay){
        if (minDelay>delay){
            return;
        }
        float relative=delay-minDelay;
        //判断wifi时延
        if (relative>20){ //若网络变差
            if (relativeCountBad<0)
                relativeCountBad=1;
            else
                relativeCountBad+=1;
        }
        else if (relative<10) { //若网络变好
            if (relativeCountBad>0)
                relativeCountBad=-1;
            else
                relativeCountBad-=1;
        }
        else {
            relativeCountBad=0;
        }
    }

    //TODO  丢包判断
    public static void lossSchedule(float lossRate){
        //判断wifi时延
        if (lossRate>0.06){ //若网络变差
            if (lossCountBad<0)
                lossCountBad=1;
            else
                lossCountBad+=1;
        }
        else if (lossRate<0.04) { //若网络变好
            if (lossCountBad>0)
                lossCountBad=-1;
            else
                lossCountBad-=1;
        }
        else {
            lossCountBad=0;
        }
    }
    //TODO  信号判断
    public static void rssiSchedule(float rssi){
        //判断wifi时延
        if (rssi<-65){ //若网络变差
            if (rssiCountBad<0)
                rssiCountBad=1;
            else
                rssiCountBad+=1;
        }
        else if (rssi>-55) { //若网络变好
            if (rssiCountBad>0)
                rssiCountBad=-1;
            else
                rssiCountBad-=1;
        }
        else {
            rssiCountBad=0;
        }
    }

    /**
     * 1.	连续三次计算的时延高于50ms视为wifi信号差
     * 2.	连续三次计算的丢包率大于6%视为wifi信号差
     * 3.	信号强度小于-80视为wifi信号差
     */
    public static void doSchedule(String pathName){
        if (delayCountBad>=3||lossCountBad>=3||rssiCountBad>=3||relativeCountBad>=3){ //绝对时延、相对时延、丢包、信号强度，任一参数连续三次高于阈值，视为wifi弱网
            countGood=0;
            if (pathName.equals("wifi"))
                onWifiBad();
            else
                onLteBad();
        }
        else if (delayCountBad<=-3&&lossCountBad<=-3&&rssiCountBad<=-3&&relativeCountBad<=-3){
            countGood++;
        }
        if (countGood>=3){ //三次判断良好且wifi已连接时，才切换回单路
//            if (pathName.equals("wifi")&& MyClientSocket.isWifiReady)
            if (pathName.equals("wifi"))
                onWifiGood();
            else
                onLteGood();
        }
//        System.out.println("countGood:"+countGood+", delayCountBad:"+delayCountBad+", lossCountBad:"+lossCountBad+", rssiCountBad:"+rssiCountBad); //调试
    }


    static void changeStatus(networkStatus status){
        try {
            switch (status){
                case wifi:
                    mstatus=networkStatus.wifi;
                    ChartActivity.sendMsg(4,"wifi单路");
                    AccController.runWifi();
                    AccController.stopLte();
                    break;
                case lte:
                    mstatus=networkStatus.lte;
                    ChartActivity.sendMsg(4,"lte单路");
                    AccController.runLte();
                    AccController.stopWifi();
                    break;
                case dual:
                    mstatus=networkStatus.dual;
                    ChartActivity.sendMsg(4,"双路传输");
                    AccController.runWifi();
                    AccController.runLte();
            }

        } catch (UnknownHostException | SocketException | InterruptedException e) {
            throw new RuntimeException(e);
        }
    }
    //当wifi信号变好
    public static void onWifiGood(){
        //双路 -> 单路wifi
        if(mstatus==networkStatus.dual){
//            System.out.println("双路 -> 单路wifi!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!");
//            changeStatus(networkStatus.wifi);
        }
    }
    //当wifi信号变差
    public static void onWifiBad(){
        //单路wifi -> 双路
        if(mstatus==networkStatus.wifi){
//            System.out.println("单路wifi -> 双路!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!");
//            changeStatus(networkStatus.dual);
        }
    }
    //当lte信号变好
    public static void onLteGood(){
    }
    //当lte信号变差
    public static void onLteBad(){
    }
}
