package com.lensen.one.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable

/**
 * 消息通知。登录后 App 和服务器之间保持一条长连接（GET /api/push/stream），
 * 有新消息、审核提醒、还款提醒时服务器顺着这条连接推下来，App 弹系统通知。不依赖第三方推送服务。
 *
 * 安卓把连接放在前台服务里维持（退到后台、锁屏时也不断）；桌面和 Web 是空实现。
 */
expect object PushManager {
    /** 登录后调用（每次启动带着会话进来、回到前台也算）：连接没在就建一条 */
    fun onLoggedIn()

    /** 退出登录、会话失效时调用：断开连接 */
    fun onLoggedOut()

    /**
     * 进了阴阳（假）界面：断开连接、清掉已经弹出来的通知，直到下次 [onLoggedIn] 才恢复。
     * 假界面里不能冒出真消息的通知
     */
    fun silence()
}

/**
 * 服务器经长连接推下来的一条通知。conversationId 有值 = 点开要进那个会话。
 * type=records 是「账单 / 待办有变动」的信号（实时同步）：界面只重新拉数据，不弹系统通知。
 */
@Serializable
data class PushNotice(
    val title: String,
    val content: String,
    val conversationId: String? = null,
    val type: String = TYPE_MESSAGE,
) {
    val isRecordsSync: Boolean get() = type == TYPE_RECORDS

    companion object {
        const val TYPE_MESSAGE = "message"
        const val TYPE_RECORDS = "records"
    }
}

/** 长连接的运行时状态：安卓的连接服务和各平台共用的界面之间靠它通信 */
object PushEvents {
    /** 点系统通知进 App 时要打开的会话：安卓 MainActivity 把 Intent 里的 conversationId 放进来，主界面取走并打开那个会话 */
    val openConversation = MutableStateFlow<Long?>(null)

    /** 长连接收到的通知：界面用它即时刷新角标和聊天记录 */
    val notices = MutableSharedFlow<PushNotice>(extraBufferCapacity = 32)

    /** App 是否在前台（安卓由 MainActivity 的 onStart / onStop 维护）。在后台时来的通知照常弹系统通知 */
    val inForeground = MutableStateFlow(true)

    /** 当前正开着的会话；null = 没开。App 在前台且正开着它时，这个会话的新消息不弹系统通知（页面自己会刷新） */
    val visibleConversation = MutableStateFlow<Long?>(null)
}
