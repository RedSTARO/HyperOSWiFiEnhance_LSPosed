package com.redstar.settings

import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.lifecycle.compose.LifecycleResumeEffect
import top.yukonga.miuix.kmp.preference.SwitchPreference

@Composable
internal fun LauncherPreference() {
    val context = LocalContext.current
    var shown by remember(context) { mutableStateOf(Launcher.visible(context)) }
    LifecycleResumeEffect(context) {
        shown = Launcher.visible(context)
        onPauseOrDispose { }
    }
    fun change(value: Boolean) {
        try {
            Launcher.setVisible(context, value)
            shown = value
        } catch (_: RuntimeException) {
            Toast.makeText(context, "无法更改桌面图标，请稍后重试", Toast.LENGTH_SHORT).show()
        }
    }
    val title = "显示桌面图标"
    val summary = "隐藏后仍可从 RedSTAR 或 LSPosed 打开"
    SwitchPreference(title = title, summary = summary, checked = shown, onCheckedChange = ::change,
        modifier = Modifier.clearAndSetSemantics {
            role = Role.Switch
            contentDescription = "$title，$summary"
            toggleableState = ToggleableState(shown)
            onClick { change(!shown); true }
        })
}
