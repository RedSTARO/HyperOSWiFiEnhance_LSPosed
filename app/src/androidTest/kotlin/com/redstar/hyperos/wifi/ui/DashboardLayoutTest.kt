package com.redstar.hyperos.wifi.ui

import androidx.compose.runtime.remember
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.redstar.hyperos.wifi.HookStatus
import com.redstar.hyperos.wifi.ModuleOptions
import com.redstar.hyperos.wifi.Scope
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/** Render only module UI. Do not change the phone's display, network, or saved preferences. */
@OptIn(ExperimentalTestApi::class)
class DashboardLayoutTest {
    @get:Rule val compose = createComposeRule()

    private fun showDashboard(size: DpSize, scale: Float, dark: Boolean = false) {
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(size) then DeviceConfigurationOverride.FontScale(scale),
            ) {
                MiuixTheme(colors = if (dark) darkColorScheme() else lightColorScheme()) {
                    Dashboard(
                        state = DashboardState(ModuleOptions(), Scope.entries.associateWith { HookStatus.READY }),
                        network = NetworkState.CONNECTED,
                        appearance = Appearance.SYSTEM,
                        refreshing = false,
                        restarting = null,
                        messages = remember { SnackbarHostState() },
                        onRefresh = {}, onOptions = {}, onAppearance = {}, onShow = { opened = it },
                        onOpenWifi = {}, onRestart = {},
                    )
                }
            }
        }
    }

    private var opened: Panel? = null

    @Test fun compactPhoneLargeTextCanReachAllControls() {
        showDashboard(DpSize(320.dp, 640.dp), 2f)
        compose.onNodeWithContentDescription("使用说明").assertIsDisplayed()
        compose.onNodeWithText("模块已激活").assertIsDisplayed()
        listOf("启用手势增强", "控制中心单击断开", "WLAN 列表手势", "断开后不自动重连", "IP 地址分行显示").forEach {
            compose.onNodeWithContentDescription(it, substring = true)
                .performScrollTo().assertIsDisplayed().assertIsEnabled().assertIsOn()
        }
        compose.onNodeWithText("关于模块").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(Panel.ABOUT, opened) }
    }

    @Test fun landscapeShowsSettingsBesideStatus() {
        showDashboard(DpSize(915.dp, 412.dp), 1f, dark = true)
        val title = compose.onNodeWithText("模块已激活").assertIsDisplayed().fetchSemanticsNode()
        val features = compose.onNodeWithText("增强选项").assertIsDisplayed().fetchSemanticsNode()
        check(features.boundsInRoot.left > title.boundsInRoot.right)
        compose.onNodeWithText("重启系统界面").performScrollTo().assertIsDisplayed()
    }

    @Test fun tabletKeepsControlsAndAboutReachable() {
        showDashboard(DpSize(840.dp, 1100.dp), 1f)
        compose.onNodeWithText("WLAN 设置").assertIsDisplayed()
        compose.onNodeWithContentDescription("IP 地址分行显示", substring = true).assertIsDisplayed()
        compose.onNodeWithText("关于模块").performScrollTo().assertIsDisplayed()
    }
}
