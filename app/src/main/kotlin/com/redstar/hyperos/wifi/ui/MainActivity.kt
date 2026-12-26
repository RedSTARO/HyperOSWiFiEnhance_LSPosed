package com.redstar.hyperos.wifi.ui

import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.redstar.hyperos.wifi.ModuleConfig
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * Module control UI built with the Miuix (MIUIx Compose) component library,
 * following the HyperOS design language.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val activity = this
        setContent {
            val controller = remember { ThemeController(ColorSchemeMode.System) }
            var enabled by remember { mutableStateOf(ModuleConfig.isEnabled(this)) }
            var hookActive by remember { mutableStateOf(ModuleConfig.isHookActive(this)) }
            var refreshTick by remember { mutableIntStateOf(0) }

            val wifi = remember(refreshTick) { getSystemService(WifiManager::class.java) }
            val wifiEnabled = remember(refreshTick) { runCatching { wifi?.isWifiEnabled }.getOrNull() }
            val ssid = remember(refreshTick) {
                val info = runCatching { wifi?.connectionInfo }.getOrNull()
                info?.ssid?.trim('"').orEmpty()
            }

            MiuixTheme(controller = controller) {
                Scaffold(topBar = { TopAppBar(title = "WiFi 交互增强") }) { contentPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(contentPadding)
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Card {
                            SwitchPreference(
                                checked = enabled,
                                onCheckedChange = { value ->
                                    enabled = value
                                    ModuleConfig.setEnabled(activity, value)
                                    ModuleConfig.notifyRefresh(activity)
                                    hookActive = ModuleConfig.isHookActive(activity)
                                },
                                title = "启用手势增强",
                                summary = "单击已连接的 WiFi 断开（保持断开，直到手动点击重连）；长按分享密码；详情页 IP 按 IPv4/IPv6 分行显示",
                            )
                        }

                        SmallTitle(text = "状态")
                        Card {
                            Text(text = "Hook 注入：${if (hookActive) "是" else "否"}")
                            Text(text = "WiFi：${if (wifiEnabled == true) "开启" else "关闭"}；当前网络：${ssid.ifEmpty { "无" }}")
                            Text(text = "作用域：com.android.systemui、com.android.settings")
                            Text(text = "设备：${Build.MANUFACTURER} ${Build.MODEL}  ${Build.DISPLAY}")
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    runCatching {
                                        Runtime.getRuntime()
                                            .exec(arrayOf("su", "-c", "killall com.android.systemui"))
                                            .waitFor()
                                    }
                                    hookActive = ModuleConfig.isHookActive(activity)
                                },
                            ) {
                                Text(text = "重启 SystemUI")
                            }
                            Button(
                                onClick = {
                                    runCatching {
                                        Runtime.getRuntime()
                                            .exec(arrayOf("su", "-c", "killall com.android.settings"))
                                            .waitFor()
                                    }
                                    hookActive = ModuleConfig.isHookActive(activity)
                                },
                            ) {
                                Text(text = "重启设置")
                            }
                            Button(
                                onClick = {
                                    refreshTick++
                                    hookActive = ModuleConfig.isHookActive(activity)
                                    enabled = ModuleConfig.isEnabled(activity)
                                },
                            ) {
                                Text(text = "刷新")
                            }
                        }
                    }
                }
            }
        }
    }
}