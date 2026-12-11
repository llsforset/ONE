package com.lensen.one.data

/** Web 是单线程的，用不着锁 */
internal actual fun <T> withAccountLock(block: () -> T): T = block()
