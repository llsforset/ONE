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

    actual fun readThemeMode(): String? {
        prefs.getString(KEY_THEME, null)?.let { return it }
        // 旧版只存过「深色模式」开关：动过开关的沿用当时的取值，没动过的跟随系统
        if (prefs.contains(KEY_DARK_LEGACY)) return if (prefs.getBoolean(KEY_DARK_LEGACY, false)) "DARK" else "LIGHT"
        return null
    }

    actual fun writeThemeMode(mode: String) {
        prefs.edit().putString(KEY_THEME, mode).remove(KEY_DARK_LEGACY).apply()
    }

    actual fun readFontScale(): Float? =
        if (prefs.contains(KEY_FONT_SCALE)) prefs.getFloat(KEY_FONT_SCALE, 1f) else null

    actual fun writeFontScale(scale: Float) {
        prefs.edit().putFloat(KEY_FONT_SCALE, scale).apply()
    }

    companion object {
        private const val KEY_ACCESS = "access"
        private const val KEY_REFRESH = "refresh"
        private const val KEY_BASE_URL = "baseUrl"
        private const val KEY_THEME = "themeMode"
        private const val KEY_FONT_SCALE = "fontScale"
        private const val KEY_DARK_LEGACY = "darkTheme"

        /** Android Application 上下文，由 MainActivity 注入 */
        @Volatile
        lateinit var applicationContext: Context
    }
}
