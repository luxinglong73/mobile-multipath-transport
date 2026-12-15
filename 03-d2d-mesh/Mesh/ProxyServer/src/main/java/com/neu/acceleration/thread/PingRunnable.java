package com.neu.acceleration.thread;

import com.neu.acceleration.debug.Output;
import com.neu.entities.LinkMsg;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PingRunnable implements Runnable{
    int pingTimes;
    int timeOut=3;
    String ipAddress=null;
    String pingCommand;
    LinkMsg linkMsg;

    public PingRunnable(LinkMsg linkMsg){
        this.linkMsg=linkMsg;
    }



    @Override
    public void run() {
        if (Output.showThreadMsg)
            System.out.println("running  pingThread !");
        BufferedReader in = null;
        while (!Thread.currentThread().isInterrupted()){
            if (linkMsg.dstIP==null){
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
//                    e.printStackTrace();
                    System.out.println("sleep interrupted in pingThread --line 34");
                    Thread.currentThread().interrupt(); //sleep或wait等情况陷入interrupt异常时，线程中断标记不会置为true
                }
            }
            else {
                ipAddress= linkMsg.dstIP.getHostAddress();
                // Windows命令
                // pingCommand = "ping " + ipAddress + " -n " + pingTimes    + " -w " + timeOut;
                // Linux命令
                // pingCommand = "ping -c " + pingTimes + " -w " + timeOut +" "+ ipAddress;
                pingCommand = "ping -w " + timeOut +" "+ ipAddress;
                if (Output.showPingDelay)
                    System.out.println(pingCommand);
                try {
//                    if (logger.isDebugEnabled()) {
//                        logger.debug(pingCommand);
//                    }
                    // 执行命令并获取输出
                    Process p = Runtime.getRuntime().exec(pingCommand);
                    if (p == null) {
                        System.out.println("false");
                        return;
                    }
                    in = new BufferedReader(new InputStreamReader(p.getInputStream()));
                    String line;
                    // 逐行检查输出,计算类似出现=23ms TTL=62字样的次数
                    while ((line = in.readLine()) != null) {
                        float delay=getDelay(line);
                        if (delay>=0)
                            linkMsg.delay=delay;
                        if (Output.showPingDelay)
                            System.out.println("pingOutput:   "+line);
                        //若目的地址有所改变
                        if (linkMsg.dstIP == null || !Objects.equals(linkMsg.dstIP.getHostAddress(), ipAddress))
                            break;
                    }
                } catch (Exception e) {
                    e.printStackTrace();
//            logger.error(e);
                } finally {
                    try {
                        if (in != null) {
                            in.close();
                        }
                    } catch (IOException e) {
                        e.printStackTrace();
//                logger.error(e);
                    }
                }
            }
        }
        if (Output.showThreadMsg)
            System.out.println("pingThread interrupted!!");
    }

    float getDelay(String line) {
        Pattern pattern = Pattern.compile("icmp_seq=(\\d+) ttl=(\\d+) time=([-+]?)([0-9]*)\\.?([0-9]*)");
        Matcher matcher = pattern.matcher(line);
        if (matcher.find()){
            float integer  =Float.parseFloat(matcher.group(4)); //整数位
            float decimal=Objects.equals(matcher.group(5), "")? 0 :Float.parseFloat(matcher.group(5))/(float)Math.pow(10,matcher.group(5).length()); //小数位
            return Objects.equals(matcher.group(3), "-") ?-(integer+decimal):(integer+decimal); //加上符号位
        }
        else
            return -1;
    }




}
