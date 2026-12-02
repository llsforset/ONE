package com.lensen.one.data

import android.content.Context
import android.content.SharedPreferences

actual class TokenStore actual constructor() {

    private val prefs: SharedPreferences =
        applicationContext.getSharedPreferences("one_session", Context.MODE_PRIVATE)

    actual fun read(): StoredSession? {
        val access = prefs.getString(KEY_ACCESS, null) ?: return null
        val refresh = prefs.getString(KEY_REFRESH, null) ?: return null
        val baseUrl = prefs.getString(KEY_BASE_URL, null) ?: return null
        return StoredSession(access, refresh, baseUrl)
    }

    actual fun write(session: StoredSession) {
        prefs.edit()
            .putString(KEY_ACCESS, session.accessToken)
            .putString(KEY_REFRESH, session.refreshToken)
            .putString(KEY_BASE_URL, session.baseUrl)
            .apply()
    }

    /** 只清会话；深色模式等本机偏好保留 */
    actual fun clear() {
        prefs.edit()
            .remove(KEY_ACCESS)
            .remove(KEY_REFRESH)
            .remove(KEY_BASE_URL)
            .apply()
    }

    actual fun readDarkTheme(): Boolean? {
        if (!prefs.contains(KEY_DARK)) return null
        return prefs.getBoolean(KEY_DARK, false)
    }

    actual fun writeDarkTheme(value: Boolean) {
        prefs.edit().putBoolean(KEY_DARK, value).apply()
    }

    companion object {
        private const val KEY_ACCESS = "access"
        private const val KEY_REFRESH = "refresh"
        private const val KEY_BASE_URL = "baseUrl"
        private const val KEY_DARK = "darkTheme"

        /** Android Application 上下文，由 MainActivity 注入 */
        @Volatile
        lateinit var applicationContext: Context
    }
}
