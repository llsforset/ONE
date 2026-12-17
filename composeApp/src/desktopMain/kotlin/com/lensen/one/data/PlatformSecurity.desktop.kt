package com.lensen.one.data

import java.security.SecureRandom

private val csprng = SecureRandom()

internal actual fun secureRandomBytes(size: Int): ByteArray = ByteArray(size).also { csprng.nextBytes(it) }

internal actual fun monotonicMillis(): Long = System.nanoTime() / 1_000_000L

internal actual fun enableRecentsProtection() = Unit

internal actual fun setScreenSecure(secure: Boolean) = Unit

internal actual fun cancelAllNotifications() = Unit

internal actual fun copySensitiveText(text: String): Boolean = false
