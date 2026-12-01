package com.lensen.one.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Primary = Color(0xFF006A60)        // 墨绿：克制、财务感
private val PrimaryContainer = Color(0xFFBDF0E5)
private val Danger = Color(0xFFB3261E)
private val Income = Color(0xFF2E7D32)

/** 简约浅色主题 */
@Composable
fun OneTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Primary,
            onPrimary = Color.White,
            primaryContainer = PrimaryContainer,
            onPrimaryContainer = Color(0xFF00201B),
            error = Danger,
        ),
        content = content,
    )
}

val ColorSchemeIncome: Color get() = Income
