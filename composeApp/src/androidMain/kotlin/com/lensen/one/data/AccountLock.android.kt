package com.lensen.one.data

/** 全进程共用的一把锁：界面和长连接服务各有各的 TokenStore，改登录态都要经过它 */
private val accountLock = Any()

internal actual fun <T> withAccountLock(block: () -> T): T = synchronized(accountLock, block)
