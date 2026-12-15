package com.ustadmobile.mesh.vnet.wifi.state

import com.ustadmobile.mesh.vnet.wifi.WifiConnectConfig
import com.ustadmobile.mesh.vnet.wifi.HotspotStatus

data class WifiDirectState(
    val hotspotStatus: HotspotStatus = HotspotStatus.STOPPED,
    val error: Int = 0,
    val config: WifiConnectConfig? = null,
) {
}