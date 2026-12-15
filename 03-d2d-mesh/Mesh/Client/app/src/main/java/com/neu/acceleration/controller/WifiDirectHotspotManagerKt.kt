package com.neu.acceleration.controller

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.ustadmobile.mesh.log.MNetLoggerStdout
import com.ustadmobile.mesh.vnet.AndroidVirtualNode
import com.ustadmobile.mesh.vnet.wifi.ConnectBand
import com.ustadmobile.mesh.vnet.wifi.HotspotType
import com.ustadmobile.mesh.vnet.wifi.LocalHotspotResponse
import com.ustadmobile.mesh.vnet.wifi.WifiDirectError
import kotlinx.coroutines.runBlocking

object VirtualNodeFactory {
    
    fun createAndroidVirtualNode(
        context: Context,
        dataStore: DataStore<Preferences>
    ): AndroidVirtualNode {
        return AndroidVirtualNode(
            appContext = context,
            logger = MNetLoggerStdout(),
            dataStore = dataStore
        )
    }
    
    /**
     * 启用或禁用WiFi热点的辅助方法，处理suspend函数调用
     */
    fun setWifiHotspotEnabled(
        virtualNode: AndroidVirtualNode,
        enabled: Boolean,
        preferredBand: ConnectBand,
        hotspotType: HotspotType
    ): LocalHotspotResponse? {
        return runBlocking {
            virtualNode.setWifiHotspotEnabled(enabled, preferredBand, hotspotType)
        }
    }
    
    /**
     * 获取WiFi Direct错误信息的辅助方法
     */
    fun getWifiDirectErrorString(errorCode: Int): String {
        return WifiDirectError.errorString(errorCode)
    }
} 