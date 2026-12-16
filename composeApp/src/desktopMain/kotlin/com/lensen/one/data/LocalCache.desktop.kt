package com.lensen.one.data

import java.util.concurrent.ConcurrentHashMap

/** 桌面端内存实现（V1 仅 Android 发布）。同一个名字的实例共用一份，线程安全 */
private val localStores = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()

actual class LocalCache actual constructor(name: String) {

    private val store = localStores.computeIfAbsent(name) { ConcurrentHashMap() }

    actual fun read(key: String): String? = store[key]

    actual fun write(key: String, value: String) {
        store[key] = value
    }

    actual fun clear() {
        store.clear()
    }
}
