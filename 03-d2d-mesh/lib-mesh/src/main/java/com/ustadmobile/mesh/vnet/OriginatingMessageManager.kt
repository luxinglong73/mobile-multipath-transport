package com.ustadmobile.mesh.vnet

import android.util.Log
import com.ustadmobile.mesh.ext.addressToDotNotation
import com.ustadmobile.mesh.ext.requireAddressAsInt
import com.ustadmobile.mesh.log.MNetLogger
import com.ustadmobile.mesh.mmcp.MmcpOriginatorMessage
import com.ustadmobile.mesh.mmcp.MmcpPing
import com.ustadmobile.mesh.mmcp.MmcpPong
import com.ustadmobile.mesh.vnet.VirtualPacket.Companion.ADDR_BROADCAST
import com.ustadmobile.mesh.vnet.socket.ChainSocketNextHop
import com.ustadmobile.mesh.vnet.wifi.state.MeshWifiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.NoRouteToHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit



/*
1.网络拓扑发现
定期广播原始消息(Originating Messages)到网络中
接收、处理和转发来自其他节点的原始消息
自动发现网络中的新节点，尤其是直接邻居
2. 路由表维护
维护到网络中各节点的最佳路径信息
根据消息新鲜度和跳数选择最优路径
提供路由查询功能，支持虚拟节点间的通信
3. 连接状态监控
通过定期 Ping/Pong 机制测量与邻居节点的连接质量
跟踪邻居节点的响应时间，用于路由质量评估
检测并移除长时间无响应的节点（节点丢失检测）
4. 连接恢复机制
尝试恢复与热点节点的临时断开连接
对新发现的邻居立即发送原始消息以加速双向连接建立
提供主动添加新邻居的方法，支持 WiFi 站点连接后的网络整合
5. 网络信息收集与分享
收集链路质量信息（如 Ping 时间）
在原始消息中传递网络配置信息
通过状态流向外部组件提供网络拓扑变化通知
 */
