package com.lensen.one.ui

/**
 * 让系统状态栏 / 导航栏的图标颜色跟着 App 的深浅色走（深色主题用浅图标，浅色主题用深图标）。
 * App 的深色模式是应用内开关，不一定和系统设置一致；只有 Android 有系统栏可调，其余端是空实现。
 */
expect fun applySystemBarsTheme(dark: Boolean)
