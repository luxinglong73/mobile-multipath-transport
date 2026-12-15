package com.neu.acceleration.controller

import android.util.Log
import com.ustadmobile.mesh.vnet.AndroidVirtualNode
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

object ConnectUriLogger {

    @JvmStatic
    fun start(node: AndroidVirtualNode) {
        GlobalScope.launch {
            node.state.collect { st ->
                st.connectUri?.let {
                    Log.i("Mesh", "[Mesh] connectUri=$it")
                    cancel() // 只打印一次即可
                }
            }
        }
    }
} 