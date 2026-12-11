package com.lensen.one.ui

/**
 * 让系统状态栏 / 导航栏的图标颜色跟着 App 的深浅色走（深色主题用浅图标，浅色主题用深图标）。
 * App 的深色模式是应用内开关，不一定和系统设置一致；只有 Android 有系统栏可调，其余端是空实现。
 */
expect fun applySystemBarsTheme(dark: Boolean)

/**
 * 界面上临时盖了一层全黑的页面（相机取景、拍完的预览）：系统栏换成浅色图标，不然深色的图标在黑色上看不见。
 * 页面关掉时调 [popDarkSystemBars]，全部关完恢复成 App 自己的深浅色。只有 Android 有系统栏可调
 */
expect fun pushDarkSystemBars()

expect fun popDarkSystemBars()
