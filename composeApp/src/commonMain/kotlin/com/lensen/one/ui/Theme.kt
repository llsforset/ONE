package com.lensen.one.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import kotlin.math.abs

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
    // 未结算的转账日条、它的徽章，以及总览里的「未结算」（紫）
    val billUnsettled: Color,
    // 未还款的还款日条、它的徽章，以及总览里的「未还款」（红）。和未结算用两种颜色，一眼分得清是哪种没完成
    val billUnpaid: Color,
    // 已结算的转账日条、已还款的还款日条，以及这两个徽章（绿）
    val billSettled: Color,
    // 「账单」标签、总览里的转账数字；成员端拿不到状态，转账日条也是这个中性灰蓝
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
    // 日历事件条透明度：深色底上可以更透；浅色底要保证白字可读
    val eventBarAlpha: Float,
    // 日历头部「账目总览」四个字的渐变（紫 → 粉 → 琥珀），和旁边青色的「今天」区分开
    val overviewEntry: List<Color>,
    // 「我」页上分组卡片的底色、设置页里预览框的底色：比页面底色高一点，和主题色同一个色系
    val settingCard: Color,
)

private val LightOneColors = OneColors(
    billUnsettled = Color(0xFF673AB7),
    billUnpaid = Color(0xFFE53935),
    billSettled = Color(0xFF43A047),
    billTransfer = Color(0xFF546E7A),
    todo = Color(0xFF8E24AA),
    eventText = Color(0xFF1C1B1F),
    todoFabContainer = Color(0xFFEFE4F7),
    todoFabContent = Color(0xFF8E24AA),
    billFabContainer = Color(0xFFD9F2E8),
    billFabContent = Color(0xFF1B7A5E),
    eventBarAlpha = 0.84f,
    overviewEntry = listOf(Color(0xFF8E24AA), Color(0xFFD81B60), Color(0xFFE65100)),
    settingCard = Color(0xFFF2F7F6),
)

private val DarkOneColors = OneColors(
    billUnsettled = Color(0xFF9575CD),
    billUnpaid = Color(0xFFEF5350),
    billSettled = Color(0xFF66BB6A),
    billTransfer = Color(0xFF90A4AE),
    todo = Color(0xFFCE93D8),
    eventText = Color(0xFFE3E2E6),
    todoFabContainer = Color(0xFF3C2A46),
    todoFabContent = Color(0xFFCE93D8),
    billFabContainer = Color(0xFF1F3D33),
    billFabContent = Color(0xFF7ADBC8),
    eventBarAlpha = 0.62f,
    overviewEntry = listOf(Color(0xFFCE93D8), Color(0xFFF48FB1), Color(0xFFFFB74D)),
    settingCard = Color(0xFF26262B),
)

/** 主题模式（存在本机偏好里）：跟随系统 / 始终浅色 / 始终深色 */
object ThemeMode {
    const val SYSTEM = "SYSTEM"
    const val LIGHT = "LIGHT"
    const val DARK = "DARK"
}

val LocalOneColors = staticCompositionLocalOf { LightOneColors }

/** 系统自己的 Density（不含 App 内调的字体大小）：聊天界面单独换字体大小时，要在它上面重新乘 */
val LocalSystemDensity = staticCompositionLocalOf { Density(1f, 1f) }

/** 语义色快捷访问 */
object OnePalette {
    val colors: OneColors
        @Composable get() = LocalOneColors.current
}

/**
 * 字体大小的几档（设置里调，只存在本机）。乘在系统字体缩放上：标准 = 和没调过一样，
 * 往两边各两档。以 sp 定的尺寸（文字）跟着变，以 dp 定的（间距、控件高度）不变
 */
object FontScale {
    val STEPS = listOf(0.85f, 0.92f, 1f, 1.12f, 1.25f)
    val LABELS = listOf("小", "较小", "标准", "较大", "大")
    const val DEFAULT = 1f

    fun indexOf(scale: Float): Int = STEPS.indexOfFirst { abs(it - scale) < 0.001f }.coerceAtLeast(0)

    fun labelOf(scale: Float): String = LABELS[indexOf(scale)]
}

/**
 * 深浅色主题：全部组件配色随主题适配。
 * fontScale 是应用内调的字体大小（见 [FontScale]），通过覆盖 Density 生效，整个 App 的文字一起变
 */
@Composable
fun OneTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    fontScale: Float = FontScale.DEFAULT,
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkColors else LightColors
    val oneColors = if (darkTheme) DarkOneColors else LightOneColors
    val system = LocalDensity.current
    val scaled = Density(system.density, system.fontScale * fontScale)
    CompositionLocalProvider(
        LocalOneColors provides oneColors,
        LocalDensity provides scaled,
        LocalSystemDensity provides system,
    ) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}

/**
 * 聊天界面单独的字体大小：乘在系统字体缩放上，把全局那一档换掉（没单独设过时调用方传的就是全局的值）。
 * 包在哪，哪里的文字就按这个大小显示
 */
@Composable
fun ChatFontScale(scale: Float, content: @Composable () -> Unit) {
    val base = LocalSystemDensity.current
    CompositionLocalProvider(LocalDensity provides Density(base.density, base.fontScale * scale), content = content)
}
