/**
 * 映射表类：
 * --设备连接标识
 * --路径标识:wifi为1，lte为2
 * --原IP
 * --原端口
 * --映射IP
 * --映射端口
 * --队列数组
 *   --上行数组队列（暂时没用）
 *   --下行WIFI数据队列
 *   --下行LTE数据队列
 */

package com.neu.entities;

import com.neu.acceleration.thread.DownlinkSendRunnable;
import com.neu.utils.HexUtil;
import com.neu.utils.QueueUtil;
import com.neu.utils.Util;

import java.net.*;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.concurrent.LinkedBlockingQueue;

public class MappingTable {
    volatile int connSeq; //连接标识
    byte pathNum;//路径标识

    volatile InetSocketAddress origAddr; //原地址
    InetAddress mappedIP; //tun映射后的ip地址（实际上是在客户端上只对IP地址做了映射，端口应该是不变的）

    LinkedBlockingQueue<HonData> queue;//绑定队列
    LinkMsg linkMsg; //一条连接的双路共用的信息
    Thread sendThread; //发送线程
    long ackTime=0; //上次回传ack的时间

    /**
     * 静态成员
     */
    //全局的静态映射表
    public static ArrayList<MappingTable> mapList=new ArrayList<>();
    //可供分配的地址池
    public static boolean[]  addrPool=new boolean[256];
    static {
        addrPool[0]=true;
        addrPool[1]=true;
    }
    //设备ID与映射地址的映射哈希表
    public static HashMap<String, InetAddress> addrMap=new HashMap<>();

    /**
     * Getter&Setter
     */
    public int getConnSeq() {
        return connSeq;
    }
    public byte getPathNum() {
        return pathNum;
    }
    public InetSocketAddress getOrigAddr() {
        return origAddr;
    }
    public void setOrigAddr(InetSocketAddress origAddr) {
        this.origAddr = origAddr;
    }
    public InetAddress getOrigIp() {
        return origAddr.getAddress();
    }
    public int getOrigPort() {
        return origAddr.getPort();
    }
    public InetAddress getMappedIP() {
        return mappedIP;
    }
    public LinkedBlockingQueue<HonData> getQueue() {return queue;}
    public LinkMsg getLinkMsg() {return linkMsg;}
    public void setLinkMsg(LinkMsg linkMsg) {
        this.linkMsg = linkMsg;
    }
    public Thread getSendThread() {return sendThread;}
    public long getAckTime() {return ackTime;}
    public void setAckTime(long ackTime) {this.ackTime = ackTime;}

    //构造方法
    public MappingTable(int connSeq, byte pathNum, InetSocketAddress origAddr, InetAddress mappedIP, LinkedBlockingQueue<HonData> queue, LinkMsg linkMsg) {
        this.connSeq = connSeq;
        this.pathNum = pathNum;
        this.origAddr=origAddr;
        this.mappedIP=mappedIP;
        this.queue = queue;
        this.linkMsg=linkMsg;
        this.sendThread=new Thread(new DownlinkSendRunnable(this));

    }

    public static synchronized MappingTable link(String id, HonHdr hdr, InetSocketAddress origin) {
        if (id.isEmpty() || hdr.getConnSeq() <= 0
                || (hdr.getPathNum() != HonHdr.PATH_WIFI && hdr.getPathNum() != HonHdr.PATH_LTE)) return null;
        InetAddress ip = addrMap.get(id);
        if (ip == null) {
            ip = getIdleAddr();
            if (ip == null) return null;
            addrMap.put(id, ip);
        }
        ArrayList<MappingTable> paths = getByMappedIP(mapList, ip);
        LinkMsg shared = paths.isEmpty() ? new LinkMsg() : paths.get(0).getLinkMsg();
        synchronized (shared) {
            boolean changed = shared.getSession() != hdr.getConnSeq();
            if (!shared.activateSession(hdr.getConnSeq())) return null;
            if (changed) System.out.println("Activate session connSeq=" + hdr.getConnSeq() + ", connID=" + id + ", mappedIP=" + ip);
            if (changed) for (MappingTable path : paths) {
                path.queue.clear();
                path.ackTime = 0;
            }
            for (MappingTable path : paths) if (path.pathNum == hdr.getPathNum()) {
                path.connSeq = hdr.getConnSeq();
                path.origAddr = origin;
                return path;
            }
            MappingTable path = new MappingTable(hdr.getConnSeq(), hdr.getPathNum(), origin,
                    ip, new LinkedBlockingQueue<>(256), shared);
            mapList.add(path);
            return path;
        }
    }

