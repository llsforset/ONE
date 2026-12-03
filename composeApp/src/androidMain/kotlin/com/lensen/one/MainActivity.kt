package com.lensen.one

import android.content.pm.ApplicationInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.lensen.one.data.AppLog
import com.lensen.one.data.TokenStore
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
        applySystemBarsTheme(TokenStore().readDarkTheme() ?: false)
        setContent {
            App()
        }
    }
}
