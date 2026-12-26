package com.redstar.hyperos.wifi

import android.content.Context
import android.net.Uri

/** Only the module app writes preferences. Hosts read them through the provider. */
object ModuleConfig {
    const val ACTION_REFRESH = "com.redstar.hyperos.wifi.ACTION_REFRESH"
    const val REFRESH_PERMISSION = "com.redstar.hyperos.wifi.permission.REFRESH"
    private const val PREFS = "module_config"
    private const val OPTIONS = "options"
    private val providerUri = Uri.parse("content://${ModuleContentProvider.AUTHORITY}")

    fun local(context: Context): ModuleOptions {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // 1.0.0 only stored an integer master switch.
        val flags = prefs.getInt(OPTIONS, -1)
        return if (flags == -1) ModuleOptions(enabled = prefs.getInt("enabled", 1) == 1)
        else ModuleOptions.decode(flags)
    }

    fun save(context: Context, options: ModuleOptions) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putInt(OPTIONS, options.encode()).apply()
    }

    fun readFromHost(context: Context): ModuleOptions? = runCatching {
        val result = context.contentResolver.call(providerUri, "get_options", null, null)
        result?.getInt("value", -1)?.takeIf { it >= 0 }?.let(ModuleOptions::decode)
    }.getOrNull()
}
