package com.ustadmobile.mesh.vnet

import com.ustadmobile.mesh.ext.addressToDotNotation
import com.ustadmobile.mesh.vnet.bluetooth.MeshBluetoothState
import com.ustadmobile.mesh.vnet.wifi.WifiConnectConfig
import kotlinx.serialization.json.Json
import java.net.InetAddress
import java.net.URLDecoder
import com.ustadmobile.mesh.ext.requireAddressAsInt
import java.net.URLEncoder

/**
 *
 */
data class MeshConnectLink(
    val uri: String,
    val virtualAddress: Int,
    val hotspotConfig: WifiConnectConfig?,
    val bluetoothConfig: MeshBluetoothState?
) {

    companion object {

        const val PROTO = "mesh"

        private const val PROTO_PREFIX = "${PROTO}://"

        fun fromComponents(
            nodeAddr: Int,
            port: Int,
            hotspotConfig: WifiConnectConfig?,
            bluetoothConfig: MeshBluetoothState?,
            json: Json,
        ) : MeshConnectLink {
            val uri = buildString {
                append("$PROTO_PREFIX${nodeAddr.addressToDotNotation()}:$port/?")
                if(hotspotConfig != null) {
                    append("hotspot=")
                    append(
                        URLEncoder.encode(json.encodeToString(
                            WifiConnectConfig.serializer(), hotspotConfig
                        ), "UTF-8")
                    )
                }
                if(hotspotConfig != null && bluetoothConfig != null) {
                    append("&")
                }
                if(bluetoothConfig != null) {
                    append("bluetooth=")
                    append(
                        URLEncoder.encode(json.encodeToString(
                            MeshBluetoothState.serializer(), bluetoothConfig
                        ), "UTF-8")
                    )
                }
            }

            return MeshConnectLink(
                uri = uri,
                virtualAddress = nodeAddr,
                hotspotConfig = hotspotConfig,
                bluetoothConfig = bluetoothConfig,
            )
        }

        fun parseUri(
            uri: String,
            json: Json = Json,
        ): MeshConnectLink {
            val uriLowerCase = uri.lowercase()
            if(!uriLowerCase.startsWith(PROTO_PREFIX))
                throw IllegalArgumentException("Mesh connect url must start with $PROTO://")

            val addr = uri.substringAfter(PROTO_PREFIX).substringBefore(":")
            val inetAddr = InetAddress.getByName(addr)

            val searchStr = uri.substringAfter("?")
            val searchComponents = searchStr.split('&').map { param ->
                param.split("=", limit = 2).let {
                    Pair(URLDecoder.decode(it[0], "UTF-8"), URLDecoder.decode(it[1], "UTF-8"))
                }
            }.toMap()
            val hotspotConfig = searchComponents["hotspot"]?.let {
                json.decodeFromString(WifiConnectConfig.serializer(), it)
            }

            val bluetoothConfig = searchComponents["bluetooth"]?.let {
                json.decodeFromString(MeshBluetoothState.serializer(), it)
            }

            return MeshConnectLink(
                uri = uri,
                virtualAddress = inetAddr.requireAddressAsInt(),
                hotspotConfig = hotspotConfig,
                bluetoothConfig = bluetoothConfig,
            )
        }

    }

}