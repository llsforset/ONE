package com.lensen.one.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lensen.one.ui.ChatFontScale
import com.lensen.one.ui.FontScale
import com.lensen.one.ui.OnePalette
import com.lensen.one.ui.ThemeMode

/**
 * 「外观与字体」：外观（跟随系统 / 浅色 / 深色）、字体大小、聊天字体大小。都只存在本机。
 * 聊天字体没单独设过时跟着全局；设了就按它自己的，优先于全局
 */
@Composable
fun DisplaySettingsScreen(
    themeMode: String,
    /** 全局的字体大小：见 FontScale */
    fontScale: Float,
    /** 聊天界面单独的字体大小；null = 跟随全局 */
    chatFontScale: Float?,
    onClose: () -> Unit,
    onThemeChanged: (String) -> Unit,
    onFontScaleChanged: (Float) -> Unit,
    onChatFontScaleChanged: (Float?) -> Unit,
    /** 报销视图：预览里不出现账目（日历那一张换成报销单的样子） */
    simpleView: Boolean = false,
) {
    SettingPage("外观与字体", onClose) {
        SettingsSection("外观")
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "跟随系统" to ThemeMode.SYSTEM,
                    "浅色" to ThemeMode.LIGHT,
                    "深色" to ThemeMode.DARK,
                ).forEach { (label, mode) ->
                    FilterChip(
                        selected = themeMode == mode,
                        onClick = { onThemeChanged(mode) },
                        label = { Text(label) },
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            SettingHint("「跟随系统」时和手机系统的深浅色保持一致")
        }

        SettingsSection("字体大小")
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            // 标准两边各两档
            FontScaleStepper(FontScale.indexOf(fontScale), FontScale.labelOf(fontScale)) {
                onFontScaleChanged(FontScale.STEPS[it])
            }
            Spacer(Modifier.height(10.dp))
            FontPreview(simpleView)
            Spacer(Modifier.height(6.dp))
            SettingHint("整个 App 的文字一起变。只影响这台设备上的显示，别人看到的字号不会变")
        }

        SettingsSection("聊天字体大小")
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            // 没单独设过时显示「跟随全局」，加减从全局现在那一档起步
            val chatIndex = FontScale.indexOf(chatFontScale ?: fontScale)
            FontScaleStepper(chatIndex, chatFontScale?.let(FontScale::labelOf) ?: "跟随全局") {
                onChatFontScaleChanged(FontScale.STEPS[it])
            }
            Spacer(Modifier.height(10.dp))
            ChatFontPreview(chatFontScale ?: fontScale, simpleView)
            Spacer(Modifier.height(6.dp))
            SettingHint(
                if (chatFontScale == null) "现在和全局一样（${FontScale.labelOf(fontScale)}）。调了之后只影响聊天界面，优先于全局的字体大小"
                else "只影响聊天界面，优先于全局的字体大小",
            )
            if (chatFontScale != null) {
                TextButton(onClick = { onChatFontScaleChanged(null) }) { Text("改回跟随全局") }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 字体大小的预览：日历「详情条目」里一张卡片的样子（报销视图里是报销单，账目视图里是账单） */
@Composable
private fun FontPreview(simpleView: Boolean) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(OnePalette.colors.settingCard)
            .padding(12.dp),
    ) {
        // 报销单的卡：报销事由 + 日期 + 金额；账单的卡：关联人 + 转账日期 + 金额
        Text(if (simpleView) "差旅住宿" else "张三", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            if (simpleView) "2026-12-07 · ¥1,280.00" else "2026-12-07 · 转账 ¥1,200.00",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** 聊天字体大小的预览：一问一答两条消息 */
@Composable
private fun ChatFontPreview(scale: Float, simpleView: Boolean) {
    // 预览里的文字要按聊天那一档的大小显示，而不是这一页（全局）的
    ChatFontScale(scale) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(OnePalette.colors.settingCard)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PreviewBubble(if (simpleView) "周六有空吗？出来吃个饭" else "周六有空吗？帮我对一下这个月的账", mine = false)
            PreviewBubble("可以，下午两点老地方", mine = true)
        }
    }
}

@Composable
private fun PreviewBubble(text: String, mine: Boolean) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}
