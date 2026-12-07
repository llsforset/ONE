package com.lensen.one.data

/** Web 端不维持长连接（没有系统通知可弹） */
actual object PushManager {
    actual fun onLoggedIn() = Unit
    actual fun onLoggedOut() = Unit
    actual fun silence() = Unit
}
