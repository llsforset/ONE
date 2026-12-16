package com.lensen.one.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

/** 消息通知现在走哪条路（见 [PushManager]）；「我 → 通知与推送」里显示给用户看 */
enum class PushPath { NONE, EMAS, SSE }

/**
 * 消息通知。安卓上有两条路，收到的东西是同一套 [PushNotice]：
 * - 阿里云推送（默认）：App 的 SDK 连着阿里云，服务器经阿里云推到这个账号的设备上，绑定账号要靠 memberId。
 *   App 的进程不在时由手机厂商的系统通道弹通知（要在各厂商那边登记过才有）
 * - 自建长连接：App 和服务器之间保持一条连接（GET /api/push/stream），放在前台服务里维持（退到后台、锁屏时也不断）。
 *   「我 → 通知与推送」里可以把它当备用打开；打开后服务器对这个账号也只走长连接。
 *   这个安装包 / 这个服务器用不了阿里云推送时，App 自己会退回这条路
 *
 * 桌面和 Web 是空实现。阴阳（假）界面里推送的路数不变：没锁屏的时候照样要收得到通知（见 DecoyBackend 里那条永远「刚刚」的消息）
 */
expect object PushManager {
    /** 现在实际在走哪条路（安卓维护；别的平台一直是 [PushPath.NONE]） */
    val path: StateFlow<PushPath>

    /** 这个平台有没有后台推送这回事（安卓才有）：没有的话设置里不出「内置推送」的开关 */
    val supported: Boolean

    /**
     * 登录后调用（每次启动带着会话进来、回到前台也算）：按这个账号的设置把推送的路数定下来，连接没在就建一条。
     * - memberId = 现在登录着的是哪个成员；「我是谁」还没拿到时是 null
     * - pushAlias = 服务端分配的 128 位随机推送别名（替代可枚举的 memberId 用于 EMAS 绑定）
     * - sse = 这个账号在设置里打开了内置长连接推送；serverEmas = 服务器开了阿里云推送这一路。
     *   这几个传 null（调用方手上没有「我是谁」：Activity 回到前台、通知权限刚批下来）时，安卓从本机存的账号资料里找
     */
    fun onLoggedIn(memberId: Long?, pushAlias: String? = null, sse: Boolean? = null, serverEmas: Boolean? = null)

    /** 退出登录、会话失效时调用：两条路都断开 */
    fun onLoggedOut()
}

/**
 * 服务器经长连接推下来的一条通知。conversationId 有值 = 点开要进那个会话。
 * type=records 是「数据变了」的信号：界面只重新拉数据，不弹系统通知（账单 / 报销单有变动、有人提了使用反馈都是它）。
 * me=true（只出现在 type=records 里）= 这个账号的「我是谁」在服务端变了，比如管理员给 TA 打开 / 关掉了账目视图：
 * 界面要重新取一次「我是谁」，按新的视图换过去，不用重新登录
 */
@Serializable
data class PushNotice(
    val title: String,
    val content: String,
    val conversationId: String? = null,
    val type: String = TYPE_MESSAGE,
    /** 可空：服务端在这个字段没有内容时不发它，发了也可能是 null，写成不可空的话整条通知解析失败、被悄悄丢掉 */
    val me: Boolean? = false,
) {
    val isRecordsSync: Boolean get() = type == TYPE_RECORDS

    /** 「我是谁变了」的信号（见类上面的说明） */
    val isMeChanged: Boolean get() = me == true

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
