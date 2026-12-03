package com.lensen.one.ui

import android.view.Window
import androidx.core.view.WindowCompat

/** 当前 Activity 的窗口，MainActivity 启动时登记；没登记之前调用是空操作 */
private var systemBarsWindow: Window? = null

fun attachSystemBarsWindow(window: Window) {
    systemBarsWindow = window
}

actual fun applySystemBarsTheme(dark: Boolean) {
    val window = systemBarsWindow ?: return
    WindowCompat.getInsetsController(window, window.decorView).apply {
        isAppearanceLightStatusBars = !dark
        isAppearanceLightNavigationBars = !dark
    }
}
