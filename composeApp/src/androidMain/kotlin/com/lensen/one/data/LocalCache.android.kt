package com.lensen.one.data

import android.content.Context
import android.content.SharedPreferences

actual class LocalCache actual constructor(name: String) {

    // 一个名字一个文件：clear() 只清自己这一份，别的名字的存储不受影响。
    // 使用 SessionCipher（Android Keystore AES-256-GCM）透明加密，避免聊天缓存明文落盘。
    private val prefs: SharedPreferences =
        TokenStore.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    actual fun read(key: String): String? {
        val raw = prefs.getString(key, null) ?: return null
        return when (val res = SessionCipher.decryptStrict(raw)) {
            is DecryptResult.Ok -> res.plain
            is DecryptResult.Failed -> null
        }
    }

    actual fun write(key: String, value: String) {
        val encoded = SessionCipher.encryptStrict(value) ?: return
        prefs.edit().putString(key, encoded).apply()
    }

    actual fun clear() {
        prefs.edit().clear().apply()
    }
}
