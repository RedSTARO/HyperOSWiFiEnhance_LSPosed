package com.redstar.hyperos.wifi.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ManualDisconnectTest {
    private fun unexpected(): Nothing = error("Unexpected Wi-Fi operation")

    @Test fun tileAndMatchingRowPauseOnlyTheCurrentIdWithoutAnotherDisconnect() {
        for (row in listOf(null, 0)) {
            val paused = mutableListOf<Int>()
            val result = disconnectCurrentNetwork(row, true, { 0 }, paused::add, ::unexpected)
            assertEquals(DisconnectResult.PAUSED, result)
            assertEquals(listOf(0), paused)
        }
    }

    @Test fun noConnectionOrStaleRowLeavesTheHostInControl() {
        for ((row, current) in listOf(null to -1, 4 to -1, 4 to 5)) {
            val result = disconnectCurrentNetwork(row, true, { current }, { unexpected() }, ::unexpected)
            assertEquals(DisconnectResult.NOT_CONNECTED, result)
        }
    }

    @Test fun disabledOptionOnlyDisconnects() {
        val result = disconnectCurrentNetwork(1, false, { 1 }, { unexpected() }, { true })
        assertEquals(DisconnectResult.DISCONNECTED, result)
    }

    @Test fun rejectedPauseFallsBackOnlyWhileOnTheSameNetwork() {
        val ids = listOf(3, 4).iterator()
        val switched = disconnectCurrentNetwork(null, true, ids::next, { false }, ::unexpected)
        assertEquals(DisconnectResult.FAILED, switched)
        for (accepted in listOf(true, false)) {
            val result = disconnectCurrentNetwork(null, true, { 3 }, { false }, { accepted })
            assertEquals(if (accepted) DisconnectResult.DISCONNECTED else DisconnectResult.FAILED, result)
        }
    }

    @Test fun onlyManuallyDisabledPreviouslyConnectedNetworksGetThePauseHint() {
        // 0 includes the state after a stock reconnect; 6/8 are no-internet/password failures.
        for (reason in 0..15) {
            if (reason != 7) assertNull(manualDisconnectHint(reason, true, true))
        }
        assertNull(manualDisconnectHint(7, false, true))
        assertEquals("已手动断开，自动连接暂停至下次手动连接", manualDisconnectHint(7, true, true))
        assertEquals("已手动断开", manualDisconnectHint(7, true, false))
    }
}
