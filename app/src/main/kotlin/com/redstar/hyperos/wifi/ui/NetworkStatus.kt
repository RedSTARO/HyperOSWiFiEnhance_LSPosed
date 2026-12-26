package com.redstar.hyperos.wifi.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect

/** Observe Wi-Fi independently of the default route (which can be a VPN). No SSID access. */
@Composable
internal fun rememberNetworkState(): NetworkState {
    val context = LocalContext.current.applicationContext
    var state by remember { mutableStateOf(NetworkState.UNKNOWN) }
    LifecycleStartEffect(context) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val wifi = context.getSystemService(WifiManager::class.java)
        val connected = mutableSetOf<Network>()
        var active = true
        fun update() {
            if (!active) return
            state = when {
                connected.isNotEmpty() -> NetworkState.CONNECTED
                else -> when (runCatching { wifi?.isWifiEnabled }.getOrNull()) {
                    true -> NetworkState.DISCONNECTED
                    false -> NetworkState.OFF
                    null -> NetworkState.UNKNOWN
                }
            }
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                connected.add(network)
                update()
            }
            override fun onLost(network: Network) {
                connected.remove(network)
                update()
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = update()
        }
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        val registered = runCatching {
            checkNotNull(manager).registerNetworkCallback(request, callback, Handler(Looper.getMainLooper()))
        }.isSuccess
        val listening = runCatching {
            ContextCompat.registerReceiver(
                context, receiver, IntentFilter(WifiManager.WIFI_STATE_CHANGED_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }.isSuccess
        if (registered) update() else state = NetworkState.UNKNOWN
        onStopOrDispose {
            active = false
            if (registered) manager?.unregisterNetworkCallback(callback)
            if (listening) context.unregisterReceiver(receiver)
        }
    }
    return state
}
