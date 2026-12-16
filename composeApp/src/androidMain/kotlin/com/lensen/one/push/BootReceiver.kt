package com.lensen.one.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lensen.one.data.TokenStore
import com.lensen.one.data.currentAccount

/**
 * 手机开机、App 覆盖安装完成之后：登录过就把推送连上（否则要等用户点开 App 才有通知）。
 * 按这个账号的设置走：阿里云推送是替 App 把设备注册上、绑到当前账号，自建长连接是拉起前台服务（见 PushMode）
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val store = TokenStore()
        if (store.read() == null) return
        val member = store.currentAccount()?.member
        PushMode.apply(
            memberId = member?.id,
            pushAlias = member?.pushAlias,
            sse = member?.pushSse == true,
            serverEmas = member?.emasPush == true,
            boot = goAsync(),
        )
    }
}
