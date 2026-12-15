package com.ustadmobile.mesh.vnet.datagram

import com.ustadmobile.mesh.log.MNetLogger
import com.ustadmobile.mesh.vnet.VirtualRouter
import java.net.DatagramSocket

/**
 * Thin wrapper required so that we can access the protected constructor specifying the impl class
 */
class VirtualDatagramSocket2(
    router: VirtualRouter,
    localVirtualAddress: Int,
    logger: MNetLogger,
): DatagramSocket(VirtualDatagramSocketImpl(
    router = router,
    localVirtualAddress = localVirtualAddress,
    logger = logger,
))

