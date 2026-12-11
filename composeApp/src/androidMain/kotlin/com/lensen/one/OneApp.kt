package com.lensen.one

import android.app.Application
import android.content.pm.ApplicationInfo
import com.lensen.one.data.AppLog
import com.lensen.one.data.TokenStore
import com.lensen.one.push.EmasPush

/**
 * 自定义 Application：把全局上下文交给 TokenStore、把推送的公共部分准备好（通知渠道）。
 * 长连接服务和推送的回调都可能在 Activity 之前就跑起来（手机开机自启、App 覆盖安装之后），不能等 MainActivity 来设。
 * App 的每个进程都会走一遍这里（主进程 + 阿里云 SDK 自己的通道进程）
 */
class OneApp : Application() {
    override fun onCreate() {
        super.onCreate()
        TokenStore.applicationContext = applicationContext
        // 运行日志在这里就打开（只有调试包）：推送的回调可能在主页面之前就跑，等 MainActivity 来开的话那几行看不到
        AppLog.enabled = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        // 阿里云推送的 SDK 只有在阿里云登记过的那个包才初始化（别的包名注册不了，也没必要让它去连阿里云），
        // 这里按包名自己判断
        EmasPush.init(this)
    }
}
