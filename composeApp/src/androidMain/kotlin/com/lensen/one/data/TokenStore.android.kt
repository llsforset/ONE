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

    actual fun readChatFontScale(): Float? =
        if (prefs.contains(KEY_CHAT_FONT_SCALE)) prefs.getFloat(KEY_CHAT_FONT_SCALE, 1f) else null

    // 传 null = 改回跟随全局：把这一项删掉
    actual fun writeChatFontScale(scale: Float?) =
        prefs.edit().apply { if (scale == null) remove(KEY_CHAT_FONT_SCALE) else putFloat(KEY_CHAT_FONT_SCALE, scale) }.apply()

    actual fun readIgnoredUpdateVersion(): Int? =
        if (prefs.contains(KEY_IGNORED_UPDATE)) prefs.getInt(KEY_IGNORED_UPDATE, 0) else null

    actual fun writeIgnoredUpdateVersion(versionCode: Int?) =
        prefs.edit().apply { if (versionCode == null) remove(KEY_IGNORED_UPDATE) else putInt(KEY_IGNORED_UPDATE, versionCode) }.apply()

    actual fun readLockPin(): String? = prefs.getString(KEY_LOCK_PIN, null)

    actual fun writeLockPin(hash: String?) = prefs.edit().putString(KEY_LOCK_PIN, hash).apply()

    actual fun readDecoyPin(): String? = prefs.getString(KEY_DECOY_PIN, null)

    actual fun writeDecoyPin(hash: String?) = prefs.edit().putString(KEY_DECOY_PIN, hash).apply()

    actual fun readBioUnlock(): Boolean = prefs.getBoolean(KEY_BIO_UNLOCK, false)

    actual fun writeBioUnlock(enabled: Boolean) = prefs.edit().putBoolean(KEY_BIO_UNLOCK, enabled).apply()

    actual fun readDecoySeed(): Long? = if (prefs.contains(KEY_DECOY_SEED)) prefs.getLong(KEY_DECOY_SEED, 0L) else null

    actual fun writeDecoySeed(seed: Long) = prefs.edit().putLong(KEY_DECOY_SEED, seed).apply()

    actual fun readLastVersionCode(): Int? =
        if (prefs.contains(KEY_LAST_VERSION)) prefs.getInt(KEY_LAST_VERSION, 0) else null

    actual fun writeLastVersionCode(code: Int) = prefs.edit().putInt(KEY_LAST_VERSION, code).apply()

    companion object {
        private const val KEY_ACCESS = "access"
        private const val KEY_REFRESH = "refresh"
        private const val KEY_BASE_URL = "baseUrl"
        private const val KEY_THEME = "themeMode"
        private const val KEY_FONT_SCALE = "fontScale"
        private const val KEY_CHAT_FONT_SCALE = "chatFontScale"
        private const val KEY_DARK_LEGACY = "darkTheme"
        private const val KEY_LOCK_PIN = "lockPin"
        private const val KEY_DECOY_PIN = "decoyPin"
        private const val KEY_BIO_UNLOCK = "bioUnlock"
        private const val KEY_DECOY_SEED = "decoySeed"
        private const val KEY_LAST_VERSION = "lastVersion"
        private const val KEY_IGNORED_UPDATE = "ignoredUpdate"

        /** Android Application 上下文，由 MainActivity 注入 */
        @Volatile
        lateinit var applicationContext: Context
    }
}
