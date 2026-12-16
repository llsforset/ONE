package com.lensen.one.push

import android.content.Context
import android.content.Intent
import com.alibaba.sdk.android.push.MessageReceiver
import com.alibaba.sdk.android.push.notification.CPushMessage
import com.lensen.one.MainActivity
import com.lensen.one.data.AppLog
import com.lensen.one.data.PushEvents
import com.lensen.one.data.PushNotice
import kotlinx.serialization.json.Json

/**
 * 阿里云 EMAS 推送的回调（清单里注册的 receiver，跑在 App 的主进程里）。和长连接那条路收到的是同一套 [PushNotice]，
 * 界面只认 [PushEvents]，不关心是从哪条路来的。
 *
 * - onMessage：透传消息。服务器只拿它发「数据变了」「我是谁变了」这两种不弹通知的信号
 * - onNotification：通知到了（新消息、审核提醒、还款提醒）。交给界面去刷新角标和聊天记录，
 *   系统通知也在这里自己弹（[PushNotifications]，和长连接那条路是同一段）：App 在前台、正开着这个会话的不弹
 * - showNotificationNow：SDK 弹系统通知之前问一句，这里一律不让它弹（原因见那里）
 * - onNotificationOpened：点了 SDK 弹的通知（控制台直接推的那种）。带会话 id 的，把主页面拉起来并打开那个会话
 *
 * 回调在 SDK 的线程上，别在这里做耗时的事
 */
class EmasMessageReceiver : MessageReceiver() {

    private val json = Json { ignoreUnknownKeys = true }

    override fun onMessage(context: Context, message: CPushMessage) {
        val notice = runCatching { json.decodeFromString<PushNotice>(message.content) }.getOrNull() ?: return
        AppLog.d("emas", "message: type=${notice.type} me=${notice.me}")
        PushEvents.notices.tryEmit(notice)
    }

    override fun onNotification(context: Context, title: String?, summary: String?, extraMap: Map<String, String>?) {
        val notice = PushNotice(
            title = title.orEmpty(),
            content = summary.orEmpty(),
            conversationId = extraMap?.get(EXTRA_CONVERSATION),
        )
        AppLog.d("emas", "notice: conversation=${notice.conversationId} foreground=${MainActivity.foreground}")
        // 界面照常刷新（角标、正开着的聊天记录）。App 没开着的时候界面还没组起来，发了也没人收，不要紧
        PushEvents.notices.tryEmit(notice)
        // 系统通知由这里自己弹（SDK 那边不让它弹，见 showNotificationNow）。正开着这个会话的不用弹，页面自己会刷新
        if (!viewing(notice)) PushNotifications.show(context, notice)
    }

    /**
     * SDK 弹系统通知之前问一句：一律不让它弹，改由 [onNotification] 用 PushNotifications 自己弹。
     * SDK 弹的那条：点开要先绕它的中转页，通知 id 也是它定的，App 里打开这个会话之后没法把它清掉。
     * 自己弹的用的就是长连接那套：渠道、点开进会话、同一个会话顶掉旧的、打开会话后清掉
     */
    override fun showNotificationNow(context: Context, map: Map<String, String>): Boolean = false

    override fun onNotificationOpened(context: Context, title: String?, summary: String?, extraMap: Map<String, String>?) {
        val conversationId = extraMap?.get(EXTRA_CONVERSATION)?.toLongOrNull()
        AppLog.d("emas", "notice opened, conversation=$conversationId")
        // 无论是否带会话 ID（包括审核提醒、还款提醒），都把主界面拉到前台；会话跳转交由 MainActivity.handleIntent 统一校验与消费
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_NONCE, MainActivity.intentNonce)
            if (conversationId != null && conversationId > 0L) {
                putExtra(MainActivity.EXTRA_CONVERSATION_ID, conversationId)
            }
        }
        runCatching { context.startActivity(intent) }
    }

    /** 用户在通知栏把通知划掉了：没有要跟着做的事（接口要求实现这个回调） */
    override fun onNotificationRemoved(context: Context, messageId: String?) = Unit

    /** App 在前台、正开着这个会话看：页面自己会刷新，不用再弹系统通知 */
    private fun viewing(notice: PushNotice): Boolean = MainActivity.foreground &&
        notice.conversationId?.toLongOrNull()?.let { it == PushEvents.visibleConversation.value } == true

    private companion object {
        /** 服务端推送时放在扩展参数里的会话 id（和 PushService 的 clickData 约定一致） */
        const val EXTRA_CONVERSATION = "conversationId"
    }
}
