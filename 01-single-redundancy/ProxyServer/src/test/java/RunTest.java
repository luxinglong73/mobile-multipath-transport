import com.neu.acceleration.debug.DelayCount;
import com.neu.acceleration.thread.DownlinkSendRunnable;
import com.neu.acceleration.thread.PingRunnable;
import com.neu.acceleration.thread.UplinkRecvRunnable;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.LinkMsg;
import com.neu.entities.PacketAttribute;
import com.neu.utils.HexUtil;
import com.neu.utils.Util;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Objects;
import java.util.Scanner;
import java.util.logging.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class RunTest {

    static int lossSum=0;
    static int endSeq=0;
    public static void main(String[] args) {
        System.out.println(System.currentTimeMillis());
        System.out.println(System.nanoTime());
//        while (true){
//            Scanner str1=new Scanner(System.in);
//            String sc=str1.nextLine();
//            int num=Integer.parseInt(sc);
//            System.out.println(cal(num));
//        }

    }
    static float cal(int recvSeq){
        int beginSeq=endSeq-100;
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
        float lossRate= (float) (lossSum/100.0);
        return lossRate;
    }

    static void TestThread() throws InterruptedException {
        Thread thread = new Thread(new PingRunnable(new LinkMsg()));
        System.out.println(thread.isAlive());
        System.out.println(thread.isInterrupted());
        Thread.sleep(2000);
        thread.start();
        System.out.println(thread.isAlive());
        System.out.println(thread.isInterrupted());
        Thread.sleep(2000);
        thread.interrupt();
        System.out.println(thread.isAlive());
        System.out.println(thread.isInterrupted());
        Thread.sleep(2000);
        System.out.println(thread.isAlive());
        System.out.println(thread.isInterrupted());
    }

    static void TestLog(){
        try {
            Logger logger=Logger.getLogger("DelayTest");
            FileHandler fileHandler = new FileHandler("src/main/resources/logs/delaytest.log");
            fileHandler.setFormatter(new SimpleFormatter());
//            logger.addHandler(fileHandler);
//            logger.addHandler(consoleHandler);
            logger.info("12551");
            logger.warning("12541534");
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }



    static public void TestSplit(){
        InetSocketAddress address = new InetSocketAddress("203.0.113.10",18881);
        InetAddress inetAddress=address.getAddress();
        String addr= inetAddress.getHostAddress();
        System.out.println(addr.indexOf("."));
        System.out.println(addr.indexOf(".",addr.indexOf(".") +1));
        System.out.println(addr.indexOf(".",addr.indexOf(".",addr.indexOf(".") +1) +1));
        int pos=addr.indexOf(".",addr.indexOf(".",addr.indexOf(".") +1) +1); //第三个“.“的位置
        System.out.println(addr.substring(0,pos));
//        addr.substring(0,pos).equals("10.0")
//        String[] srt= addr.split(".");



//        System.out.println(address.getAddress());
//        System.out.println(address.getHostName());
//        System.out.println(Arrays.toString(inetAddress.getAddress()));
//        System.out.println(inetAddress.getHostAddress());
    }

    static public void TestPing(){
        String str = "64 bytes from 203.0.113.10 (203.0.113.10): icmp_seq=1 ttl=251 time=387 ms";//定义年龄范围

//        String[] strArray=str.split("=");
//        String delay=strArray[3].split(" ")[0];
//        for (String s : strArray) System.out.println(s);
//        System.out.println("delay:" +delay);

//        String regex="\\d+\\D+(\\S+) (\\S+) icmp_seq=(\\d+) ttl=(\\d+) time=(\\d+)";
        String regex="icmp_seq=(\\d+) ttl=(\\d+) time=([-+]?)([0-9]*)\\.?([0-9]*)";
        Pattern pattern = Pattern.compile(regex);
        Matcher matcher = pattern.matcher(str);


        if (matcher.find()){
            System.out.println(matcher.group(0));
            System.out.println(matcher.group(1));
            System.out.println(matcher.group(2));
            System.out.println(matcher.group(3));
            System.out.println(matcher.group(4));
            System.out.println(matcher.group(5));
        }
        float a =Float.parseFloat(matcher.group(4));

        float b=Objects.equals(matcher.group(5), "")? 0 :Float.parseFloat(matcher.group(5))/(float)Math.pow(10,matcher.group(5).length());
        float c= Objects.equals(matcher.group(3), "-") ?-(a+b):(a+b);
        System.out.println("-----------");
        System.out.println(a);
        System.out.println(b);
        System.out.println(c);


    }

    static public void TestdelayCount(){
        DelayCount delayCount=new DelayCount();
        delayCount.add(1);
        delayCount.add(2);
        delayCount.add(3);
        delayCount.add(4);
        delayCount.add(5);
        delayCount.add(6);
        delayCount.add(7);
        delayCount.add(8);
        delayCount.add(9);
        delayCount.add(10);
        delayCount.add(0);
        delayCount.add(100);
        delayCount.add(11);
        System.out.println(delayCount.getMax());
        System.out.println(delayCount.getMin());
        System.out.println(delayCount.getAvg());
        System.out.println(delayCount.getMid());
    }


    static public void TestHex2Addr() throws UnknownHostException {
        String msgHex="451400547efe40003301828acb00710a0a0000020000501c0f61000f46400363000000008dfd0a0000000000101112131415161718191a1b1c1d1e1f202122232425262728292a2b2c2d2e2f3031323334353637";
        String desIP=msgHex.substring(32,40);
        System.out.println(desIP);
        System.out.println(HexUtil.hexToByte(desIP).toString());
        String a=Arrays.toString(HexUtil.hexToByte(desIP));
        System.out.println(Arrays.toString(HexUtil.hexToByte(desIP)));

        InetAddress inetAddress=InetAddress.getByAddress(HexUtil.hexToByte(desIP));
        System.out.println(inetAddress);

    }


    static public void TestHex2Array(){
        byte[] msg={81,82,83,84,85};
        String hex= HexUtil.byteToHex(msg);
        byte[] msg2=HexUtil.hexToByte(hex);
        System.out.println(new String(msg));
        System.out.println(hex);
        System.out.println(new String(msg2));
    }


    static public void TestBuffer2Array(){
        byte[] msg1=new byte[]{81,82,83,84,85,86};
        String s1=new String(msg1);
        ByteBuffer byteBuffer= Util.byte2Byffer(msg1);
        ByteBuffer byteBuffer1=ByteBuffer.wrap(msg1);

        byte[] msg2= Util.buffer2byte(byteBuffer);
        String s2=new String(msg2);

        System.out.println(s1);
        System.out.println(s2);
    }


}

