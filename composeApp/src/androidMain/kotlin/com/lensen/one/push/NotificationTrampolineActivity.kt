package com.lensen.one.push

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.lensen.one.MainActivity
import com.lensen.one.data.PushEvents

/**
 * 内部通知跳转中转页（android:exported="false"）。
 * 由 Android 系统直接保证第三方应用无法启动，且 PendingIntent 跨进程存活（杀进程后点旧通知仍能准确跳入目标会话）。
 */
class NotificationTrampolineActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val conversationId = intent?.getLongExtra(MainActivity.EXTRA_CONVERSATION_ID, 0L) ?: 0L
        if (conversationId > 0L) {
            PushEvents.openConversation.value = conversationId
        }
        val launch = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        runCatching { startActivity(launch) }
        finish()
    }
}
