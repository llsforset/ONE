package com.lensen.one.data

import android.content.Context
import android.content.SharedPreferences

actual class LocalCache actual constructor() {

    private val prefs: SharedPreferences =
        TokenStore.applicationContext.getSharedPreferences("one_cache", Context.MODE_PRIVATE)

    actual fun read(key: String): String? = prefs.getString(key, null)

    actual fun write(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    actual fun clear() {
        prefs.edit().clear().apply()
    }
}
