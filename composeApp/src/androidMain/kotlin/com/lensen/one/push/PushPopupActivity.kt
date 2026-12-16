package com.lensen.one.push

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.alibaba.sdk.android.push.AndroidPopupActivity

/**
 * 厂商通道的通知被点了先进这里（阿里云 SDK 要的「辅助弹窗」中转页）。
 * SDK 解析完广播给 [EmasMessageReceiver.onNotificationOpened] 负责拉起主界面；
 * 这里加兜底定时结束，避免透明页面滞留导致屏幕看起来卡死。
 */
class PushPopupActivity : AndroidPopupActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val autoFinish = Runnable { if (!isFinishing) finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scheduleAutoFinish()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        scheduleAutoFinish()
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoFinish)
        super.onDestroy()
    }

    private fun scheduleAutoFinish() {
        handler.removeCallbacks(autoFinish)
        handler.postDelayed(autoFinish, 1_500L)
    }
}
