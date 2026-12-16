package com.lensen.one.data

import android.content.Context
import android.content.SharedPreferences

actual class LocalCache actual constructor(name: String) {

    // 一个名字一个文件：clear() 只清自己这一份，别的名字的存储不受影响
    private val prefs: SharedPreferences =
        TokenStore.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    actual fun read(key: String): String? = prefs.getString(key, null)

    actual fun write(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    actual fun clear() {
        prefs.edit().clear().apply()
    }
}
