package com.lensen.one.data

/**
 * 本地缓存存储（会话列表、聊天记录等），内容按账号加前缀隔离。
 * Android 落应用私有目录的 SharedPreferences，桌面/Web 为内存实现。
 */
expect class LocalCache() {
    fun read(key: String): String?
    fun write(key: String, value: String)
    fun clear()
}
