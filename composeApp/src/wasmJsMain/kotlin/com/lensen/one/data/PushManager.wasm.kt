package com.lensen.one.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Web 端不维持连接、没有系统通知可弹：两条路都不走 */
actual object PushManager {
    private val none = MutableStateFlow(PushPath.NONE)

    actual val path: StateFlow<PushPath> get() = none
    actual val supported: Boolean get() = false

    actual fun onLoggedIn(memberId: Long?, pushAlias: String?, sse: Boolean?, serverEmas: Boolean?) = Unit
    actual fun onLoggedOut() = Unit
}
