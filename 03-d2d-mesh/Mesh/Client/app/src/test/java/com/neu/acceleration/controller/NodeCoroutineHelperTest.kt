package com.neu.acceleration.controller

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class NodeCoroutineHelperTest {

    @Test
    fun stationConnectionStopsLocalGroupBeforeConnecting() = runBlocking {
        val calls = mutableListOf<String>()

        NodeCoroutineHelper.prepareAndConnectAsStation(
            stopLocalHotspot = { calls += "stop-hotspot" },
            disconnectOldStation = { calls += "disconnect-station" },
            connectTargetStation = { calls += "connect-target" },
        )

        assertEquals(
            listOf("stop-hotspot", "disconnect-station", "connect-target"),
            calls,
        )
    }
}
