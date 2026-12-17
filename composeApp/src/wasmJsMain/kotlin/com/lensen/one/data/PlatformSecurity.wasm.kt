package com.lensen.one.data

import kotlin.time.Clock

private fun jsRandomByte(): Int =
    js("(() => { const a = new Uint8Array(1); crypto.getRandomValues(a); return a[0]; })()")

internal actual fun secureRandomBytes(size: Int): ByteArray = ByteArray(size) { jsRandomByte().toByte() }

internal actual fun monotonicMillis(): Long = Clock.System.now().toEpochMilliseconds()

internal actual fun enableRecentsProtection() = Unit

internal actual fun setScreenSecure(secure: Boolean) = Unit

internal actual fun cancelAllNotifications() = Unit

internal actual fun copySensitiveText(text: String): Boolean = false