    public static synchronized boolean isCurrentId(String id, int session) {
        InetAddress ip = addrMap.get(id);
        if (ip == null) return false;
        ArrayList<MappingTable> paths = getByMappedIP(mapList, ip);
        return !paths.isEmpty() && paths.get(0).getLinkMsg().getSession() == session;
    }

    public static synchronized boolean acceptsSession(HonData data) {
        byte[] payload = data.getData();
        if (!Ipv4Packet.valid(payload)
                || (data.getHdr().getPathNum() != HonHdr.PATH_WIFI && data.getHdr().getPathNum() != HonHdr.PATH_LTE)) return false;
        try {
            InetAddress ip = InetAddress.getByAddress(Arrays.copyOfRange(payload, 12, 16));
            ArrayList<MappingTable> paths = getByMappedIP(mapList, ip);
            return !paths.isEmpty() && paths.get(0).getLinkMsg().getSession() == data.getHdr().getConnSeq();
        } catch (UnknownHostException impossible) { return false; }
    }

    //通过tun映射后的地址获取对应的映射表项
    public static synchronized ArrayList<MappingTable> getByMappedIP(ArrayList<MappingTable> mapList, InetAddress mappedIP){
        ArrayList<MappingTable> outputList=new ArrayList<>();
        for (MappingTable map : mapList) {
            if (map.getMappedIP()!=null&&map.getMappedIP().equals(mappedIP)) {
                outputList.add(map);
            }
        }
        return outputList;   //以映射表队列的形式输出
    }

    //通过设备连接标识获取对应的映射表项
    public static synchronized ArrayList<MappingTable> getByConn(ArrayList<MappingTable> mapList, int connSeq) {
        ArrayList<MappingTable> outputList=new ArrayList<>();
        for (MappingTable map : mapList) {
            if (map.getConnSeq() == connSeq) {
                outputList.add(map);
            }
        }
        return outputList;  //以映射表队列的形式输出
    }

