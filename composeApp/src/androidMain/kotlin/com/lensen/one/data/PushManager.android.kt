package com.lensen.one.data

import com.lensen.one.push.PushConnectionService
import com.lensen.one.push.PushNotifications

/** 安卓：连接放在前台服务 [PushConnectionService] 里维持 */
actual object PushManager {
    actual fun onLoggedIn() {
        // 已经退出登录了就不启动
        if (TokenStore().read() == null) return
        PushConnectionService.start(TokenStore.applicationContext)
    }

    actual fun onLoggedOut() {
        PushConnectionService.stop(TokenStore.applicationContext)
    }
}
