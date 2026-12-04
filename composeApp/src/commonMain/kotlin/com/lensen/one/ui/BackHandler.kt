package com.lensen.one.ui

import androidx.compose.runtime.Composable

/**
 * 系统返回键 / 返回手势。enabled 时由 onBack 接管（覆盖页靠它关闭，而不是直接退出 App）；
 * 桌面和 Web 没有返回键，是空实现。
 */
@Composable
expect fun BackHandler(enabled: Boolean = true, onBack: () -> Unit)
