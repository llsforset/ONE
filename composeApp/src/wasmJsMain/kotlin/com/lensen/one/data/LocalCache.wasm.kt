package com.lensen.one.data

/** Web 端内存实现（V1 仅 Android 发布）。同一个名字的实例共用一份 */
private val localStores = mutableMapOf<String, MutableMap<String, String>>()

actual class LocalCache actual constructor(name: String) {

    private val store = localStores.getOrPut(name) { mutableMapOf() }

    actual fun read(key: String): String? = store[key]

    actual fun write(key: String, value: String) {
        store[key] = value
    }

    actual fun clear() {
        store.clear()
    }
}
