package com.lensen.one.data

import com.lensen.one.push.PushConnectionService
import com.lensen.one.push.PushNotifications

/** 安卓：连接放在前台服务 [PushConnectionService] 里维持 */
actual object PushManager {
    /** 在假界面里：这时谁调用 onLoggedIn 都不连（回到真界面时 onLoggedIn 会把它清掉） */
    var silenced = false
        private set

    actual fun onLoggedIn() {
        silenced = false
        // 已经退出登录了就不启动
        if (TokenStore().read() == null) return
        PushConnectionService.start(TokenStore.applicationContext)
    }

    actual fun onLoggedOut() {
        silenced = false
        PushConnectionService.stop(TokenStore.applicationContext)
    }

    actual fun silence() {
        silenced = true
        PushConnectionService.stop(TokenStore.applicationContext)
        PushNotifications.cancelAll(TokenStore.applicationContext)
    }
}
