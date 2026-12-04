package com.lensen.one

import android.app.Application
import com.lensen.one.data.TokenStore

/**
 * 自定义 Application：把全局上下文交给 TokenStore。
 * 长连接服务可能在 Activity 之前就跑起来（手机开机自启、App 覆盖安装之后），不能等 MainActivity 来设
 */
class OneApp : Application() {
    override fun onCreate() {
        super.onCreate()
        TokenStore.applicationContext = applicationContext
    }
}
