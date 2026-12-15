package com.ustadmobile.mesh.vnet.wifi

data class LocalHotspotRequest(
    val preferredBand: ConnectBand,
    val preferredType: HotspotType,
) {
}