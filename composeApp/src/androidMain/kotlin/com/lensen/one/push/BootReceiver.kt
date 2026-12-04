package com.lensen.one.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lensen.one.data.TokenStore

/** 手机开机、App 覆盖安装完成之后：登录过就把长连接服务拉起来（否则要等用户点开 App 才有通知） */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (TokenStore().read() != null) PushConnectionService.start(context)
    }
}
