package com.neu.acceleration;

import com.neu.acceleration.debug.DelayCount;

import java.util.Arrays;


public class RunTest {
    @org.junit.Test
    public void delayCountSmokeTest() {
        DelayCount delayCount=new DelayCount();
        delayCount.add(3);
        delayCount.add(6);
        delayCount.add(89);
        delayCount.add(47);
        delayCount.add(27);
        System.out.println(delayCount.getAvg());
        System.out.println(delayCount.getMin());
        System.out.println(Arrays.toString(delayCount.getList().toArray()));
        delayCount.getList().remove(0);
        System.out.println(Arrays.toString(delayCount.getList().toArray()));
//        try {
//
//            Logger logger=Logger.getLogger("Test");
//            FileHandler fileHandler=new FileHandler("app/src/main/assets/logs/test.log");
//            fileHandler.setFormatter(new SimpleFormatter());
//            ConsoleHandler consoleHandler=new ConsoleHandler();
//            consoleHandler.setLevel(Level.WARNING);
//            logger.addHandler(fileHandler);
//            logger.addHandler(consoleHandler);
//            logger.info("aaaaa");
//            logger.info("afawavad");
//        } catch (IOException e) {
//            throw new RuntimeException(e);
//        }


    }


//    public void TestByteSpliter(){
//        HonHdr hdr = new HonHdr(PacketAttribute.packetType.DATAPKG, HonHdr.PATH_WIFI, 1, 1, 1,1001);
//        byte[] bytes={1,2,3,4,5,6,7};
//        byte[] bytes1=new byte[5];
//        byte[] bytes2=new byte[5];
//        Utils.byteSpliter(bytes,3,bytes1,bytes2);
//        System.out.println(Arrays.toString(bytes));
//        System.out.println(Arrays.toString(bytes1));
//        System.out.println(Arrays.toString(bytes2));
//        System.out.println(hdr.toByteArray().length);
//    }

}
