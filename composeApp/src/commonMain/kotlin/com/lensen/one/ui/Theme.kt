package com.lensen.one.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF006A60),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFBDF0E5),
    onPrimaryContainer = Color(0xFF00201B),
    error = Color(0xFFB3261E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF52D7C6),
    onPrimary = Color(0xFF003731),
    primaryContainer = Color(0xFF005048),
    onPrimaryContainer = Color(0xFFBDF0E5),
    error = Color(0xFFCF6660),
    surface = Color(0xFF1B1B1F),
    background = Color(0xFF1B1B1F),
    onSurface = Color(0xFFE3E2E6),
    onSurfaceVariant = Color(0xFF9A9AA2),
    surfaceVariant = Color(0xFF3E3E44),
)

/** 业务语义色（账目/待办标记等），深浅色各自配比 */
data class OneColors(
    // 未结算的还款日条 / 未结算徽章（红；红色只用于还款）
    val billUnsettled: Color,
    // 已结算的还款日条 / 已结算徽章（绿）
    val billSettled: Color,
    // 转账日条与「账单」标签（中性灰蓝，不带结算状态）
    val billTransfer: Color,
    // 待办（紫）
    val todo: Color,
    // 事件条文字（同底色上保证对比度）
    val eventText: Color,
    // 记代办 FAB（紫容器 / 紫文字）
    val todoFabContainer: Color,
    val todoFabContent: Color,
    // 记账 FAB（绿容器 / 绿文字）
    val billFabContainer: Color,
    val billFabContent: Color,
    // 账目总览的两种强调色：转账（靛蓝）/ 应还款（琥珀）；已结算、未结算复用上面的绿 / 红
    val overviewTransfer: Color,
    val overviewRepay: Color,
    // 日历事件条透明度：深色底上可以更透；浅色底要保证白字可读
    val eventBarAlpha: Float,
)

private val LightOneColors = OneColors(
    billUnsettled = Color(0xFFE53935),
    billSettled = Color(0xFF43A047),
    billTransfer = Color(0xFF546E7A),
    todo = Color(0xFF8E24AA),
    eventText = Color(0xFF1C1B1F),
    todoFabContainer = Color(0xFFEFE4F7),
    todoFabContent = Color(0xFF8E24AA),
    billFabContainer = Color(0xFFD9F2E8),
    billFabContent = Color(0xFF1B7A5E),
    overviewTransfer = Color(0xFF3949AB),
    overviewRepay = Color(0xFFEF6C00),
    eventBarAlpha = 0.84f,
)

private val DarkOneColors = OneColors(
    billUnsettled = Color(0xFFEF5350),
    billSettled = Color(0xFF66BB6A),
    billTransfer = Color(0xFF90A4AE),
    todo = Color(0xFFCE93D8),
    eventText = Color(0xFFE3E2E6),
    todoFabContainer = Color(0xFF3C2A46),
    todoFabContent = Color(0xFFCE93D8),
    billFabContainer = Color(0xFF1F3D33),
    billFabContent = Color(0xFF7ADBC8),
    overviewTransfer = Color(0xFF9FA8DA),
    overviewRepay = Color(0xFFFFB74D),
    eventBarAlpha = 0.62f,
)

val LocalOneColors = staticCompositionLocalOf { LightOneColors }

/** 语义色快捷访问 */
object OnePalette {
    val colors: OneColors
        @Composable get() = LocalOneColors.current
}

/** 深浅色主题：全部组件配色随主题适配 */
@Composable
fun OneTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (darkTheme) DarkColors else LightColors
    val oneColors = if (darkTheme) DarkOneColors else LightOneColors
    CompositionLocalProvider(LocalOneColors provides oneColors) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}
