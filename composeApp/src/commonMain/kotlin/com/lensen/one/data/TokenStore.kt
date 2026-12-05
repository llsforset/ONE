package com.lensen.one.data

data class StoredSession(
    val accessToken: String,
    val refreshToken: String,
    val baseUrl: String,
)

/** 会话令牌本地存储：Android 用 SharedPreferences，桌面/Web 为内存实现 */
expect class TokenStore() {
    fun read(): StoredSession?
    fun write(session: StoredSession)
    fun clear()
    /** 主题模式：SYSTEM=跟随系统 / LIGHT / DARK；null = 没设置过（按跟随系统） */
    fun readThemeMode(): String?
    fun writeThemeMode(mode: String)
    /** 字体大小（本机偏好）：1 = 默认；null = 没调过 */
    fun readFontScale(): Float?
    fun writeFontScale(scale: Float)
}
