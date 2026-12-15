package com.neu.acceleration.thread;

import android.util.Log;
import com.neu.acceleration.controller.NetworkScheduling;
import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.components.ChartActivity;
import com.neu.entities.*;
import com.neu.entities.components.SplbVpnService;
import com.neu.acceleration.debug.Output;
import com.neu.utils.Util;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.DatagramChannel;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingDeque;

public class DownlinkRecvRunnable implements Runnable{
    DatagramChannel recvChannel; //接收信道
    LinkedBlockingDeque<HonData> queue; //下行接收队列
    String pathName; //路径名
    long time_downlinkRecv=0; //记录接收数据的时刻，用于计算下行程序时延开销
    float pathDelay; //该路径时延
    float lossRate=0; //丢包率
    LinkMsg linkMsg=LinkMsg.getInstance();
    final Object lock;

    public DownlinkRecvRunnable(byte pathNum, LinkedBlockingDeque<HonData> queue,Object lock) {
        if (pathNum==HonHdr.PATH_WIFI)
        {
            pathName="wifi";
        }
        else
        {
            pathName="lte";
        }
        this.queue=queue;
        this.lock=lock;
    }

    @Override
    public void run(){
        //初始化信道
        //初始化信道
        if (pathName.equals("wifi")){
            this.recvChannel = MyClientSocket.getWifiChannel();
            if (!MyClientSocket.isWifiReady)
                waitForNetwork();
//            while(!MyClientSocket.isWifiReady); //等待网络绑定成功
        }
        else{
            this.recvChannel = MyClientSocket.getLteChannel();
            if (!MyClientSocket.isLteReady)
                waitForNetwork();
//            while(!MyClientSocket.isLteReady); //等待网络绑定成功
        }

        if (Output.showThreadMsg)
            Log.i("Thread_Msg","running " + pathName + " recvThread in Port:" + recvChannel.socket().getLocalPort());
        //构建一个buffer用来接收数据
        ByteBuffer byteBuffer=ByteBuffer.allocate(PacketAttribute.BUF_LENGTH);
        while (!Thread.currentThread().isInterrupted()){
            byteBuffer.clear();
            try {
                java.net.SocketAddress source = recvChannel.receive(byteBuffer);
                java.net.InetSocketAddress expected = pathName.equals("wifi")
                        ? com.neu.entities.node.ProxyServer.getProxyWifiAddr()
                        : com.neu.entities.node.ProxyServer.getProxyLteAddr();
                if (!expected.equals(source)) continue;
                byteBuffer.flip();
                if (byteBuffer.remaining() < 26) continue;

                if (Output.showPacketDelay){
                    //分解时延
                    time_downlinkRecv=System.nanoTime();
                }

                if (Output.showPacketDetail)
                    System.out.println("Downlink_Msg: "+ SplbVpnService.toHexString(Util.buffer2byte(byteBuffer)));//调试
                HonData honData=new HonData(Util.buffer2byte(byteBuffer));

                handlePacket(honData);

            }catch (ClosedByInterruptException e){
                Log.i("Thread_Msg","chaanel interrupted on "+pathName+" recvThread !");
            }
            catch (IOException | RuntimeException e) {
                if (!recvChannel.isOpen()) break;
                Log.w("Network_Msg", pathName + " packet rejected", e);
            }
        }
        Log.i("Thread_Msg",pathName+" recvThread closed!!");
    }

    void handlePacket(HonData honData) {
        Uplink uplink = Uplink.getInstance();
        synchronized (uplink) {
            if (uplink.getConnSeq() == 0 || honData.getHdr().getConnSeq() != uplink.getConnSeq()) return;
            if (linkMsg.getStartTime() == 0) linkMsg.setStartTime(honData.getHdr().getTimeStamp());
            switch (honData.getHdr().getType()) {
                case LINK: handleLink(honData); break;
                case ACKPKG: handleAck(honData); break;
                case RELINK: handleRequestLink(honData); break;
                case DATAPKG:
                case NAKPKG:
                case RETRANS: handleData(honData); break;
                default: break;
            }
        }
    }

    void handleData(HonData honData){
        if (!Ipv4Packet.valid(honData.getData())) return;
        linkMsg.setTime_receive(System.currentTimeMillis()); //更新收到数据的时间
        if (pathName.equals("wifi")) isWifiRepeat(honData.getHdr().getDataSeq()); //用于计算wifi丢包率

        if (!isRepeat(honData.getHdr().getDataSeq())) {  //判断收到的包的序号
            linkMsg.getDataCount().incrementAndGet();
            linkMsg.setTime_accpeted(System.currentTimeMillis()); //更新接收(去重)数据的时间

            //放入队列
            if (Output.showPacketDelay)
                honData.getHdr().setTimeStamp(time_downlinkRecv);//将头部中的时间戳更新为刚收包时的时间
            if (Output.showPacketDetail)
                System.out.println("Downlink_realData: "+ SplbVpnService.toHexString(honData.getData()));//调试
            if (!queue.offerLast(honData)) {
                queue.pollFirst();
                queue.offerLast(honData);
            }
            //计算丢包率
            if (System.nanoTime()-NetworkScheduling.lossScheduleTime>4e8){//每0.4s更新一次
                NetworkScheduling.lossScheduleTime=System.nanoTime(); //更新时间
                linkMsg.updateLastDataSeq(honData.getHdr().getDataSeq());
                lossRate=Util.getWifiLossRate(linkMsg,100);
                ChartActivity.sendMsg(5,"丢包率："+lossRate);
                NetworkScheduling.lossSchedule(lossRate);
            }

            double totalTime=(System.nanoTime()-linkMsg.getStartTime())/1e6;
            if (Output.showDownlinkRecvMsg){
                System.out.println("收到"+pathName+"包，该包的数据序号为"+ honData.getHdr().getDataSeq() +",收到的数据包总数为：" + linkMsg.getDataCount()
                        +",总耗时为："+totalTime +",丢包率为："+lossRate);
            }
        }
    }


