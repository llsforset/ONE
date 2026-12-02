package com.lensen.one.data

/** Web 端内存实现（V1 仅 Android 发布） */
actual class LocalCache actual constructor() {

    private val store = mutableMapOf<String, String>()

    actual fun read(key: String): String? = store[key]

    actual fun write(key: String, value: String) {
        store[key] = value
    }

    actual fun clear() {
        store.clear()
    }
}
