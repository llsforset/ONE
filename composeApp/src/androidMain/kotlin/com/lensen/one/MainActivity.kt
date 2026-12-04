package com.lensen.one

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.lensen.one.data.AppLog
import com.lensen.one.data.PushEvents
import com.lensen.one.data.PushManager
import com.lensen.one.data.TokenStore
import com.lensen.one.ui.ThemeMode
import com.lensen.one.ui.applySystemBarsTheme
import com.lensen.one.ui.attachSystemBarsWindow

class MainActivity : ComponentActivity() {

    companion object {
        /** 点系统通知进 App 时，Intent 里带的要打开的会话 id（见 PushNotifications） */
        const val EXTRA_CONVERSATION_ID = "conversationId"

        /** 主界面「再按一次返回退出」时要关掉的那个页面 */
        private var current: MainActivity? = null

        fun finishCurrent() {
            current?.finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        TokenStore.applicationContext = applicationContext
        AppLog.enabled = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        enableEdgeToEdge()
        // 状态栏 / 导航栏的图标颜色按 App 自己的深浅色设置来，不等首帧 composed 完（否则会闪一下）
        attachSystemBarsWindow(window)
        applySystemBarsTheme(startupDark())
        // 冷启动时带着系统通知里的参数进来
        handleIntent(intent)
        setContent {
            App()
        }
    }

    override fun onStart() {
        super.onStart()
        // 后台开着会话时来了新消息要照常弹系统通知，不能因为「这个会话还开着」就不弹
        PushEvents.inForeground.value = true
        // 回到前台：长连接没在就重新建（被系统清掉过，或刚登录）
        PushManager.onLoggedIn()
    }

    override fun onStop() {
        PushEvents.inForeground.value = false
        super.onStop()
    }

    override fun onDestroy() {
        if (current == this) current = null
        super.onDestroy()
    }

    /** App 已经在运行时点了系统通知（launchMode=singleTask，不会新建页面）：看通知里带没带要打开的会话 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** 通知里带了 conversationId：主界面取走后会切到「消息」并打开那个会话 */
    private fun handleIntent(intent: Intent?) {
        val conversationId = intent?.getLongExtra(EXTRA_CONVERSATION_ID, 0L)?.takeIf { it > 0 } ?: return
        intent.removeExtra(EXTRA_CONVERSATION_ID)
        PushEvents.openConversation.value = conversationId
    }

    /** 启动瞬间的深浅色：跟随系统时先看系统当前是不是深色，进 Compose 后由 App 里的 LaunchedEffect 接管 */
    private fun startupDark(): Boolean = when (TokenStore().readThemeMode()) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
}
