package com.redstar.hyperos.wifi

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle

/**
 * Shared state between the module UI and the hooked SystemUI / Settings processes.
 *
 * State travels through [ModuleContentProvider] (our own app, no caller identity checks)
 * because the platform Settings provider rejects the calling identity from SystemUI.
 */
object ModuleConfig {
    /** Broadcast sent by the UI so hooked processes re-read the enabled flag. */
    const val ACTION_REFRESH = "com.redstar.hyperos.wifi.ACTION_REFRESH"

    private val providerUri = Uri.parse("content://${ModuleContentProvider.AUTHORITY}")

    private fun call(context: Context, method: String, value: Int? = null): Int? =
        runCatching {
            val extras = Bundle().apply { value?.let { putInt("value", it) } }
            context.contentResolver.call(providerUri, method, null, extras)?.getInt("value")
        }.getOrNull()

    fun isEnabled(context: Context): Boolean = (call(context, "get_enabled") ?: 1) == 1

    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        val result = call(context, "set_enabled", if (enabled) 1 else 0)
        return result != null && ((result == 1) == enabled)
    }

    fun isHookActive(context: Context): Boolean = (call(context, "get_hook_active") ?: 0) == 1

    fun markHookActive(context: Context) {
        call(context, "set_hook_active")
    }

    fun notifyRefresh(context: Context) {
        context.sendBroadcast(Intent(ACTION_REFRESH))
    }
}