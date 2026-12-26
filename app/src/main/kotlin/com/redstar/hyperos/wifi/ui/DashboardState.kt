package com.redstar.hyperos.wifi.ui

import com.redstar.hyperos.wifi.HookStatus
import com.redstar.hyperos.wifi.ModuleOptions
import com.redstar.hyperos.wifi.Scope

internal enum class Appearance { SYSTEM, LIGHT, DARK }

internal enum class NetworkState { UNKNOWN, OFF, DISCONNECTED, CONNECTED }

internal enum class ModuleState { CHECKING, DISABLED, IDLE, WAITING, PARTIAL, UNSUPPORTED, READY }

internal data class DashboardState(
    val options: ModuleOptions,
    val reports: Map<Scope, HookStatus> = emptyMap(),
) {
    val readyCount get() = reports.values.count { it == HookStatus.READY }
    val status: ModuleState
        get() = when {
            !options.enabled -> ModuleState.DISABLED
            !options.tileActive && !options.gesturesActive && !options.ipActive -> ModuleState.IDLE
            reports.size != Scope.entries.size -> ModuleState.CHECKING
            readyCount == Scope.entries.size -> ModuleState.READY
            reports.values.all { it == HookStatus.NO_REPLY } -> ModuleState.WAITING
            reports.values.none { it == HookStatus.READY || it == HookStatus.PARTIAL } -> ModuleState.UNSUPPORTED
            else -> ModuleState.PARTIAL
        }
}
