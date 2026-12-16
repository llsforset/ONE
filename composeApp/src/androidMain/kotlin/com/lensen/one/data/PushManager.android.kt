package com.lensen.one.data

import com.lensen.one.push.EmasPush
import com.lensen.one.push.PushConnectionService
import com.lensen.one.push.PushMode
import kotlinx.coroutines.flow.StateFlow

/** 本机存着的当前账号（带着它的「我是谁」）；没登录、或者还没拿到过是 null */
internal fun TokenStore.currentAccount(): SavedAccount? {
    val key = currentAccountKey() ?: return null
    return accounts().firstOrNull { it.key == key }
}

/**
 * 安卓：两种实现都在，走哪一条由 [PushMode] 按账号定（阿里云推送，或者自建长连接的前台服务 [PushConnectionService]）。
 * 收到的东西是同一套 [PushNotice]，界面不关心是从哪条路来的
 */
actual object PushManager {
    actual val path: StateFlow<PushPath> get() = PushMode.path

    actual val supported: Boolean get() = true

    actual fun onLoggedIn(memberId: Long?, pushAlias: String?, sse: Boolean?, serverEmas: Boolean?) {
        // 已经退出登录了：两条路都断开（免得设备还绑在上一个账号上，继续收到 TA 的通知）
        val store = TokenStore()
        if (store.read() == null) {
            PushMode.reset()
            return
        }
        // 调用方手上没有「我是谁」的时候（Activity 回到前台、通知权限刚批下来）从本机存的账号资料里找
        val saved = store.currentAccount()?.member
        PushMode.apply(
            memberId = memberId ?: saved?.id,
            pushAlias = pushAlias ?: saved?.pushAlias,
            sse = sse ?: (saved?.pushSse == true),
            serverEmas = serverEmas ?: (saved?.emasPush == true),
        )
    }

    actual fun onLoggedOut() = PushMode.reset()
}
