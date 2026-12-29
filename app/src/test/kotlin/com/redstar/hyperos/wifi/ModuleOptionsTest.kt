package com.redstar.hyperos.wifi

import com.redstar.hyperos.wifi.ui.DashboardState
import com.redstar.hyperos.wifi.ui.ModuleState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleOptionsTest {
    @Test fun allSettingsRoundTrip() {
        for (flags in 0..31) {
            val options = ModuleOptions.decode(flags)
            assertEquals(flags, options.encode())
            assertEquals(options.enabled && options.controlCenter, options.tileActive)
            assertEquals(options.enabled && options.settingsGestures, options.gesturesActive)
            assertEquals(options.enabled && options.multilineIp, options.ipActive)
            assertEquals(options.keepDisconnected && (options.tileActive || options.gesturesActive), options.pauseOnDisconnect)
        }
    }

    @Test fun masterSwitchPreservesIndividualChoices() {
        val custom = ModuleOptions(controlCenter = false, multilineIp = false)
        val paused = custom.copy(enabled = false)
        assertFalse(paused.gesturesActive)
        assertFalse(paused.pauseOnDisconnect)
        assertEquals(custom, ModuleOptions.decode(paused.encode()).copy(enabled = true))
    }

    @Test fun controlCenterCanPauseEvenWhenSettingsGesturesAreOff() {
        val options = ModuleOptions(settingsGestures = false)
        assertTrue(options.pauseOnDisconnect)
        assertFalse(options.copy(controlCenter = false).pauseOnDisconnect)
        assertFalse(options.copy(keepDisconnected = false).pauseOnDisconnect)
    }

    @Test fun scopeHealthDistinguishesInstallationAndSilence() {
        assertEquals(HookStatus.READY, HookStatus.installed(true, true))
        assertEquals(HookStatus.UNSUPPORTED, HookStatus.installed(false, false))
        assertEquals(HookStatus.PARTIAL, HookStatus.installed(true, false))
        assertEquals(HookStatus.PARTIAL, HookStatus.installed(false, true))
        assertEquals(HookStatus.NO_REPLY, HookStatus.fromResult(-1))
        for (status in HookStatus.entries) assertEquals(status, HookStatus.fromResult(status.resultCode))
    }

    @Test fun dashboardNeverClaimsActivationFromOneReply() {
        val state = DashboardState(ModuleOptions())
        assertEquals(ModuleState.CHECKING, state.status)
        for (a in HookStatus.entries) for (b in HookStatus.entries) {
            val result = state.copy(reports = mapOf(Scope.SYSTEM_UI to a, Scope.SETTINGS to b))
            assertEquals(a == HookStatus.READY && b == HookStatus.READY, result.status == ModuleState.READY)
            assertEquals(ModuleState.DISABLED, result.copy(options = ModuleOptions(enabled = false)).status)
        }
        assertEquals(ModuleState.WAITING, state.copy(reports = Scope.entries.associateWith { HookStatus.NO_REPLY }).status)
        assertEquals(ModuleState.UNSUPPORTED, state.copy(reports = Scope.entries.associateWith { HookStatus.UNSUPPORTED }).status)
        assertEquals(ModuleState.PARTIAL, state.copy(reports = Scope.entries.associateWith { HookStatus.PARTIAL }).status)
        assertEquals(ModuleState.IDLE, state.copy(options = ModuleOptions.decode(1)).status)
    }
}
