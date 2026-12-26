package com.redstar.hyperos.wifi.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.redstar.hyperos.wifi.R
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

internal val ModuleState.title: String
    get() = when (this) {
        ModuleState.CHECKING -> "正在检测"
        ModuleState.DISABLED -> "增强已关闭"
        ModuleState.IDLE -> "未开启功能"
        ModuleState.WAITING -> "等待模块加载"
        ModuleState.PARTIAL -> "部分加载"
        ModuleState.UNSUPPORTED -> "加载失败"
        ModuleState.READY -> "模块已激活"
    }

private val ModuleState.summary: String
    get() = when (this) {
        ModuleState.CHECKING -> "正在查询两个作用域"
        ModuleState.DISABLED -> "已保留各项设置"
        ModuleState.IDLE -> "请在下方选择增强选项"
        ModuleState.WAITING -> "查看 LSPosed 作用域和启用步骤"
        ModuleState.PARTIAL -> "查看作用域状态与处理建议"
        ModuleState.UNSUPPORTED -> "请检查系统版本与模块兼容性"
        ModuleState.READY -> "系统界面和设置均已加载"
    }

@Composable
internal fun StatusCard(status: ModuleState, onClick: () -> Unit) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val tones = when (status) {
        ModuleState.IDLE, ModuleState.DISABLED -> Color(0xFF485467) to Color(0xFF637289)
        ModuleState.PARTIAL, ModuleState.WAITING -> Color(0xFF8B470A) to Color(0xFFC7771B)
        ModuleState.UNSUPPORTED -> Color(0xFFA93037) to Color(0xFFDA5752)
        else -> if (dark) Color(0xFF144CB9) to Color(0xFF157CE7) else Color(0xFF1052CE) to Color(0xFF188BF8)
    }
    val start by animateColorAsState(tones.first, tween(220))
    val end by animateColorAsState(tones.second, tween(220))
    val showMark = LocalDensity.current.fontScale < 1.5f
    Card(
        modifier = Modifier.fillMaxWidth().semantics { role = Role.Button },
        colors = CardDefaults.defaultColors(color = start, contentColor = Color.White),
        pressFeedbackType = PressFeedbackType.Sink,
        onClick = onClick,
    ) {
        Box(
            Modifier.fillMaxWidth().heightIn(min = 112.dp)
                .background(Brush.linearGradient(listOf(start, end))),
            contentAlignment = Alignment.CenterStart,
        ) {
            // Concentric signal rings follow the mark, cropped by the card's own squircle.
            if (showMark) {
                Canvas(Modifier.matchParentSize()) {
                    val origin = Offset(size.width - 60.dp.toPx(), size.height / 2)
                    for (radius in listOf(46, 66, 89, 115)) {
                        drawCircle(Color.White.copy(alpha = 0.09f), radius.dp.toPx(), origin, style = Stroke(1.dp.toPx()))
                    }
                }
                Box(Modifier.align(Alignment.CenterEnd).size(120.dp, 96.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        painterResource(R.drawable.ic_launcher_foreground), null,
                        Modifier.fillMaxSize().graphicsLayer { scaleX = 1.24f; scaleY = 1.24f },
                        tint = Color.White.copy(alpha = 0.93f),
                    )
                }
            }
            Column(
                modifier = Modifier.padding(start = 20.dp, end = if (showMark) 104.dp else 20.dp, top = 20.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(status.title, style = MiuixTheme.textStyles.title2, fontWeight = FontWeight.SemiBold)
                    Icon(MiuixIcons.Basic.ArrowRight, null, Modifier.size(9.dp, 14.dp), tint = Color.White)
                }
                Text(status.summary, style = MiuixTheme.textStyles.body2)
            }
        }
    }
}
