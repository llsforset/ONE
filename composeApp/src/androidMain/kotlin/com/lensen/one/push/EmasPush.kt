package com.lensen.one.push

import android.app.Application
import android.os.Handler
import android.os.Looper
import com.alibaba.sdk.android.push.CloudPushService
import com.alibaba.sdk.android.push.CommonCallback
import com.alibaba.sdk.android.push.noonesdk.PushInitConfig
import com.alibaba.sdk.android.push.noonesdk.PushServiceFactory
import com.lensen.one.BuildConfig
import com.lensen.one.data.AppLog
import com.lensen.one.data.PushEvents
import com.lensen.one.data.TokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 阿里云 EMAS 移动推送（安卓）。走不走它由 [PushMode] 按账号定。
 *
 * 安全加固：
 * - AppKey / AppSecret 从不入库的 local.properties 注入 BuildConfig，不再硬编码于源码
 * - 绑定目标改为服务端分配的 128 位随机 pushAlias，防止外部通过自增 memberId 枚举抢绑
 * - 所有注册/绑号/解绑状态机串行在主线程 Handler 执行，避免并发回调竞态
 */
object EmasPush {

    private const val TAG = "emas"
    private val mainHandler = Handler(Looper.getMainLooper())

    /** EMAS 控制台里登记的包名；[BuildConfig.APPLICATION_ID] 和它一样且已配置密钥才用阿里云推送 */
    const val PACKAGE = "com.albatross.one"

    val CONFIGURED: Boolean =
        BuildConfig.APPLICATION_ID == PACKAGE &&
            BuildConfig.EMAS_APP_KEY.isNotBlank() &&
            BuildConfig.EMAS_APP_SECRET.isNotBlank()

    @Volatile private var registered = false
    val isRegistered: Boolean get() = registered
    private var registering = false
    private var syncInFlight = false

    /** 这台设备应该绑到哪个随机推送别名上。null = 不绑 */
    private var wantAccount: String? = null

    /** 当前已绑定的推送别名；"__UNKNOWN__" 表示上次解绑失败待重试 */
    private var boundAccount: String? = null
    private var unbindRetries = 0

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watcher: Job? = null

    private val service: CloudPushService?
        get() = runCatching { PushServiceFactory.getCloudPushService() }.getOrNull()

    /** Application 一启动就调（主线程）：主进程建渠道并监听会话取消通知；符合条件的包初始化 SDK */
    fun init(app: Application, isMainProcess: Boolean) {
        if (isMainProcess) {
            PushNotifications.ensureChannels(app)
            if (watcher?.isActive != true) {
                watcher = scope.launch {
                    combine(PushEvents.inForeground, PushEvents.visibleConversation) { foreground, visible ->
                        if (foreground) visible else null
                    }.collect { id ->
                        if (id != null) PushNotifications.cancelConversation(app, id)
                    }
                }
            }
        }
        if (!CONFIGURED) return
        PushServiceFactory.init(
            PushInitConfig.Builder()
                .application(app)
                .appKey(BuildConfig.EMAS_APP_KEY)
                .appSecret(BuildConfig.EMAS_APP_SECRET)
                .build(),
        )
        service?.let { push ->
            val debug = BuildConfig.DEBUG
            push.setLogLevel(if (debug) CloudPushService.LOG_DEBUG else CloudPushService.LOG_OFF)
            push.setDebug(debug)
        }
        VendorPush.registerAll(app)
    }

    /** 绑定或解绑当前账号的随机推送别名 */
    fun onAccount(pushAlias: String?) {
        val clean = pushAlias?.trim()?.takeIf { it.isNotEmpty() }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { onAccount(clean) }
            return
        }
        wantAccount = clean
        unbindRetries = 0
        if (wantAccount != null) ensureRegistered()
        syncAccount()
    }

    private fun ensureRegistered() {
        val push = service ?: run {
            AppLog.d(TAG, "cloud push service is null, SDK not initialised")
            return
        }
        if (registered || registering) return
        registering = true
        AppLog.d(TAG, "registering, package=${TokenStore.applicationContext.packageName}")
        push.register(TokenStore.applicationContext, object : CommonCallback {
            override fun onSuccess(response: String?) {
                mainHandler.post {
                    registered = true
                    registering = false
                    AppLog.d(TAG, "registered ok")
                    PushMode.onEmasResult(ok = true)
                    syncAccount()
                }
            }

            override fun onFailed(errorCode: String?, errorMessage: String?) {
                mainHandler.post {
                    registering = false
                    AppLog.d(TAG, "register failed: $errorCode")
                    PushMode.onEmasResult(ok = false)
                }
            }
        })
    }

    /** 串行状态机（必须在主线程调用）：保证同一时刻只有一个 bind/unbind 请求在途 */
    private fun syncAccount() {
        val push = service ?: return
        if (!registered || syncInFlight) return
        val target = wantAccount
        val current = boundAccount
        if (target == current) return

        if (current != null) {
            syncInFlight = true
            push.unbindAccount(object : CommonCallback {
                override fun onSuccess(response: String?) {
                    mainHandler.post {
                        syncInFlight = false
                        boundAccount = null
                        unbindRetries = 0
                        syncAccount()
                    }
                }

                override fun onFailed(errorCode: String?, errorMessage: String?) {
                    mainHandler.post {
                        syncInFlight = false
                        AppLog.d(TAG, "unbind failed: $errorCode")
                        // 失败时不清空 boundAccount，退避重试最多 5 次（或等下次 onAccount 再触发）
                        if (unbindRetries < 5) {
                            unbindRetries++
                            mainHandler.postDelayed({ syncAccount() }, 3_000L shl (unbindRetries - 1).coerceAtMost(4))
                        }
                    }
                }
            })
            return
        }
        if (target == null) return

        syncInFlight = true
        boundAccount = target
        push.bindAccount(target, object : CommonCallback {
            override fun onSuccess(response: String?) {
                mainHandler.post {
                    syncInFlight = false
                    AppLog.d(TAG, "account bound")
                    syncAccount()
                }
            }

            override fun onFailed(errorCode: String?, errorMessage: String?) {
                mainHandler.post {
                    syncInFlight = false
                    AppLog.d(TAG, "bind failed: $errorCode")
                    if (boundAccount == target) boundAccount = null
                    if (wantAccount != target) syncAccount()
                }
            }
        })
    }
}
