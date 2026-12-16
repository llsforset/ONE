package com.lensen.one

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import com.lensen.one.data.AppLog
import com.lensen.one.data.PushEvents
import com.lensen.one.data.PushManager
import com.lensen.one.data.TokenStore
import com.lensen.one.data.secureRandomBytes
import com.lensen.one.ui.LockEvents
import com.lensen.one.ui.appIsDark
import com.lensen.one.ui.ThemeMode
import com.lensen.one.ui.applySystemBarsTheme
import com.lensen.one.ui.attachSystemBarsWindow
import com.lensen.one.ui.detachSystemBarsWindow

// FragmentActivity：系统的指纹验证框（androidx.biometric，见 Biometric.android.kt）要挂在它上面
class MainActivity : FragmentActivity() {

    /** 退到后台时盖住整个窗口的遮罩：多任务列表里的缩略图不露出真实内容 */
    private lateinit var cover: View
    private var resumed = false
    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        /** 点系统通知进 App 时，Intent 里带的要打开的会话 id（见 PushNotifications） */
        const val EXTRA_CONVERSATION_ID = "conversationId"

        /** 内部通知跳转校验令牌，防止第三方应用伪造 Intent 注入 conversationId */
        const val EXTRA_NONCE = "internalNonce"

        /** 本进程随机生成的内部跳转令牌 */
        internal val intentNonce: String = secureRandomBytes(16).joinToString("") { "%02x".format(it) }

        /** 主界面「再按一次返回退出」时要关掉的那个页面 */
        private var current: MainActivity? = null

        /**
         * 主界面现在是不是开着（App 在前台）。进程一启动就是 false，比 [PushEvents.inForeground] 准：
         * 那个的初值是 true，App 没开、进程是被推送回调拉起来的时候它也还是 true。
         * 阿里云推送的回调靠它决定系统通知让不让 SDK 弹（见 EmasMessageReceiver）
         */
        @Volatile
        var foreground = false
            private set

        fun finishCurrent() {
            current?.finish()
        }

        /** 首次设好应用锁后立即禁止最近任务缩略图截屏（Android 13+） */
        fun enableRecentsProtection() {
            val act = current ?: return
            if (Build.VERSION.SDK_INT >= 33) {
                act.runOnUiThread { act.setRecentsScreenshotEnabled(false) }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        TokenStore.applicationContext = applicationContext
        enableEdgeToEdge()
        // 状态栏 / 导航栏的图标颜色按 App 自己的深浅色设置来，不等首帧 composed 完（否则会闪一下）
        attachSystemBarsWindow(window)
        applySystemBarsTheme(startupDark())
        // 设了应用锁：多任务列表里不显示界面的缩略图（不然锁屏形同虚设——最近任务里还留着真实界面的截图）。
        // 安卓 13 起系统不让截这个缩略图，只显示空白卡片，App 内正常截屏不受影响；
        // 更老的系统靠下面这个遮罩尽力而为：安卓 12 之后系统在切换动画开始前就截好了图，多半来不及
        if (Build.VERSION.SDK_INT >= 33 && TokenStore().readLockPin() != null) setRecentsScreenshotEnabled(false)
        cover = View(this).apply { visibility = View.GONE }
        (window.decorView as ViewGroup).addView(
            cover, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        // 冷启动时带着系统通知里的参数进来
        handleIntent(intent)
        setContent {
            App()
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        // 回到前台：等底下的界面（可能是刚锁上的锁屏）画出来一帧再撤遮罩，免得闪一下真实界面。
        // 用主线程的 Handler 而不是 View.post：onResume 的时候窗口还没挂上去，View 上 post 的任务不会被执行
        mainHandler.postDelayed({ if (resumed) cover.visibility = View.GONE }, 40)
    }

    override fun onPause() {
        resumed = false
        // 指纹验证框弹出来的时候页面也会走一次 onPause：那会儿不能盖，不然锁屏会被盖没了
        if (!LockEvents.biometricShowing.value) {
            cover.setBackgroundColor(if (appIsDark()) 0xFF1B1B1F.toInt() else 0xFFFFFBFE.toInt())
            cover.visibility = View.VISIBLE
        }
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        foreground = true
        // 后台开着会话时来了新消息要照常弹系统通知，不能因为「这个会话还开着」就不弹
        PushEvents.inForeground.value = true
        // 回到前台：离开太久的话锁屏会出来（见 AppLock）；推送没在就重新连上（被系统清掉过，或刚登录）。
        // 当前是哪个成员由 PushManager 自己从本机存的账号里找
        LockEvents.returned()
        PushManager.onLoggedIn(null)
    }

    override fun onStop() {
        foreground = false
        PushEvents.inForeground.value = false
        // 退到后台：界面上先盖一层遮罩，多任务列表里的缩略图不露出真实内容
        LockEvents.left()
        super.onStop()
    }

    override fun onDestroy() {
        detachSystemBarsWindow(window)
        if (current == this) current = null
        super.onDestroy()
    }

    /** App 已经在运行时点了系统通知（launchMode=singleTask，不会新建页面）：看通知里带没带要打开的会话 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** 仅接受本进程发出的内部通知 Intent（校验 nonce），防止外部应用伪造 conversationId */
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val nonce = intent.getStringExtra(EXTRA_NONCE)
        val conversationId = intent.getLongExtra(EXTRA_CONVERSATION_ID, 0L)
        intent.removeExtra(EXTRA_NONCE)
        intent.removeExtra(EXTRA_CONVERSATION_ID)
        if (nonce != intentNonce || conversationId <= 0L) return
        PushEvents.openConversation.value = conversationId
    }

    /** 启动瞬间的深浅色：跟随系统时先看系统当前是不是深色，进 Compose 后由 App 里的 LaunchedEffect 接管 */
    private fun startupDark(): Boolean = when (TokenStore().readThemeMode()) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
}
