package com.lensen.one.data

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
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

internal actual fun copySensitiveText(text: String): Boolean = runCatching {
    val cm = TokenStore.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return false
    val clip = ClipData.newPlainText("chat", text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    cm.setPrimaryClip(clip)
    true
}.getOrDefault(false)