class OriginatingMessageManager(
    localNodeInetAddr: InetAddress,
    private val logger: MNetLogger,
    private val scheduledExecutorService: ScheduledExecutorService,
    private val nextMmcpMessageId: () -> Int,
    private val getWifiState: () -> MeshWifiState,
    private val pingTimeout: Int = 15_000,
    private val originatingMessageNodeLostThreshold: Int = 10000,
    lostNodeCheckInterval: Int = 1_000,
) {

    private val logPrefix ="[OriginatingMessageManager for ${localNodeInetAddr}] "

    private val scope = CoroutineScope(Dispatchers.IO + Job())

    private val localNodeAddress = localNodeInetAddr.requireAddressAsInt()

    /**
     * The currently known latest originator messages that can be used to route traffic.
     */
    private val originatorMessages: MutableMap<Int, VirtualNode.LastOriginatorMessage> = ConcurrentHashMap()

    private val _state = MutableStateFlow<Map<Int, VirtualNode.LastOriginatorMessage>>(emptyMap())

    val state: Flow<Map<Int, VirtualNode.LastOriginatorMessage>> = _state.asStateFlow()

    private val receivedMessages: Flow<VirtualNode.LastOriginatorMessage> = MutableSharedFlow(
        replay = 1 , extraBufferCapacity = 0, onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    data class PendingPing(
        val ping: MmcpPing,
        val toVirtualAddr: Int,
        val timesent: Long
    )

    data class PingTime(
        val nodeVirtualAddr: Int,
        val pingTime: Short,
        val timeReceived: Long,
    )

    private val pendingPings = CopyOnWriteArrayList<PendingPing>()

    private val neighborPingTimes: MutableMap<Int, PingTime> = ConcurrentHashMap()

    private val sendOriginatingMessageRunnable = Runnable {
        val originatingMessage = makeOriginatingMessage()

//        logger(
//            priority = Log.VERBOSE,
//            message = { "$logPrefix sending originating message " +
//                    "messageId=${originatingMessage.messageId} sentTime=${originatingMessage.sentTime}"
//            }
//        )

        val packet = originatingMessage.toVirtualPacket(
            toAddr = ADDR_BROADCAST,
            fromAddr = localNodeAddress,
            lastHopAddr = localNodeAddress,
            hopCount = 1,
        )

        val neighbors = originatorMessages.filter {
            it.value.hopCount == 1.toByte()
        }

        neighbors.forEach {
            val lastOriginatorMessage = it.value
            try {
                lastOriginatorMessage.receivedFromSocket.send(
                    nextHopAddress = lastOriginatorMessage.lastHopRealInetAddr,
                    nextHopPort = lastOriginatorMessage.lastHopRealPort,
                    virtualPacket = packet,
                )
            }catch(e: Exception) {
                logger(Log.WARN, "$logPrefix : sendOriginatingMessagesRunnable: exception sending to " +
                        "${it.key.addressToDotNotation()} through ${it.value.lastHopRealInetAddr}:${it.value.lastHopRealPort}",
                    e)
            }
        }

        //check if we have an active station connection but have lost the originating message from
        // the hotspot node e.g. node slowed down for a while, app restart, etc.
        //Send it an originating message even if we haven't receive one from it lately
        //This could help restore a connection that died temporarily.
        val stationState = getWifiState().wifiStationState
        val stationNeighborInetAddr = stationState.config?.linkLocalAddr
        val stationDatagramPort = stationState.config?.port
        if(stationNeighborInetAddr != null &&
            !neighbors.any { it.value.lastHopRealInetAddr == stationNeighborInetAddr }
            && stationDatagramPort != null
            && stationState.stationBoundDatagramSocket != null
        ) {
            logger(Log.WARN, "$logPrefix : sendOriginatingMessagesRunnable: have not received " +
                    " originating message from hotspot we are connected to as station. Retrying")
            try {
                stationState.stationBoundDatagramSocket.send(
                    nextHopAddress = stationNeighborInetAddr,
                    nextHopPort = stationDatagramPort,
                    virtualPacket = packet,
                )
            }catch(e: Exception) {
                logger(Log.ERROR, "$logPrefix : sendOriginatingMessagesRunnable: could not " +
                        "send originating message to group owner", e)
            }
        }else if(stationNeighborInetAddr != null && stationState.stationBoundDatagramSocket == null) {
            logger(Log.WARN, "$logPrefix : sendOriginatingMessagesRunnable : could not send " +
                    "originating message to group owner socket not set on state")
        }

    }

    private val pingNeighborsRunnable = Runnable {
        val neighbors = neighbors()
        neighbors.forEach {
            val neighborVirtualAddr = it.first
            val lastOrigininatorMessage = it.second
            val pingMessage = MmcpPing(messageId = nextMmcpMessageId())
            pendingPings.add(PendingPing(pingMessage, neighborVirtualAddr, System.currentTimeMillis()))
            logger(
                priority = Log.VERBOSE,
                message = { "$logPrefix pingNeighborsRunnable: send ping to ${neighborVirtualAddr.addressToDotNotation()}" }
            )

            it.second.receivedFromSocket.send(
                nextHopAddress = lastOrigininatorMessage.lastHopRealInetAddr,
                nextHopPort = lastOrigininatorMessage.lastHopRealPort,
                virtualPacket = pingMessage.toVirtualPacket(
                    toAddr = neighborVirtualAddr,
                    fromAddr = localNodeAddress,
                    lastHopAddr = localNodeAddress,
                    hopCount = 1,
                )
            )
        }

        //Remove expired pings
        val pingTimeoutThreshold = System.currentTimeMillis() - pingTimeout
        pendingPings.removeIf { it.timesent < pingTimeoutThreshold }
    }

    private val checkLostNodesRunnable = Runnable {
        val timeNow = System.currentTimeMillis()
        val nodesLost = originatorMessages.entries.filter {
            (timeNow - it.value.timeReceived) > originatingMessageNodeLostThreshold
        }

        nodesLost.forEach {
            logger(Log.DEBUG, {"$logPrefix : checkLostNodesRunnable: " +
                    "Lost ${it.key.addressToDotNotation()} - no contact for ${timeNow - it.value.timeReceived}ms"})
            originatorMessages.remove(it.key)
        }

        _state.takeIf { !nodesLost.isEmpty() }?.value = originatorMessages.toMap()
    }

    private val sendOriginatorMessagesFuture = scheduledExecutorService.scheduleAtFixedRate(
        sendOriginatingMessageRunnable, 1000, 3000, TimeUnit.MILLISECONDS
    )

    private val pingNeighborsFuture = scheduledExecutorService.scheduleAtFixedRate(
        pingNeighborsRunnable, 1000, 10000, TimeUnit.MILLISECONDS
    )

    private val checkLostNodesFuture = scheduledExecutorService.scheduleAtFixedRate(
        checkLostNodesRunnable, lostNodeCheckInterval.toLong(), lostNodeCheckInterval.toLong(), TimeUnit.MILLISECONDS
    )

    @Volatile
    private var closed = false


    private fun makeOriginatingMessage(): MmcpOriginatorMessage {
        return MmcpOriginatorMessage(
            messageId = nextMmcpMessageId(),
            pingTimeSum = 0,
            connectConfig = getWifiState().connectConfig,
            sentTime = System.currentTimeMillis()
        )
    }


    private fun assertNotClosed() {
        if(closed)
            throw IllegalStateException("$logPrefix is closed!")
    }


    fun onReceiveOriginatingMessage(
        mmcpMessage: MmcpOriginatorMessage,
        datagramPacket: DatagramPacket,
        datagramSocket: VirtualNodeDatagramSocket,
        virtualPacket: VirtualPacket,
    ): Boolean {
        assertNotClosed()
        //Dont keep originator messages in our own table for this node
        logger(
            Log.VERBOSE,
            message= {
                "$logPrefix received originating message from " +
                        "${virtualPacket.header.fromAddr.addressToDotNotation()} via " +
                        virtualPacket.header.lastHopAddr.addressToDotNotation()
            }
        )


        val connectionPingTime = neighborPingTimes[virtualPacket.header.lastHopAddr]?.pingTime ?: 0
        MmcpOriginatorMessage.takeIf { connectionPingTime != 0.toShort() }
            ?.incrementPingTimeSum(virtualPacket, connectionPingTime)

        val currentOriginatorMessage = originatorMessages[virtualPacket.header.fromAddr]


        //Update this only if it is more recent and/or better. It might be that we are getting it back
        //via some other (suboptimal) route with more hops
        val currentlyKnownSentTime = (currentOriginatorMessage?.originatorMessage?.sentTime ?: 0)
        val currentlyKnownHopCount = (currentOriginatorMessage?.hopCount ?: Byte.MAX_VALUE)
        val receivedFromRealInetAddr = datagramPacket.address
        val receivedFromSocket = datagramSocket
        val isMoreRecentOrBetter = mmcpMessage.sentTime > currentlyKnownSentTime
                || mmcpMessage.sentTime == currentlyKnownSentTime && virtualPacket.header.hopCount < currentlyKnownHopCount
        val isNewNeighbor = virtualPacket.header.hopCount == 1.toByte() &&
                !originatorMessages.containsKey(virtualPacket.header.fromAddr)

        logger(
            Log.VERBOSE,
            message = {
                "$logPrefix received originating message from " +
                        "${virtualPacket.header.fromAddr.addressToDotNotation()} via ${virtualPacket.header.lastHopAddr.addressToDotNotation()}" +
                        " messageId=${mmcpMessage.messageId} " +
                        " hopCount=${virtualPacket.header.hopCount} sentTime=${mmcpMessage.sentTime} " +
                        " Currently known: senttime=$currentlyKnownSentTime  hop count = $currentlyKnownHopCount " +
                        "isMoreRecentOrBetter=$isMoreRecentOrBetter "
            }
        )

        if(currentOriginatorMessage == null || isMoreRecentOrBetter) {
            originatorMessages[virtualPacket.header.fromAddr] = VirtualNode.LastOriginatorMessage(
                originatorMessage = mmcpMessage.copyWithPingTimeIncrement(connectionPingTime),
                timeReceived = System.currentTimeMillis(),
                lastHopAddr = virtualPacket.header.lastHopAddr,
                hopCount = virtualPacket.header.hopCount,
                lastHopRealInetAddr = receivedFromRealInetAddr,
                receivedFromSocket = receivedFromSocket,
                lastHopRealPort = datagramPacket.port
            )
            logger(
                Log.VERBOSE,
                message = {
                    "$logPrefix update originator messages: " +
                            "currently known nodes = ${originatorMessages.keys.joinToString { it.addressToDotNotation() }}"
                }
            )

            _state.value = originatorMessages.toMap()
        }

        if(isNewNeighbor) {
            //trigger immediate sending of originator messages so it can see us
            scheduledExecutorService.submit(sendOriginatingMessageRunnable)
        }

        return isMoreRecentOrBetter
    }

    fun onPongReceived(
        fromVirtualAddr: Int,
        pong: MmcpPong,
    ) {
        val pendingPingPredicate : (PendingPing) -> Boolean = {
            it.ping.messageId == pong.replyToMessageId && it.toVirtualAddr == fromVirtualAddr
        }

        val pendingPing = pendingPings.firstOrNull(pendingPingPredicate)

        if(pendingPing == null){
            logger(Log.WARN, "$logPrefix : onPongReceived : pong from " +
                    "${fromVirtualAddr.addressToDotNotation()} does not match any known sent ping")
            return
        }

        val timeNow = System.currentTimeMillis()

        //Sometimes unit tests will run very quickly, and test may fail if ping time is 0
        val pingTime = maxOf((timeNow - pendingPing.timesent).toShort(), 1)
        logger(
            Log.VERBOSE, {"$logPrefix received ping from ${fromVirtualAddr.addressToDotNotation()} " +
                "pingTime=$pingTime"}
        )

        neighborPingTimes[fromVirtualAddr] = PingTime(
            nodeVirtualAddr = fromVirtualAddr,
            pingTime = pingTime,
            timeReceived = timeNow,
        )

        pendingPings.removeIf(pendingPingPredicate)
    }

    fun findOriginatingMessageFor(addr: Int): VirtualNode.LastOriginatorMessage? {
        return originatorMessages[addr]
    }


    fun lookupNextHopForChainSocket(address: InetAddress, port: Int): ChainSocketNextHop {
        val addressInt = address.requireAddressAsInt()

        val originatorMessage = originatorMessages[addressInt]

        return when {
            //Destination address is this node
            addressInt == localNodeAddress -> {
                ChainSocketNextHop(InetAddress.getLoopbackAddress(), port, true, null)
            }

            //Destination is a direct neighbor (final destination) - connect to the actual socket itself
            originatorMessage != null && originatorMessage.hopCount == 1.toByte() -> {
                ChainSocketNextHop(originatorMessage.lastHopRealInetAddr, port, true,
                        originatorMessage.receivedFromSocket.boundNetwork)
            }

            //Destination is not a direct neighbor, but we have a route there
            originatorMessage != null -> {
                ChainSocketNextHop(originatorMessage.lastHopRealInetAddr,
                    originatorMessage.lastHopRealPort, false,
                    originatorMessage.receivedFromSocket.boundNetwork)
            }

            //No route available to reach the given address
            else -> {
                logger(Log.ERROR, "$logPrefix : No route to virtual host: $address")
                throw NoRouteToHostException("No route to virtual host $address")
            }
        }
    }


    /**
     * Run the process to add a new neighbor (e.g. after a Wifi station connection is established).
     *
     * This will send originating messages to the neighbor node and wait until we receive an
     * originating message reply (up until a timeout)
     *
     * @param neighborRealInetAddr the InetAddress of the neighbor (e.g. real IP address)
     * @param neighborRealPort The port on which the neighbor is running VirtualNodeDatagramSocket
     * @param socket our VirtualNodeDatagramSocket through which we will attempt to communicate with
     *        the new neighbor - this is often the socket bound to a Network object after a new
     *        wifi connection is established
     * @param timeout the timeout (in ms) for the new connection to be established. If the timeout
     *        is exceeded an exception will be thrown
     * @param sendInterval the interval period for sending out originating messages to the new neighbor
     */
    suspend fun addNeighbor(
        neighborRealInetAddr: InetAddress,
        neighborRealPort: Int,
        socket: VirtualNodeDatagramSocket,
        timeout: Int = 15_000,
        sendInterval: Int = 1_000,
    ) {
        logger(Log.DEBUG, "$logPrefix: addNeighbor - sending originating messages out")

        //send originating packets out to the other device until we get something back from it
        val sendOriginatingMessageJob = scope.launch {
            try {
                val originatingMessage = makeOriginatingMessage()
                socket.send(
                    nextHopAddress = neighborRealInetAddr,
                    nextHopPort = neighborRealPort,
                    virtualPacket = originatingMessage.toVirtualPacket(
                        toAddr = ADDR_BROADCAST,
                        fromAddr = localNodeAddress,
                        lastHopAddr = localNodeAddress,
                        hopCount = 1,
                    )
                )
            }catch(e: Exception) {
                logger(Log.WARN, "$logPrefix : addNeighbor : exception trying to send originating message", e)
            }

            delay(sendInterval.toLong())
        }

        try {
            withTimeout(timeout.toLong()) {
                val replyMessage = receivedMessages.filter {
                    it.lastHopRealInetAddr == neighborRealInetAddr && it.lastHopRealPort == neighborRealPort
                }.first()
                logger(Log.DEBUG, "$logPrefix addNeighbor - received originating message reply " +
                        "from ${replyMessage.lastHopAddr.addressToDotNotation()}")
            }
        }finally {
            sendOriginatingMessageJob.cancel()
        }

    }

    fun neighbors() : List<Pair<Int, VirtualNode.LastOriginatorMessage>> {
        return originatorMessages.filter { it.value.hopCount == 1.toByte() }.map {
            it.key to it.value
        }
    }


    fun close(){
        sendOriginatorMessagesFuture.cancel(true)
        pingNeighborsFuture.cancel(true)
        checkLostNodesFuture.cancel(true)
        scope.cancel("$logPrefix closed")
        closed = true
    }

}