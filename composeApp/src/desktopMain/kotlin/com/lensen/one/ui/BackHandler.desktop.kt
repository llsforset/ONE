package com.lensen.one.ui

import androidx.compose.runtime.Composable

/** 桌面端没有系统返回键 */
@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) = Unit
