package com.redstar.hyperos.wifi.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.redstar.hyperos.wifi.BuildConfig
import com.redstar.hyperos.wifi.HookStatus
import com.redstar.hyperos.wifi.ModuleOptions
import com.redstar.hyperos.wifi.R
import com.redstar.hyperos.wifi.Scope
import com.redstar.settings.LauncherPreference
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Composable
internal fun Dashboard(
    state: DashboardState,
    network: NetworkState,
    appearance: Appearance,
    refreshing: Boolean,
    restarting: Scope?,
    messages: SnackbarHostState,
    onRefresh: () -> Unit,
    onOptions: (ModuleOptions) -> Unit,
    onAppearance: (Appearance) -> Unit,
    onShow: (Panel) -> Unit,
    onOpenWifi: () -> Unit,
    onRestart: (Scope) -> Unit,
) {
    val bar = MiuixScrollBehavior()
    val window = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val compact = with(density) { window.height.toDp() < 480.dp || fontScale > 1.5f }
    val wide = with(density) { window.width.toDp() >= 720.dp && fontScale < 1.3f }
    val actions = @Composable {
        val angle by animateFloatAsState(if (refreshing) 360f else 0f, tween(if (refreshing) 350 else 0))
        IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp), enabled = !refreshing) {
            Icon(painterResource(R.drawable.ic_refresh), "刷新模块状态", Modifier.size(24.dp).rotate(angle))
        }
        IconButton(onClick = { onShow(Panel.GUIDE) }, modifier = Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_guide), "使用说明", Modifier.size(24.dp))
        }
    }
    Scaffold(
        topBar = {
            val title = stringResource(R.string.app_name)
            if (compact) {
                SmallTopAppBar(title = title, scrollBehavior = bar, actions = { actions() })
            } else {
                TopAppBar(title = title, scrollBehavior = bar, actions = { actions() })
            }
        },
        snackbarHost = { SnackbarHost(messages) },
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().overScrollVertical()
                .nestedScroll(bar.nestedScrollConnection).consumeWindowInsets(insets),
            contentPadding = insets,
            horizontalAlignment = Alignment.CenterHorizontally,
            overscrollEffect = null,
        ) {
            item {
                val section = Modifier.widthIn(max = if (wide) 1024.dp else 600.dp).fillMaxWidth()
                    .padding(horizontal = if (wide) 24.dp else 12.dp).padding(top = 8.dp, bottom = 24.dp)
                val controls = @Composable {
                    StatusCard(state) { onShow(Panel.STATUS) }
                    Spacer(Modifier.height(12.dp))
                    Card {
                        SettingSwitch("启用手势增强", checked = state.options.enabled) {
                            onOptions(state.options.copy(enabled = it))
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                        ArrowPreference(
                            title = "WLAN 设置",
                            endActions = { ValueLabel(network.label) },
                            onClick = onOpenWifi,
                        )
                    }
                }
                val management = @Composable {
                    SectionTitle("作用域管理")
                    Card {
                        Scope.entries.forEach { scope ->
                            ArrowPreference(
                                title = "重启${scope.label}",
                                endActions = {
                                    ValueLabel(if (restarting == scope) "处理中…" else state.reports[scope].label)
                                },
                                enabled = restarting == null,
                                onClick = { onRestart(scope) },
                            )
                        }
                    }
                    SectionTitle("更多")
                    Card {
                        WindowDropdownPreference(
                            title = "外观",
                            items = listOf("跟随系统", "浅色", "深色"),
                            selectedIndex = appearance.ordinal,
                            onSelectedIndexChange = { onAppearance(Appearance.entries[it]) },
                        )
                        LauncherPreference()
                        ArrowPreference(
                            title = "关于模块",
                            endActions = { ValueLabel("v${BuildConfig.VERSION_NAME}") },
                            onClick = { onShow(Panel.ABOUT) },
                        )
                    }
                }
                if (wide) {
                    Row(section, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Column(Modifier.weight(1f)) { controls(); management() }
                        Column(Modifier.weight(1f)) { FeatureGroup(state.options, onOptions, true) }
                    }
                } else {
                    Column(section) {
                        controls()
                        FeatureGroup(state.options, onOptions, false)
                        management()
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureGroup(options: ModuleOptions, onOptions: (ModuleOptions) -> Unit, wide: Boolean) {
    SectionTitle("增强选项", wide)
    Card {
        SettingSwitch(
            title = "控制中心单击断开",
            summary = "只断开当前网络，不关闭 WLAN",
            icon = R.drawable.ic_control_center,
            color = Color(0xFF246FEE),
            checked = options.controlCenter,
            enabled = options.enabled,
        ) { onOptions(options.copy(controlCenter = it)) }
        SettingSwitch(
            title = "WLAN 列表手势",
            summary = "单击断开，长按分享密码",
            icon = R.drawable.ic_gesture,
            color = Color(0xFF009D83),
            checked = options.settingsGestures,
            enabled = options.enabled,
        ) { onOptions(options.copy(settingsGestures = it)) }
        SettingSwitch(
            title = "断开后不自动重连",
            summary = if (options.controlCenter || options.settingsGestures) stringResource(R.string.pause_summary) else "需先开启上方任一断开手势",
            icon = R.drawable.ic_reconnect,
            color = Color(0xFFCB6418),
            checked = options.keepDisconnected,
            enabled = options.tileActive || options.gesturesActive,
        ) { onOptions(options.copy(keepDisconnected = it)) }
        SettingSwitch(
            title = "IP 地址分行显示",
            summary = "IPv4 在前，IPv6 逐行排列",
            icon = R.drawable.ic_addresses,
            color = Color(0xFF8160E8),
            checked = options.multilineIp,
            enabled = options.enabled,
        ) { onOptions(options.copy(multilineIp = it)) }
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    checked: Boolean,
    enabled: Boolean = true,
    summary: String? = null,
    @DrawableRes icon: Int? = null,
    color: Color = Color.Unspecified,
    onChange: (Boolean) -> Unit,
) {
    // Expose the full row as a single named, checked switch rather than two focus stops.
    SwitchPreference(
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = listOfNotNull(title, summary).joinToString("，")
            role = Role.Switch
            toggleableState = ToggleableState(checked)
            if (enabled) onClick { onChange(!checked); true } else disabled()
        },
        title = title,
        summary = summary,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        checked = checked,
        onCheckedChange = onChange,
        enabled = enabled,
        startAction = if (icon == null || LocalDensity.current.fontScale >= 1.5f) null else {
            {
                Box(
                    Modifier.padding(end = 4.dp).size(32.dp)
                        .background(color.copy(alpha = if (enabled) 1f else 0.4f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(icon), null, Modifier.size(21.dp), Color.White)
                }
            }
        },
    )
}

@Composable
private fun SectionTitle(title: String, first: Boolean = false) {
    SmallTitle(
        text = title,
        modifier = Modifier.semantics { heading() },
        insideMargin = PaddingValues(start = 16.dp, top = if (first) 0.dp else 20.dp, bottom = 8.dp),
    )
}

@Composable
internal fun ValueLabel(text: String) {
    Text(text, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, style = MiuixTheme.textStyles.body1)
}

internal val NetworkState.label: String
    get() = when (this) {
        NetworkState.UNKNOWN -> "状态未知"
        NetworkState.OFF -> "已关闭"
        NetworkState.DISCONNECTED -> "未连接"
        NetworkState.CONNECTED -> "已连接"
    }

internal val Scope.label: String get() = if (this == Scope.SYSTEM_UI) "系统界面" else "设置"

internal val HookStatus?.label: String
    get() = when (this) {
        HookStatus.READY -> "已加载"
        HookStatus.PARTIAL -> "部分加载"
        HookStatus.UNSUPPORTED -> "加载失败"
        HookStatus.NO_REPLY -> "未响应"
        null -> "检测中…"
    }
