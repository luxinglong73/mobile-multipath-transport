package com.neu.acceleration.controller

import android.util.Log
import com.ustadmobile.mesh.vnet.AndroidVirtualNode
import com.ustadmobile.mesh.vnet.wifi.ConnectBand
import com.ustadmobile.mesh.vnet.wifi.HotspotType
import com.ustadmobile.mesh.vnet.wifi.WifiConnectConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object NodeCoroutineHelper {

    private const val TAG = "NodeCoroutineHelper"

    interface ConnectCallback {
        fun onResult(success: Boolean, error: String?)
    }

    /**
     * 从 Java 侧调用，用协程执行 node.connectAsStation
     */
    @JvmStatic
    fun connectAsStation(node: AndroidVirtualNode, cfg: WifiConnectConfig, cb: ConnectCallback?) {
        GlobalScope.launch(Dispatchers.IO) {
            try {
                prepareAndConnectAsStation(
                    stopLocalHotspot = {
                        Log.i(TAG, "Stopping any local hotspot before station connect")
                        node.setWifiHotspotEnabled(
                            false,
                            ConnectBand.BAND_5GHZ,
                            HotspotType.WIFIDIRECT_GROUP,
                        )
                    },
                    disconnectOldStation = {
                        Log.i(TAG, "Disconnecting any previous station network")
                        node.disconnectWifiStation()
                    },
                    connectTargetStation = {
                        Log.i(TAG, "Connecting to target hotspot: ${cfg.ssid}")
                        node.connectAsStation(cfg)
                    },
                )
                withContext(Dispatchers.Main) {
                    cb?.onResult(true, null)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Station role transition failed", e)
                withContext(Dispatchers.Main) {
                    cb?.onResult(false, e.message)
                }
            }
        }
    }

    internal suspend fun prepareAndConnectAsStation(
        stopLocalHotspot: suspend () -> Unit,
        disconnectOldStation: suspend () -> Unit,
        connectTargetStation: suspend () -> Unit,
    ) {
        stopLocalHotspot()
        disconnectOldStation()
        connectTargetStation()
    }
}
