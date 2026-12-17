package com.lensen.one.data

import android.os.SystemClock
import com.lensen.one.MainActivity
import com.lensen.one.push.PushNotifications
import java.security.SecureRandom

private val csprng = SecureRandom()

internal actual fun secureRandomBytes(size: Int): ByteArray = ByteArray(size).also { csprng.nextBytes(it) }

internal actual fun monotonicMillis(): Long = SystemClock.elapsedRealtime()

internal actual fun enableRecentsProtection() = MainActivity.enableRecentsProtection()

internal actual fun setScreenSecure(secure: Boolean) = MainActivity.setScreenSecure(secure)

internal actual fun cancelAllNotifications() {
    runCatching { PushNotifications.cancelAll(TokenStore.applicationContext) }
}
