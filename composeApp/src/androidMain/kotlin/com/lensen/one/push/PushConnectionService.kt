package com.lensen.one.push

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.lensen.one.R
import com.lensen.one.data.ApiClient
import com.lensen.one.data.AppLog
import com.lensen.one.data.ConversationView
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.PushEvents
import com.lensen.one.data.PushNotice
import com.lensen.one.data.REQUIRE_HTTPS
import com.lensen.one.data.SessionExpiredException
import com.lensen.one.data.StoredSession
import com.lensen.one.data.TokenStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.random.Random

/**
 * 长连接服务：登录期间一直开着，和 GET /api/push/stream 之间保持一条连接，服务器的通知从这条连接下来。
 *
 * 前台服务 + 一条常驻的低优先级通知，App 退到后台、锁屏时连接也不断。
 * 断了自动重连，间隔逐次加长（3 秒起、最长 1 分钟），网络恢复时马上重连。
 * 退出登录或会话失效后自己停掉。
 */
class PushConnectionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tokenStore = TokenStore()

    /**
     * 每次连接前用它把令牌续成有效的（访问令牌 15 分钟过期，连上以后连接本身不再需要令牌）。
     * 直连真服务器：在阴阳（假）界面里别的接口都转给假数据，这里续签、补看未读要的是真的
     */
    private val apiDelegate = lazy { ApiClient(tokenStore, realOnly = true) }
    private val api by apiDelegate

    /** 读超时兼做断线检测：服务器每 30 秒发一次心跳，70 秒什么都收不到就认为连接已经死了 */
    private val httpDelegate = lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(70, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
    private val http by httpDelegate

    private val json = Json { ignoreUnknownKeys = true }

    /** 网络恢复时叫醒正在等退避间隔的重连 */
    private val networkBack = Channel<Unit>(Channel.CONFLATED)

    private var loop: Job? = null
    private var loopKey: String? = null
    @Volatile private var lastEventId: String? = null
    private var watcher: Job? = null
    private val current = AtomicReference<EventSource?>(null)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    companion object {
        private const val BACKOFF_MIN_MS = 3_000L
        private const val BACKOFF_MAX_MS = 60_000L

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, PushConnectionService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PushConnectionService::class.java))
        }
    }

    /** 只用启动的方式拉起，没人绑定 */
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        PushNotifications.ensureChannels(this)
        // 用 startForegroundService 启动过就必须调一次 startForeground，哪怕接下来马上要停（否则系统判定违规）。
        // 安卓 14 起前台服务要指明类型：这里是 specialUse（保持一条长连接收通知），在清单里声明过
        try {
            val notification = ongoingNotification()
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(PushNotifications.ID_ONGOING, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(PushNotifications.ID_ONGOING, notification)
            }
        } catch (e: RuntimeException) {
            // 系统此刻不允许起这种前台服务（IllegalStateException / SecurityException 等）：这次不连了，App 下次到前台会再启动它
            AppLog.d("push", "start foreground rejected: ${e::class.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }

        // 被系统杀掉后会带着空 intent 重启：那时已经退出登录了就没什么可连的
        if (tokenStore.read() == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        // 这条循环是为哪个账号连的。换了账号（多账号里切换、添加）就把旧账号那条连接掐掉：
        // 循环自己会用当前账号的令牌重新连
        val accountKey = tokenStore.currentAccountKey()
        if (loop?.isActive != true) {
            loopKey = accountKey
            lastEventId = null
            loop = scope.launch { runLoop() }
        } else if (loopKey != accountKey) {
            // 换了账号：彻底重启循环并清空上一个账号的 Last-Event-ID
            loopKey = accountKey
            lastEventId = null
            current.get()?.cancel()
            loop?.cancel()
            loop = scope.launch { runLoop() }
        }
        if (watcher?.isActive != true) {
            watcher = scope.launch {
                // App 在前台、正开着某个会话：它在通知栏里的那条通知不用再留着
                // （包括退到后台时弹出来、回到前台还在看这个会话的那种）
                combine(PushEvents.inForeground, PushEvents.visibleConversation) { foreground, visible ->
                    if (foreground) visible else null
                }.collect { id ->
                    if (id != null) PushNotifications.cancelConversation(this@PushConnectionService, id)
                }
            }
        }
        registerNetworkCallback()
        return START_STICKY
    }

    override fun onDestroy() {
        current.get()?.cancel()
        scope.cancel()
        if (apiDelegate.isInitialized()) runCatching { api.close() }
        if (httpDelegate.isInitialized()) {
            runCatching {
                http.dispatcher.executorService.shutdown()
                http.connectionPool.evictAll()
            }
        }
        networkCallback?.let { callback ->
            runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(callback) }
        }
        networkCallback = null
        super.onDestroy()
    }

    /** 主循环：取有效令牌 → 连接 → 断开后等一会儿再来；没有会话了就停 */
    private suspend fun runLoop() {
        var failures = 0
        // 上一条连接是连上之后才断的：中间可能漏了通知，下一条连上后补看一次未读
        var catchUp = false
        var disconnectedAtMs = 0L
        while (currentCoroutineContext().isActive) {
            val session = prepareSession() ?: break
            val cleanBase = session.baseUrl.trimEnd('/')
            if (REQUIRE_HTTPS && !cleanBase.startsWith("https://")) {
                AppLog.d("push", "refused non-HTTPS SSE endpoint, stopping service")
                break
            }
            val longGap = disconnectedAtMs > 0L && (System.currentTimeMillis() - disconnectedAtMs) > 150_000L
            val opened = connect(session, catchUp, showCatchUpBanner = longGap || lastEventId == null)
            catchUp = opened
            if (opened) disconnectedAtMs = System.currentTimeMillis()
            failures = if (opened) 0 else failures + 1
            // 重连间隔逐次加长（3 秒起、最长 1 分钟），带一点随机量：服务器重启后所有 App 不会在同一秒涌进来
            val wait = (BACKOFF_MIN_MS shl failures.coerceAtMost(5)).coerceAtMost(BACKOFF_MAX_MS)
            val waitJittered = wait * (7 + Random.nextInt(7)) / 10
            AppLog.d("push", "connection ended (opened=$opened), retry in ${waitJittered}ms")
            // 先固定等一小会儿再听「网络恢复」：网络刚断又连上时会被连续叫醒，一秒内重连好多次
            delay(1_000)
            withTimeoutOrNull(waitJittered) { networkBack.receive() }
        }
        AppLog.d("push", "no session, stopping service")
        stopSelf()
    }

    /**
     * 连接之前先把令牌弄成有效的：随便发一个请求，过期了 ApiClient 会自动续签。
     * 返回 null = 已经退出登录，或者续签被服务端拒绝（登录失效，ApiClient 已清掉本地会话）。
     */
    private suspend fun prepareSession(): StoredSession? {
        val stored = tokenStore.read() ?: return null
        api.baseUrl = stored.baseUrl
        try {
            api.get<MemberInfo>("/api/auth/me")
        } catch (_: SessionExpiredException) {
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 网络暂时不通：拿着现有令牌照常去连，连不上会走重连
        }
        return tokenStore.read()
    }

    /** 连一次：挂起到连接断开为止。返回连上过没有。catchUp = 连上后补看一次未读 */
    private suspend fun connect(session: StoredSession, catchUp: Boolean, showCatchUpBanner: Boolean): Boolean =
        suspendCancellableCoroutine { cont ->
            val opened = AtomicBoolean(false)
            val req = runCatching {
                val reqBuilder = Request.Builder()
                    .url(session.baseUrl.trimEnd('/') + "/api/push/stream")
                    .header("Authorization", "Bearer ${session.accessToken}")
                lastEventId?.let { reqBuilder.header("Last-Event-ID", it) }
                reqBuilder.build()
            }.getOrElse {
                cont.resume(false)
                return@suspendCancellableCoroutine
            }
            val listener = object : EventSourceListener() {
                override fun onOpen(eventSource: EventSource, response: Response) {
                    if (eventSource !== current.get()) return
                    opened.set(true)
                    AppLog.d("push", "connected")
                    if (catchUp) scope.launch { catchUp(showCatchUpBanner) }
                }

                override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                    if (eventSource !== current.get()) return
                    // 心跳是注释行，OkHttp 读到就丢了，不会走到这里
                    id?.takeIf { it.isNotBlank() }?.let { lastEventId = it }
                    if (type != "notice") return
                    val notice = runCatching { json.decodeFromString<PushNotice>(data) }.getOrNull() ?: return
                    if (notice.isRecordsSync) AppLog.d("push", "records changed")
                    else AppLog.d("push", "notice: conversation=${notice.conversationId}")
                    handle(notice)
                }

                override fun onClosed(eventSource: EventSource) = finish()

                override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                    AppLog.d("push", "disconnected: ${t?.javaClass?.simpleName} http=${response?.code}")
                    finish()
                }

                fun finish() {
                    if (cont.isActive) cont.resume(opened.get())
                }
            }
            val source = EventSources.createFactory(http).newEventSource(req, listener)
            current.set(source)
            cont.invokeOnCancellation { source.cancel() }
        }

    private fun handle(notice: PushNotice) {
        PushEvents.notices.tryEmit(notice)
        // 「数据变了」的信号只用来让界面重新拉数据，不弹系统通知
        if (notice.isRecordsSync) return
        if (!suppressSystemNotice(notice.conversationId?.toLongOrNull())) PushNotifications.show(this, notice)
    }

    /** App 在前台、正开着这个会话看：页面自己会刷新，不用再弹系统通知 */
    private fun suppressSystemNotice(conversationId: Long?): Boolean =
        conversationId != null && conversationId == PushEvents.visibleConversation.value && PushEvents.inForeground.value

    /**
     * 断线重连之后补一次：连接断开到察觉之间（最长一分多钟）来的通知是收不到的，
     * 这时有未读消息就提示一下。哪几条是断线期间来的分不清，按未读总数提示，点开进最近有未读的那个会话
     */
    private suspend fun catchUp(showBanner: Boolean) {
        // 断线这段时间里账单 / 报销单可能有变动，那些信号没收到：让界面整体重新拉一次
        PushEvents.notices.tryEmit(PushNotice(title = "", content = "", type = PushNotice.TYPE_RECORDS))
        if (!showBanner) return
        try {
            val session = tokenStore.read() ?: return
            api.baseUrl = session.baseUrl
            val unread = api.get<List<ConversationView>>("/api/chat/conversations").data.orEmpty().filter { it.unread > 0 }
            if (unread.isEmpty()) return
            val latest = unread.maxBy { it.lastMessageAt.orEmpty() }
            if (!suppressSystemNotice(latest.id)) {
                PushNotifications.show(
                    this,
                    PushNotice(title = "ONE 新消息", content = "你有 ${unread.sumOf { it.unread }} 条未读消息", conversationId = latest.id.toString()),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 补不到就算了，App 里的角标照常会刷新
        }
    }

    /** 常驻的连接通知：低优先级、不响，通知栏里表示「正在接收通知」 */
    private fun ongoingNotification(): Notification =
        NotificationCompat.Builder(this, PushNotifications.CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_stat_one)
            .setContentTitle("消息通知已开启")
            .setContentText("可以收到 ONE 应用的提醒")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(PushNotifications.openAppIntent(this))
            .build()

    /** 盯着网络：断了马上重连，恢复了不等退避间隔 */
    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val manager = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkBack.trySend(Unit)
            }

            override fun onLost(network: Network) {
                // 换了网络，旧连接已经不通了：不等 70 秒读超时，马上断掉去重连
                current.get()?.cancel()
            }
        }
        if (runCatching { manager.registerDefaultNetworkCallback(callback) }.isSuccess) networkCallback = callback
    }
}
