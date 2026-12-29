package com.redstar.hyperos.wifi.hook

/** The tile targets the current network; a list row must still match it at tap time. */
internal enum class DisconnectResult { NOT_CONNECTED, PAUSED, DISCONNECTED, FAILED }

internal fun disconnectCurrentNetwork(
    rowNetworkId: Int?,
    keepDisconnected: Boolean,
    currentId: () -> Int,
    disableNetwork: (Int) -> Boolean,
    disconnect: () -> Boolean,
): DisconnectResult {
    val id = currentId()
    if (id < 0 || (rowNetworkId != null && rowNetworkId != id)) return DisconnectResult.NOT_CONNECTED

    // On HyperOS, disableNetwork removes this ID from selection AND disconnects it.
    // A stock connect from either host enables selection again, leaving allowAutojoin
    // untouched. Never follow success with a global disconnect (it could hit another AP).
    if (keepDisconnected) {
        if (disableNetwork(id)) return DisconnectResult.PAUSED
        if (currentId() != id) return DisconnectResult.FAILED
    }
    return if (disconnect()) DisconnectResult.DISCONNECTED else DisconnectResult.FAILED
}

// WifiConfiguration.NetworkSelectionStatus.DISABLED_BY_WIFI_MANAGER on HyperOS 4.
private const val DISABLED_BY_WIFI_MANAGER = 7

/** New profiles can also start out disabled by the manager before their first connection. */
internal fun manualDisconnectHint(
    disableReason: Int,
    hasEverConnected: Boolean,
    autoJoinEnabled: Boolean,
): String? = when {
    disableReason != DISABLED_BY_WIFI_MANAGER || !hasEverConnected -> null
    !autoJoinEnabled -> "已手动断开"
    else -> "已手动断开，自动连接暂停至下次手动连接"
}