    /**
     * 更新映射表的方法
     * */
     public static synchronized  MappingTable update(ByteBuffer buffer, SocketAddress socketAddress){
        InetSocketAddress origAddr=(InetSocketAddress)socketAddress;
        InetAddress mappedIP= null;
        InetAddress dstIP= null;
        MappingTable map=null;
        LinkMsg linkMsg=null;

        byte[] msg =Util.buffer2byte(buffer);
        HonHdr hdr=new HonHdr(msg);
        HonData honData=new HonData(msg);
        byte pathNum=hdr.getPathNum();

//        System.out.println("Map_realData: "+HexUtil.byteToHex(honData.getData()));

        if (hdr.getType()== PacketAttribute.packetType.LINK){
            String connID= new String(honData.getData());
            //若为首次连接
            mappedIP=addrMap.get(connID);
            System.out.println("映射表找到mappedIP:"+mappedIP);
        }
        else {
            //从数据包中获取tun映射地址与目的地址
            mappedIP=Ipv4Packet.address(honData.getData(),12);
            dstIP=Ipv4Packet.address(honData.getData(),16);

            //若收到的包不是ipv4包
            if (mappedIP == null || dstIP == null)
                return null;

            //若源地址不是映射地址，则直接返回null
            if (!isMappedIP(mappedIP)){
//                System.out.println("MappedIP Error:"+addr.substring(0,pos));
                return null;
            }
        }


        //通过连接标识找到匹配的表项
        ArrayList<MappingTable> outputList=MappingTable.getByMappedIP(MappingTable.mapList,mappedIP);
        if (outputList.size()==0) {
            //若为新设备连接，则新增表项与两个队列
//            LinkedBlockingQueue<HonData> uplinkQueue =new LinkedBlockingQueue<>(256);
            LinkedBlockingQueue<HonData> downlinkQueue =new LinkedBlockingQueue<>(256);
            linkMsg=new LinkMsg();
            map=new MappingTable(hdr.getConnSeq(),hdr.getPathNum(),origAddr,mappedIP, downlinkQueue,linkMsg);
            //将新表项加入映射表
            MappingTable.mapList.add(map);
            System.out.println("创建新映射表项，设备连接标识为:"+map.getConnSeq()+",子路径序号为："+map.getPathNum()+
                    ",客户端splb地址为："+map.getOrigAddr()+",tun转换后地址为："+map.getMappedIP()+",目前共有"+MappingTable.mapList.size() +"个表项");

        }
        else if (outputList.size()==1 && outputList.get(0).getPathNum()!=pathNum) {
            //若已有设备连接，但路径是新的，则新增表项并找到队列
//            LinkedBlockingQueue<HonData> uplinkQueue =outputList.get(0).getQueueList().get(MappingTable.QUEUE_UPLINK); //两路共用同一个上行队列(暂时没用到)
            LinkedBlockingQueue<HonData> downlinkQueue =new LinkedBlockingQueue<>(256);
            linkMsg=outputList.get(0).getLinkMsg(); //两路共用
            map=new MappingTable(hdr.getConnSeq(),hdr.getPathNum(),origAddr,mappedIP, downlinkQueue,linkMsg);
            //将新表项加入映射表
            MappingTable.mapList.add(map);
            System.out.println("创建新映射表项，设备连接标识为:"+map.getConnSeq()+",子路径序号为："+map.getPathNum()+
                    ",客户端splb地址为："+map.getOrigAddr()+",tun转换后地址为："+map.getMappedIP()+",目前共有"+MappingTable.mapList.size() +"个表项");
        }
        else {
            //若已有表项，则直接获取
            for (MappingTable m : outputList){
                if (m.getPathNum()==pathNum){
                    map=m;
                    map.connSeq=hdr.getConnSeq();
                    linkMsg=m.getLinkMsg();
                    //若客户端连接地址有变，则进行更新
                    if (!origAddr.equals(map.getOrigAddr()))
                        map.setOrigAddr(origAddr);
                    break;
                }
            }
        }
        //更新目的地址
        if (linkMsg!=null){
            linkMsg.dstIP=dstIP;
        }
        return map;
    }

    //获取同一连接的另一路的映射表项
    public static MappingTable getBroMap(MappingTable map){
        ArrayList<MappingTable> mapList= getByMappedIP(MappingTable.mapList,map.getMappedIP());
        for (MappingTable m:mapList){
            if (!m.equals(map))
                return m;
        }
        return null;
    }

    public static synchronized int getMappingCount() { return mapList.size(); }

    //获取未分配的地址
    public static InetAddress getIdleAddr(){
        try {
         for (int i=0;i<addrPool.length;i++){
             if (!addrPool[i]){
                 addrPool[i]=true;
                 String addr=new String("10.0.0."+i);

                     return InetAddress.getByName(addr);
                 }
             }
         }
        catch (UnknownHostException e) {
            throw new RuntimeException(e);
        }
        return null;
    }

    //判断地址是否是给定的映射地址10.0.0.x
    public static boolean isMappedIP(InetAddress inetAddress){
        //若映射地址不以10.0.0开头,则返回false
         String addr=inetAddress.getHostAddress();
        int pos=addr.indexOf(".",addr.indexOf(".",addr.indexOf(".") +1) +1); //第三个“.“的位置
        return addr.substring(0, pos).equals("10.0.0");
    }

    public void refresh(){
         ackTime=0;  //重置回传ack的时间
         linkMsg.recreate(); //重置连接信息
    }


}
