package com.ustadmobile.mesh.vnet.bluetooth

import kotlinx.serialization.Serializable

@Serializable
data class MeshBluetoothState(
    val deviceName: String? = null,
) {
}