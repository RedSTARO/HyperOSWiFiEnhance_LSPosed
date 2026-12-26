package com.redstar.hyperos.wifi.ui

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.redstar.hyperos.wifi.HookStatus
import com.redstar.hyperos.wifi.ModuleConfig
import com.redstar.hyperos.wifi.ModuleOptions
import com.redstar.hyperos.wifi.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

internal class DashboardViewModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    var appearance by mutableStateOf(
        Appearance.entries.firstOrNull { it.name == prefs.getString("theme", null) } ?: Appearance.SYSTEM,
    )
        private set
    var dashboard by mutableStateOf(DashboardState(ModuleConfig.local(app)))
        private set
    var refreshing by mutableStateOf(false)
        private set
    var restarting by mutableStateOf<Scope?>(null)
        private set

    private var refreshJob: Job? = null
    private val events = Channel<String>(Channel.CONFLATED)
    val messages = events.receiveAsFlow()

    fun selectAppearance(value: Appearance) {
        prefs.edit().putString("theme", value.name).apply()
        appearance = value
    }

    fun changeOptions(value: ModuleOptions) {
        ModuleConfig.save(app, value)
        dashboard = dashboard.copy(options = value)
        refresh()
    }

    fun resume() {
        dashboard = dashboard.copy(options = ModuleConfig.local(app))
        appearance = Appearance.entries.firstOrNull { it.name == prefs.getString("theme", null) } ?: Appearance.SYSTEM
        refresh()
    }

    fun refresh(manual: Boolean = false) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            refreshing = manual
            val reports = coroutineScope {
                Scope.entries.map { async { it to probe(it) } }.awaitAll().toMap()
            }
            dashboard = dashboard.copy(reports = reports)
            if (manual) {
                delay(350)
                events.trySend("已刷新，${dashboard.readyCount} 个作用域已加载")
            }
            refreshing = false
        }
    }

    // A package-scoped ordered broadcast only reaches a running hook. It never starts
    // Settings, requires no root, and cannot make a previous process appear active.
    private suspend fun probe(scope: Scope): HookStatus = withTimeoutOrNull(1800L) {
        suspendCancellableCoroutine { continuation ->
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (continuation.isActive) continuation.resume(HookStatus.fromResult(resultCode))
                }
            }
            try {
                val intent = Intent(ModuleConfig.ACTION_REFRESH).setPackage(scope.packageName)
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY or Intent.FLAG_RECEIVER_FOREGROUND)
                app.sendOrderedBroadcast(intent, null, receiver, null, HookStatus.NO_REPLY.resultCode, null, null)
            } catch (_: SecurityException) {
                continuation.resume(HookStatus.NO_REPLY)
            }
        }
    } ?: HookStatus.NO_REPLY

    fun restart(scope: Scope) {
        if (restarting != null) return
        restarting = scope
        viewModelScope.launch {
            try {
                val message = withContext(Dispatchers.IO) { stopApp(scope) }
                events.trySend(message)
                delay(if (scope == Scope.SYSTEM_UI) 3500 else 600)
                refresh()
            } finally {
                restarting = null
            }
        }
    }

    // Only the two compiled-in app names are accepted. Never restart the framework.
    private fun stopApp(scope: Scope): String = try {
        val process = ProcessBuilder("su", "-c", "killall ${scope.packageName}")
            .redirectErrorStream(true)
            .redirectOutput(java.io.File("/dev/null"))
            .start()
        try {
            when {
                !process.waitFor(15, TimeUnit.SECONDS) -> "请求超时，请检查 Root 授权"
                process.exitValue() != 0 -> "操作未完成，请检查 Root 授权或应用是否运行"
                scope == Scope.SYSTEM_UI -> "系统界面正在重新启动"
                else -> "设置已关闭，重新打开 WLAN 设置即可加载"
            }
        } finally {
            process.destroy()
        }
    } catch (_: IOException) {
        "无法调用 su，请检查 Root 环境"
    } catch (_: SecurityException) {
        "未获得 Root 权限"
    }
}
