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
    /** 深色模式偏好：null=未设置 */
    fun readDarkTheme(): Boolean?
    fun writeDarkTheme(value: Boolean)
}
