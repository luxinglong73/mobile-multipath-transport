package com.ustadmobile.mesh.vnet

import app.cash.turbine.test
import com.ustadmobile.mesh.log.MNetLoggerStdout
import com.ustadmobile.mesh.ext.addressToByteArray
import com.ustadmobile.mesh.ext.addressToDotNotation
import com.ustadmobile.mesh.ext.ip4AddressToInt
import com.ustadmobile.mesh.ext.requireAsIpv6
import com.ustadmobile.mesh.mmcp.MmcpHotspotRequest
import com.ustadmobile.mesh.mmcp.MmcpHotspotResponse
import com.ustadmobile.mesh.mmcp.MmcpMessage
import com.ustadmobile.mesh.mmcp.MmcpPing
import com.ustadmobile.mesh.mmcp.MmcpPong
import com.ustadmobile.mesh.test.EchoDatagramServer
import com.ustadmobile.mesh.test.TestVirtualNode
import com.ustadmobile.mesh.test.assertByteArrayEquals
import com.ustadmobile.mesh.test.connectTo
import com.ustadmobile.mesh.vnet.VirtualPacket.Companion.ADDR_BROADCAST
import com.ustadmobile.mesh.vnet.wifi.WifiConnectConfig
import com.ustadmobile.mesh.vnet.wifi.HotspotType
import com.ustadmobile.mesh.vnet.wifi.MeshWifiManager
import com.ustadmobile.mesh.vnet.wifi.LocalHotspotRequest
import com.ustadmobile.mesh.vnet.wifi.LocalHotspotResponse
import com.ustadmobile.mesh.vnet.wifi.state.MeshWifiState
import com.ustadmobile.mesh.vnet.wifi.HotspotStatus
import com.ustadmobile.mesh.vnet.wifi.state.WifiDirectState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.timeout
import org.mockito.kotlin.verifyBlocking
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class VirtualNodeTest {


    private val logger = MNetLoggerStdout()

    private val json = Json {
        encodeDefaults = true
    }



}