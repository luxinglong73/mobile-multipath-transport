package com.neu.acceleration.debug;

//import org.apache.log4j.Logger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Ping {

    public static boolean ping(String ipAddress) throws Exception {
        int timeOut = 3000 ;
        boolean status = InetAddress.getByName(ipAddress).isReachable(timeOut);
        return status;
    }

    public static void ping(String ipAddress, int pingTimes, int timeOut) {
        long delay;
        BufferedReader in = null;
        String pingCommand;
        // Windows命令
//        pingCommand = "ping " + ipAddress + " -n " + pingTimes    + " -w " + timeOut;
        // Linux命令
         pingCommand = "ping -c " + pingTimes + " -w " + timeOut +" "+ ipAddress;
        System.out.println(pingCommand);
        try {
//            if (logger.isDebugEnabled()) {
//                logger.debug(pingCommand);
//            }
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
                delay=getDelay(line);
                System.out.println(line);
                System.out.println(delay);
            }
        } catch (Exception e) {
//            logger.error(e);
        } finally {
            try {
                if (in != null) {
                    in.close();
                }
            } catch (IOException e) {
//                logger.error(e);
            }
        }
    }
    //若line含有=18ms TTL=16字样,说明已经ping通,返回1,否則返回0.
    private static int getDelay(String line) {
        Pattern pattern = Pattern.compile("icmp_seq=(\\d+) ttl=(\\d+) time=(\\d+)");
        Matcher matcher = pattern.matcher(line);
        if (matcher.find()){
            return Integer.parseInt(matcher.group(3));
        }
        else
            return -1;
    }

//    private static final Logger logger = Logger.getLogger(String.valueOf(Ping.class));
}
