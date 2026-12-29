package com.redstar.hyperos.wifi

import android.content.Context
import android.content.Intent
import com.redstar.settings.ModuleProvider
import com.redstar.settings.SettingsPage

class SettingsProvider : ModuleProvider() {
    override fun settings(context: Context): SettingsPage {
        val options = ModuleConfig.local(context)
        fun save(updated: ModuleOptions) {
            ModuleConfig.save(context, updated)
            Scope.entries.forEach { target ->
                context.sendBroadcast(Intent(ModuleConfig.ACTION_REFRESH).setPackage(target.packageName)
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY or Intent.FLAG_RECEIVER_FOREGROUND))
            }
        }
        return SettingsPage(
            status = if (options.enabled) "手势增强已开启" else "增强已关闭",
            summary = "作用域：系统界面和设置",
            guide = "在 LSPosed 中选择系统界面和设置。首次启用后可在独立设置中检查加载状态。\n\n${context.getString(R.string.pause_guide)}",
        ) {
            toggle("enabled", "功能", "启用手势增强", options.enabled) { save(options.copy(enabled = it)) }
            toggle("controlCenter", "增强选项", "控制中心单击断开", options.controlCenter,
                "只断开当前网络，不关闭 WLAN", options.enabled) { save(options.copy(controlCenter = it)) }
            toggle("settingsGestures", "增强选项", "WLAN 列表手势", options.settingsGestures,
                "单击断开，长按分享密码", options.enabled) { save(options.copy(settingsGestures = it)) }
            toggle("keepDisconnected", "增强选项", "断开后不自动重连", options.keepDisconnected,
                if (options.controlCenter || options.settingsGestures) context.getString(R.string.pause_summary) else "需先开启上方任一断开手势",
                options.tileActive || options.gesturesActive) { save(options.copy(keepDisconnected = it)) }
            toggle("multilineIp", "增强选项", "IP 地址分行显示", options.multilineIp,
                "IPv4 在前，IPv6 逐行排列", options.enabled) { save(options.copy(multilineIp = it)) }
        }
    }
}
