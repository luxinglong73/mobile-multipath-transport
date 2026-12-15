package com.ustadmobile.mesh.vnet.wifi

import com.ustadmobile.mesh.vnet.VirtualNodeDatagramSocket
import java.net.InetAddress

/**
 * Event triggered by the MeshWifiManager when a new connection
 */
data class WifiConnectEvent(
    val neighborPort: Int,
    val neighborInetAddress: InetAddress,
    val socket: VirtualNodeDatagramSocket,
    val neighborVirtualAddress: Int,
)
