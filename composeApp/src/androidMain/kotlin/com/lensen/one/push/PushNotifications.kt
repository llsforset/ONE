package com.lensen.one.push

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.lensen.one.MainActivity
import com.lensen.one.R
import com.lensen.one.data.DecoyBackend
import com.lensen.one.data.PushNotice
import java.util.concurrent.atomic.AtomicInteger

/**
 * 系统通知。两条渠道：「消息通知」有声音和横幅；常驻的连接通知不吵（低优先级、不出角标）。
 * 文字由服务端给，通知只提示「谁发来消息」，不带聊天内容。
 */
object PushNotifications {

    const val CHANNEL_NOTICE = "notice"
    const val CHANNEL_STATUS = "connection"

    /** 常驻的连接通知的 id */
    const val ID_ONGOING = 1

    /** 会话通知 = 10000 + 会话 id（同一个会话的新通知盖掉旧的）；不带会话的通知从 1000000 起各用各的 */
    private const val ID_CONVERSATION_BASE = 10_000L
    private const val ID_PLAIN_BASE = 1_000_000
    private val plainIds = AtomicInteger()

    fun ensureChannels(context: Context) {
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_NOTICE, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName("消息通知")
                .setDescription("新消息、审核提醒、还款提醒")
                .build(),
        )
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_STATUS, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("消息通知服务")
                .setDescription("常驻通知，表示 ONE 正在和服务器保持连接；关掉会收不到新消息")
                .setShowBadge(false)
                .build(),
        )
    }

    /** 点常驻通知 = 打开 App */
    fun openAppIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /**
     * 弹一条通知。带会话 id 的点开直接进那个会话。
     * 用户没给通知权限（或在系统设置里关了）就发不出来——App 内的角标和聊天记录照常刷新。
     */
    @SuppressLint("MissingPermission") // 通知权限在下面判断过才发
    fun show(context: Context, notice: PushNotice) {
        val manager = NotificationManagerCompat.from(context)
        val granted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!granted || !manager.areNotificationsEnabled()) return

        val conversationId = notice.conversationId?.toLongOrNull()
        // 经非导出 NotificationTrampolineActivity 跳转：跨进程存活且第三方应用无法伪造拉起
        val open = Intent(context, NotificationTrampolineActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (conversationId != null && conversationId > 0L) {
                putExtra(MainActivity.EXTRA_CONVERSATION_ID, conversationId)
                // 每个会话一个独立的 PendingIntent：这个通知里的会话 id 不会被别的会话的通知顶掉
                data = Uri.parse("one://conversation/$conversationId")
            }
        }
        val id = if (conversationId != null) conversationIdOf(conversationId) else ID_PLAIN_BASE + plainIds.incrementAndGet()
        val pending = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // 假界面（阴阳模式）下统一脱敏，避免弹出真实发件人姓名或「账单（人物 · 渠道 · ¥金额）」露馅
        val inDecoy = DecoyBackend.active
        val title = if (inDecoy) "ONE 新消息" else notice.title
        val content = if (inDecoy) "你有一条新消息" else notice.content
        val notification = NotificationCompat.Builder(context, CHANNEL_NOTICE)
            .setSmallIcon(R.drawable.ic_stat_one)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(pending)
            .build()
        manager.notify(id, notification)
    }

    /** 这个会话已经在 App 里打开了：它在通知栏里的那条不用留着了 */
    fun cancelConversation(context: Context, conversationId: Long) {
        NotificationManagerCompat.from(context).cancel(conversationIdOf(conversationId))
    }

    /** 清掉这个 App 弹过的所有通知（进阴阳界面的时候：真消息的通知不能留在通知栏里） */
    fun cancelAll(context: Context) {
        NotificationManagerCompat.from(context).cancelAll()
    }

    private fun conversationIdOf(conversationId: Long): Int = ((ID_CONVERSATION_BASE + conversationId) and 0x7FFFFFFF).toInt()
}
