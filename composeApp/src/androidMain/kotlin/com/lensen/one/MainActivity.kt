package com.lensen.one

import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.lensen.one.data.AppLog
import com.lensen.one.data.TokenStore
import com.lensen.one.ui.ThemeMode
import com.lensen.one.ui.applySystemBarsTheme
import com.lensen.one.ui.attachSystemBarsWindow

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TokenStore.applicationContext = applicationContext
        AppLog.enabled = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        enableEdgeToEdge()
        // 状态栏 / 导航栏的图标颜色按 App 自己的深浅色设置来，不等首帧 composed 完（否则会闪一下）
        attachSystemBarsWindow(window)
        applySystemBarsTheme(startupDark())
        setContent {
            App()
        }
    }

    /** 启动瞬间的深浅色：跟随系统时先看系统当前是不是深色，进 Compose 后由 App 里的 LaunchedEffect 接管 */
    private fun startupDark(): Boolean = when (TokenStore().readThemeMode()) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
}
