package com.ustadmobile.mesh.vnet

import com.ustadmobile.mesh.mmcp.MmcpPong

interface PongListener {

    fun onPongReceived(
        fromNode: Int,
        pong: MmcpPong,
    )

}