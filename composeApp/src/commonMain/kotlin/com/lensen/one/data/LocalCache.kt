package com.lensen.one.data

/**
 * 本地键值存储（会话列表、聊天记录等），内容按账号加前缀隔离。
 * name 是这份存储的名字：同名的共用一份，clear() 会一起清；不同名的互不相干。
 * Android 落应用私有目录的 SharedPreferences（一个名字一个文件），桌面/Web 为内存实现。
 */
expect class LocalCache(name: String = "one_cache") {
    fun read(key: String): String?
    fun write(key: String, value: String)
    fun clear()
}
