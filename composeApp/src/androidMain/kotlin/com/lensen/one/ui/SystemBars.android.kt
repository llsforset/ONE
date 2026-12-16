package com.lensen.one.ui

import android.view.Window
import androidx.core.view.WindowCompat

/** 当前 Activity 的窗口，MainActivity 启动时登记；没登记之前调用是空操作 */
private var systemBarsWindow: Window? = null

/** App 自己现在是深色还是浅色：被临时盖成深色的页面关掉之后，按它恢复 */
private var appDark = false

/** 现在有几层全黑的页面盖在界面上（相机取景） */
private var darkCovers = 0

fun attachSystemBarsWindow(window: Window) {
    systemBarsWindow = window
}

fun detachSystemBarsWindow(window: Window) {
    if (systemBarsWindow == window) systemBarsWindow = null
}

/** App 现在是深色还是浅色（退后台时的遮罩要配同样的底色） */
fun appIsDark(): Boolean = appDark

actual fun applySystemBarsTheme(dark: Boolean) {
    appDark = dark
    if (darkCovers == 0) setLightSystemBars(!dark)
}

actual fun pushDarkSystemBars() {
    darkCovers++
    setLightSystemBars(false)
}

actual fun popDarkSystemBars() {
    darkCovers = (darkCovers - 1).coerceAtLeast(0)
    if (darkCovers == 0) setLightSystemBars(!appDark)
}

/** light=true：系统栏用深色的图标（配浅色背景） */
private fun setLightSystemBars(light: Boolean) {
    val window = systemBarsWindow ?: return
    WindowCompat.getInsetsController(window, window.decorView).apply {
        isAppearanceLightStatusBars = light
        isAppearanceLightNavigationBars = light
    }
}
