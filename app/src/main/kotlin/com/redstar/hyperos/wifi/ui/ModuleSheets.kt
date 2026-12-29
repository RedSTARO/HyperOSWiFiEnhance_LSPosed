package com.redstar.hyperos.wifi.ui

import android.content.ClipData
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.redstar.hyperos.wifi.BuildConfig
import com.redstar.hyperos.wifi.HookStatus
import com.redstar.hyperos.wifi.R
import com.redstar.hyperos.wifi.Scope
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.Close
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowBottomSheet
import top.yukonga.miuix.kmp.window.WindowDialog

internal enum class Panel(val title: String) { GUIDE("使用说明"), STATUS("模块状态"), ABOUT("关于模块") }

@Composable
internal fun ModuleSheets(
    panel: Panel?,
    state: DashboardState,
    onDismiss: () -> Unit,
    onOpenWifi: () -> Unit,
    onOpenProject: (String) -> Unit,
) {
    Panel.entries.forEach { page ->
        WindowBottomSheet(
            show = panel == page,
            title = page.title,
            backgroundColor = MiuixTheme.colorScheme.surface,
            onDismissRequest = onDismiss,
            endAction = {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(MiuixIcons.Basic.Close, "关闭${page.title}", Modifier.size(22.dp))
                }
            },
        ) {
            Column(
                modifier = Modifier.navigationBarsPadding().verticalScroll(rememberScrollState())
                    .fillMaxWidth().padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (page) {
                    Panel.GUIDE -> Guide(onOpenWifi)
                    Panel.STATUS -> ScopeDetails(state, onOpenWifi)
                    Panel.ABOUT -> About(state, onOpenProject)
                }
            }
        }
    }
}

@Composable
private fun Guide(onOpenWifi: () -> Unit) {
    Explanation("只断开当前网络", "连接 Wi-Fi 后点控制中心的 WLAN 磁贴，或点面板里已连接的网络。长按磁贴仍会展开面板，要彻底关闭 WLAN，请用面板里的开关。")
    Explanation("长按分享密码", "在「设置 → WLAN」中，单击已连接的网络会断开连接。长按约半秒，轻振后会弹出系统分享二维码或登录页，松手不会断开。")
    Explanation("暂停自动连接", stringResource(R.string.pause_guide))
    Explanation("查看 IP 地址", "点网络右侧的箭头查看网络详情。开启分行显示后，IPv4 排在前面，每个 IPv6 地址单独一行。")
    PrimaryAction("打开 WLAN 设置", onOpenWifi)
}

@Composable
private fun ScopeDetails(state: DashboardState, onOpenWifi: () -> Unit) {
    Card {
        Scope.entries.forEach { target ->
            BasicComponent(
                title = target.label,
                summary = target.packageName,
                endActions = { ValueLabel(state.reports[target].label) },
            )
        }
    }
    Explanation(state.status.title, when (state.status) {
        ModuleState.READY -> "系统界面和设置均已响应。你可以在首页分别调整控制中心、WLAN 列表和网络详情的行为。"
        ModuleState.CHECKING -> "正在查询系统界面和设置的加载情况。"
        ModuleState.DISABLED -> "总开关已关闭。即使进程已经加载模块，也会保留系统原来的操作方式。"
        ModuleState.IDLE -> "总开关已开启，但尚未选择任何增强功能。"
        ModuleState.PARTIAL, ModuleState.WAITING, ModuleState.UNSUPPORTED -> statusAdvice(state)
    })
    Explanation("首次安装或更新", "在 LSPosed 中启用本模块并确认上述两个作用域，再从首页分别重启系统界面和设置。重新打开 WLAN 设置，返回此处即可检查加载情况。")
    PrimaryAction("打开 WLAN 设置", onOpenWifi)
}

private fun statusAdvice(state: DashboardState): String = buildList {
    if (state.reports[Scope.SYSTEM_UI] == HookStatus.NO_REPLY) {
        add("系统界面未响应。请确认 LSPosed 中已勾选系统界面，并重启该应用进程。")
    }
    if (state.reports[Scope.SETTINGS] == HookStatus.NO_REPLY) {
        add("设置应用可能未运行。请先打开 WLAN 设置，再返回模块刷新。")
    }
    if (state.reports.values.any { it == HookStatus.PARTIAL || it == HookStatus.UNSUPPORTED }) {
        add("部分功能未能加载，系统版本可能不兼容。可在「关于模块」中复制诊断信息并反馈。")
    }
}.joinToString("\n")

@Composable
private fun About(state: DashboardState, onOpenProject: (String) -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    val version = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    val device = "${Build.MANUFACTURER} ${Build.MODEL}"
    val android = "Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}"
    val diagnostics = buildString {
        appendLine("WiFi 交互增强 $version")
        appendLine("$device · $android")
        appendLine(Build.DISPLAY)
        appendLine("模块：${state.status.title}")
        Scope.entries.forEach { appendLine("${it.label}：${state.reports[it].label}") }
    }
    Card {
        BasicComponent(title = "WiFi 交互增强", summary = "$version · RedSTARO")
        BasicComponent(title = device, summary = "$android\n${Build.DISPLAY}")
    }
    Card {
        ArrowPreference(title = "项目主页", endActions = { ValueLabel("GitHub") }, onClick = { onOpenProject("") })
        ArrowPreference(title = "版本更新", onClick = { onOpenProject("/releases") })
        ArrowPreference(title = "反馈问题", onClick = { onOpenProject("/issues") })
        ArrowPreference(title = "开源许可", endActions = { ValueLabel("MIT") }, onClick = { onOpenProject("/blob/main/LICENSE") })
    }
    Text("诊断信息只含设备型号、系统和模块版本、加载状态，不含网络名称或密码。", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    PrimaryAction(if (copied) "已复制诊断信息" else "复制诊断信息", onClick = {
        scope.launch {
            clipboard.setClipEntry(ClipData.newPlainText("诊断信息", diagnostics).toClipEntry())
            copied = true
        }
    })
}

@Composable
private fun Explanation(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, modifier = Modifier.semantics { heading() }, fontWeight = FontWeight.Medium)
        Text(body, style = MiuixTheme.textStyles.body2, lineHeight = 22.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@Composable
private fun PrimaryAction(title: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(
        text = title,
        modifier = modifier.fillMaxWidth(),
        minHeight = 48.dp,
        colors = ButtonDefaults.textButtonColorsPrimary(color = androidx.compose.ui.graphics.Color(0xFF1260DB)),
        onClick = onClick,
    )
}

@Composable
internal fun RestartDialog(show: Boolean, target: Scope, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    WindowDialog(
        show = show,
        title = "重启${target.label}？",
        summary = when (target) {
            Scope.SYSTEM_UI -> "状态栏和控制中心会短暂消失，随后自动恢复。此操作需要 Root 权限，不会重启手机。"
            Scope.SETTINGS -> "将关闭设置应用，未保存的更改可能丢失。下次打开设置时将重新加载模块。此操作需要 Root 权限。"
        },
        onDismissRequest = onDismiss,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton("取消", onDismiss, Modifier.weight(1f), minHeight = 48.dp)
            PrimaryAction("重启", onConfirm, Modifier.weight(1f))
        }
    }
}