    /**
     * 特别注意：双路传输回传的ack包，其pathNum字段会被改为HonHdr.PATH_DUAL，要避免在此函数中用该字段进行路径判断，用pathName替代
     */
    void handleAck(HonData honData){
        //代理到服务器的时延
        float ProxyDelay=0;
        //双路传输的时延
        float dualDelay=0;

        //该路径单路的时延
        pathDelay=(float)DelayCount.getNanoDelay(honData.getHdr().getTimeStamp());
        if (honData.getData().length==(Float.SIZE/8))
            ProxyDelay=ByteBuffer.wrap(honData.getData()).getFloat();
        else return; // A malformed ACK cannot terminate the receive thread.

        //双路传输网络状态判断
        if (honData.getHdr().getPathNum()==HonHdr.PATH_DUAL){
            dualDelay=pathDelay;

            //更新时延
            linkMsg.setDualDelay(dualDelay);
            linkMsg.setAccDelay(dualDelay+ProxyDelay);
            ChartActivity.sendMsg(0,"Acc:" + (dualDelay+ProxyDelay) + "ms\n=Transfer:" +dualDelay + "+Proxy:" + ProxyDelay); //传输时延与代理ping业务服务器时延

            if(Output.showPacketDelay)
                DelayCount.printDelay(dualDelay,DelayCount.Type.transfer);
        }

        //单路径网络状态判断
        if (pathName.equals("wifi")){
//            NetworkScheduling.schedule(pathDelay,pathName);
            linkMsg.setWifiDelay(pathDelay);
            linkMsg.getWifiCount().add(pathDelay);
            //wifi时延统计最新的20个值
            if (linkMsg.getWifiCount().getCount()>20){
                linkMsg.getWifiCount().remove(0);
            }
            NetworkScheduling.delaySchedule(pathDelay);
            NetworkScheduling.relativeDelaySchedule((float) linkMsg.getWifiCount().getMin(),pathDelay);
            ChartActivity.sendMsg(3,"相对时延:" + String.format(Locale.CHINA,"%.2f",pathDelay-linkMsg.getWifiCount().getMin()) +"ms");
        }
        else {
            linkMsg.setLteDelay(pathDelay);
        }
//        System.out.println("pathName:"+pathName+", type:"+honData.getHdr().getPathNum()+" ,delay:"+pathDelay);
        if (Output.showDownlinkRecvMsg||Output.showPacketDelay||Output.showPingDelay)
            System.out.println("收到"+pathName+"的回传ACK包，该包的数据序号为"+ honData.getHdr().getDataSeq() +",该路传输时延为："+ pathDelay  +",代理后半段时延为："+ProxyDelay);
    }

    void handleLink(HonData honData){
        try {
            InetAddress mappedIP=InetAddress.getByAddress(honData.getData());
            linkMsg.setMappedIP(mappedIP.getHostAddress());
            linkMsg.setLastDataSeq(0);
        } catch (UnknownHostException e) {
            throw new RuntimeException(e);
        }

    }

    void handleRequestLink(HonData honData){
        HonData sendData=new HonData(honData.getHdr(),Uplink.getInstance().ANDROID_ID);
        //将映射地址作为数据，发送RELINK包给代理端
        Uplink.getInstance().sendPacket(sendData);
        //重置连接信息
//        Downlink.getInstance().setStartTime(0);
//        Downlink.getInstance().setReceeNum(new boolean[1000001]);
//        Downlink.getInstance().setDataCount(new AtomicInteger(0));
    }
    boolean isRepeat(int dataSeq) { return linkMsg.markReceived(dataSeq); }
    boolean isWifiRepeat(int dataSeq) { return linkMsg.markWifiReceived(dataSeq); }

    void waitForNetwork(){
        //等待网络绑定成功
        synchronized (lock) {
            Log.i("Thread_Msg",pathName + " RecvThread waiting for network request.");
            try {
                while (!(pathName.equals("wifi") ? MyClientSocket.isWifiReady : MyClientSocket.isLteReady)
                        && !Thread.currentThread().isInterrupted())
                    lock.wait();
            } catch (InterruptedException e) {
                e.printStackTrace();
                Thread.currentThread().interrupt();
            }
        }
    }

}
