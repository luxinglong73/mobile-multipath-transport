package com.ustadmobile.mesh.vnet.wifi

import com.ustadmobile.mesh.vnet.wifi.state.MeshWifiState
import kotlinx.coroutines.flow.Flow


interface MeshWifiManager {

    val state: Flow<MeshWifiState>

    val is5GhzSupported: Boolean

    suspend fun requestHotspot(
        requestMessageId: Int,
        request: LocalHotspotRequest
    ): LocalHotspotResponse

    suspend fun deactivateHotspot()


    suspend fun connectToHotspot(
        config: WifiConnectConfig,
        timeout: Long = 90_000,
    )

}