package com.ustadmobile.mesh.vnet

import com.ustadmobile.mesh.vnet.bluetooth.MeshBluetoothState
import com.ustadmobile.mesh.vnet.wifi.state.MeshWifiState

data class LocalNodeState(
    val address: Int = 0,
    val wifiState: MeshWifiState = MeshWifiState(),
    val bluetoothState: MeshBluetoothState = MeshBluetoothState(deviceName = ""),
    val connectUri: String? = null,
    val originatorMessages: Map<Int, VirtualNode.LastOriginatorMessage> = emptyMap(),
) {
}
