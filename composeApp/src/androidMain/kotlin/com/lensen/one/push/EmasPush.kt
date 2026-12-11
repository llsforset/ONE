package com.lensen.one.push

import android.app.Application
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
 * 和自建长连接的区别：那边是 App 连着我们的服务器、服务器顺着连接推；这边是 App 的 SDK 连着阿里云，
 * 我们的服务器调阿里的「高级推送」接口，阿里云推到设备上。服务器按**账号**推：App 登录后把这个设备绑到
 * 登录着的成员 id 上（[onAccount]），服务器往这个账号的设备推。
 *
 * 两类东西，和长连接里那套 [com.lensen.one.data.PushNotice] 一一对应：
 * - 通知（新消息、审核提醒、还款提醒）：服务器发 NOTICE，SDK 送到 App，系统通知由 App 自己弹
 *   （和长连接那套用的是同一个 PushNotifications，见 [EmasMessageReceiver]）。
 *   App 的进程不在时走厂商通道（[VendorPush]），通知由手机厂商的系统弹，点开经 [PushPopupActivity] 进 App
 * - 「数据变了」「我是谁变了」的信号：服务器发透传消息（MESSAGE），SDK 只在 App 开着时送到 [EmasMessageReceiver.onMessage]，
 *   不弹通知。App 没开着就收不到，本来也不需要它（下次打开会全量拉）
 *
 * SDK 4.x 的接入：Application 里 init，要用的时候 register，回调写在 [EmasMessageReceiver]（清单里注册）。
 * AppKey / AppSecret 是 EMAS 控制台里这个应用的（控制台登记的包名要和装到手机上的包一致）。
 */
object EmasPush {

    private const val TAG = "emas"
    private const val APP_KEY = "REDACTED_EMAS_APP_KEY"
    private const val APP_SECRET = "REDACTED_EMAS_APP_SECRET"

    /** EMAS 控制台里登记的包名；[BuildConfig.APPLICATION_ID] 和它一样的包才用阿里云推送。
     * 1.1.8 起这就是默认的包名（见 build.gradle.kts）；要打旧包名的包是 `-Pone.applicationId=com.lensen.one` */
    const val PACKAGE = "com.albatross.one"

    /** 这个安装包能不能用阿里云推送：阿里云只认控制台里登记的那个包名，别的包名注册设备会被拒（PUSH_10102） */
    val CONFIGURED: Boolean = BuildConfig.APPLICATION_ID == PACKAGE

    /** 这个进程里注册成功了没有（注册成功才拿得到设备 id、才能绑账号） */
    @Volatile private var registered = false
    val isRegistered: Boolean get() = registered
    private var registering = false

    /** 这台设备应该绑到哪个账号上（成员 id 的字符串）。null = 不绑（没登录、这个账号走长连接、或者还不知道登录的是谁） */
    @Volatile private var wantAccount: String? = null

    /** 已经发起绑定 / 解绑的那个账号，用来免得同一个账号反复绑 */
    private var boundAccount: String? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watcher: Job? = null

    private val service: CloudPushService?
        get() = runCatching { PushServiceFactory.getCloudPushService() }.getOrNull()

    /** Application 一启动就调（主线程）：把通知渠道建好；用得了阿里云推送的包再初始化它的 SDK、注册厂商通道 */
    fun init(app: Application) {
        // 服务端推送时指定的渠道要和这里建出来的一致（渠道 id 是 notice）
        PushNotifications.ensureChannels(app)
        // App 在前台、正开着某个会话：它在通知栏里的那条通知不用再留着。
        // 长连接那边是 PushConnectionService 做的，这里没有那个服务，得自己做（包括退到后台时弹出来、回到前台还在看这个会话的那种）
        if (watcher?.isActive != true) {
            watcher = scope.launch {
                combine(PushEvents.inForeground, PushEvents.visibleConversation) { foreground, visible ->
                    if (foreground) visible else null
                }.collect { id ->
                    if (id != null) PushNotifications.cancelConversation(app, id)
                }
            }
        }
        // 包名不是阿里云登记的那个：不初始化它的 SDK（注册不了，也没必要让它去连阿里云）
        if (!CONFIGURED) return
        PushServiceFactory.init(
            PushInitConfig.Builder()
                .application(app)
                .appKey(APP_KEY)
                .appSecret(APP_SECRET)
                .build(),
        )
        service?.let { push ->
            // 调试包把 SDK 的日志打开（logcat 里 tag 是 EMAS_PUSH），发布包只留错误。日志级别要在 register 之前设
            val debug = BuildConfig.DEBUG
            push.setLogLevel(if (debug) CloudPushService.LOG_DEBUG else CloudPushService.LOG_ERROR)
            push.setDebug(debug)
        }
        // 厂商通道（配了哪几家就注册哪几家；一台手机上只有自己那家的会生效）
        VendorPush.registerAll(app)
    }

    /**
     * 现在登录着谁：把这个设备绑到他的账号上，服务器往这个账号推。
     * memberId 是 null（退出登录、这个账号走长连接、「我是谁」还没拿到）就只解开，免得退出登录之后还收到之前那个账号的通知。
     * 每次回到前台都会再调一次：上次没绑上（断网、还没注册完）的这次补上
     */
    fun onAccount(memberId: Long?) {
        wantAccount = memberId?.toString()
        // 不绑账号的时候不去注册：走长连接的账号、没登录的设备不连阿里云
        if (wantAccount != null) ensureRegistered()
        syncAccount()
    }

    /** 注册设备（这个进程里只做一次）。成功之后才能绑账号 */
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
                registered = true
                registering = false
                // 设备 id：在 EMAS 控制台「按设备推送」测试时要用它
                AppLog.d(TAG, "registered, deviceId=${push.deviceId}")
                PushMode.onEmasResult(ok = true)
                syncAccount()
            }

            override fun onFailed(errorCode: String?, errorMessage: String?) {
                registering = false
                AppLog.d(TAG, "register failed: $errorCode $errorMessage")
                PushMode.onEmasResult(ok = false)
            }
        })
    }

    /** 让设备绑的账号和 wantAccount 一致：换了账号先从旧账号上解开再绑新的 */
    private fun syncAccount() {
        val push = service ?: return
        if (!registered) return
        val target = wantAccount
        val current = boundAccount
        if (target == current) return

        if (current != null) {
            val old = current
            boundAccount = null
            // 换账号、或者退出登录：先从旧账号上解开。解完了（成不成都算）再走一遍去绑新的
            push.unbindAccount(object : CommonCallback {
                override fun onSuccess(response: String?) = syncAccount()

                override fun onFailed(errorCode: String?, errorMessage: String?) {
                    AppLog.d(TAG, "unbind $old failed: $errorCode $errorMessage")
                    syncAccount()
                }
            })
            return
        }
        if (target == null) return

        boundAccount = target
        push.bindAccount(target, object : CommonCallback {
            override fun onSuccess(response: String?) {
                AppLog.d(TAG, "account bound: $target")
            }

            override fun onFailed(errorCode: String?, errorMessage: String?) {
                AppLog.d(TAG, "bind $target failed: $errorCode $errorMessage")
                // 没绑上：下次回到前台会再来一遍
                if (wantAccount == target) boundAccount = null
            }
        })
    }
}
