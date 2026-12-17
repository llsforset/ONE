package com.lensen.one.push

import android.content.BroadcastReceiver
import android.os.Handler
import android.os.Looper
import com.lensen.one.data.AppLog
import com.lensen.one.data.PushPath
import com.lensen.one.data.TokenStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 安卓上消息通知走哪条路（两种的实现都在），登录后按账号定（[apply]）：
 *
 * - 阿里云推送（[EmasPush]）：默认。App 的 SDK 连着阿里云，服务器经阿里云推到这个账号的设备上；
 *   App 的进程不在时由手机厂商的系统通道弹通知（要在各厂商那边登记过才有，见 [VendorPush]）
 * - 自建长连接（[PushConnectionService]）：两种情况走它——
 *   1. 这个账号在「通知与推送」里打开了内置推送（成员资料里的 pushSse），服务器对这个账号也只走长连接
 *   2. 阿里云推送用不了，App 自己退回来的：这个安装包的包名没在阿里云登记（[EmasPush.CONFIGURED]）、
 *      服务器没开阿里云这一路、或者注册设备失败
 *
 * 换路线的时候不留「两头都没连上」的空档：要改走阿里云时，先去注册设备，长连接照常开着，
 * 注册上了才把长连接停掉；注册不上 / 迟迟不回（[REGISTER_WAIT_MS]）就接着用长连接
 */
internal object PushMode {

    private const val TAG = "push"
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _path = MutableStateFlow(PushPath.NONE)
    val path: StateFlow<PushPath> = _path

    /** 现在登录着谁；null = 没登录 */
    private var memberId: Long? = null
    private var pushAlias: String? = null
    private var wantSse = false
    private var serverEmas = false

    /** 这个账号这一轮注册阿里云的设备失败了：等下次回到前台（下一次 [apply]）再试 */
    private var emasFailed = false
    private var watchdog: Runnable? = null

    /** 开机 / 覆盖安装后接收器交过来的 goAsync()：拿着它，进程才不会在注册回调回来之前被收走 */
    private var boot: BroadcastReceiver.PendingResult? = null

    /**
     * 登录着谁、他的推送设置是什么。每次回到前台都会再调一次：上次没连上的这次补上
     *
     * @param boot 接收器的 goAsync()，只有开机 / 覆盖安装那条路才传
     */
    fun apply(
        memberId: Long?,
        pushAlias: String?,
        sse: Boolean,
        serverEmas: Boolean,
        boot: BroadcastReceiver.PendingResult? = null,
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { apply(memberId, pushAlias, sse, serverEmas, boot) }
            return
        }
        // 上一轮的还没交回去（正常不会）：先交回去，免得接收器一直挂着
        finishBoot()
        this.memberId = memberId
        this.pushAlias = pushAlias?.takeIf { it.isNotBlank() }
        this.wantSse = sse
        this.serverEmas = serverEmas
        this.boot = boot
        emasFailed = false
        decide()
    }

    /** 退出登录、会话失效：两条路都断开 */
    fun reset() = apply(memberId = null, pushAlias = null, sse = false, serverEmas = false)

    /** 阿里云那边注册设备的回调（注册成功 / 失败各来一次，见 EmasPush） */
    fun onEmasResult(ok: Boolean) {
        mainHandler.post {
            if (!ok) emasFailed = true
            decide()
        }
    }

    /** 现在这一轮该不该走阿里云推送（必须已有随机推送别名） */
    private fun useEmas(): Boolean =
        memberId != null && !pushAlias.isNullOrBlank() && !wantSse && !emasFailed && EmasPush.CONFIGURED && serverEmas

    private fun decide() {
        watchdog?.let { mainHandler.removeCallbacks(it) }
        watchdog = null
        val context = TokenStore.applicationContext
        if (memberId == null) {
            // 没登录：从账号上解开（免得退出登录之后还收到之前那个账号的通知），长连接也停掉
            EmasPush.onAccount(null)
            PushConnectionService.stop(context)
            setPath(PushPath.NONE)
            finishBoot()
            return
        }
        if (useEmas()) {
            // 现在登录着谁，把这个设备绑到他的随机推送别名上。还没注册过的话这里发起注册，回调回来会再走一遍
            EmasPush.onAccount(pushAlias)
            if (EmasPush.isRegistered) {
                PushConnectionService.stop(context)
                setPath(PushPath.EMAS)
                // 开机那条路：让进程再活几秒，等账号绑完
                holdBoot()
                return
            }
            // 等注册的结果。长连接这时候要是开着（上一次注册失败退回去的）先不动它，注册上了再停：
            // 中间不留「两头都没连上」的空档
            holdBoot()
            armWatchdog()
            return
        }
        // 走长连接：不绑阿里云的账号；仅在前台服务启动成功时才上报 PushPath.SSE
        EmasPush.onAccount(null)
        if (startConnection(context)) {
            if (_path.value != PushPath.SSE) setPath(PushPath.SSE)
        } else {
            if (_path.value != PushPath.NONE) setPath(PushPath.NONE)
        }
        finishBoot()
    }

    private fun startConnection(context: android.content.Context): Boolean =
        // 系统此刻不允许起前台服务的话，App 下次到前台会再启动它
        runCatching { PushConnectionService.start(context) }
            .onFailure { AppLog.d(TAG, "connection service not started: ${it.javaClass.simpleName}") }
            .isSuccess

    /** 注册迟迟不回（没网、被系统拦）：等这么久还没注册上就先改走长连接 */
    private fun armWatchdog() {
        val check = Runnable {
            watchdog = null
            if (EmasPush.isRegistered || !useEmas()) return@Runnable
            AppLog.d(TAG, "register timed out, using the built-in connection for now")
            emasFailed = true
            decide()
        }
        watchdog = check
        mainHandler.postDelayed(check, REGISTER_WAIT_MS)
    }

    /** 等注册的这会儿让进程多活一会儿：过了 [BOOT_HOLD_MS] 把接收器交回去（注册回调一般几秒内就来） */
    private fun holdBoot() {
        val pending = boot ?: return
        boot = null
        mainHandler.postDelayed({ runCatching { pending.finish() } }, BOOT_HOLD_MS)
    }

    private fun finishBoot() {
        val pending = boot ?: return
        boot = null
        runCatching { pending.finish() }
    }

    private fun setPath(path: PushPath) {
        if (_path.value == path) return
        _path.value = path
        AppLog.d(TAG, "push path: $path")
    }

    /** 注册设备的回调最多等这么久 */
    private const val REGISTER_WAIT_MS = 6_000L

    /** 开机之后为了让进程等注册回调、等绑完账号，最多让接收器多挂这么久（系统给的上限是 10 秒） */
    private const val BOOT_HOLD_MS = 8_000L
}
