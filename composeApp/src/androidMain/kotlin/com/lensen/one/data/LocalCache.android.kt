package com.lensen.one.data

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.Executors

actual class LocalCache actual constructor(name: String) {

    // 一个名字一个文件：clear() 只清自己这一份，别的名字的存储不受影响。
    // 使用 SessionCipher（Android Keystore AES-256-GCM）透明加密，避免聊天缓存明文落盘。
    // 配合进程内内存缓存 + 后台串行加密写盘，避免切页签或轮询角标时在主线程触发 Keystore Binder IPC 卡顿。
    private val prefs: SharedPreferences =
        TokenStore.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val lock = Any()
    private val memory = HashMap<String, String?>()
    private var generation = 0L

    actual fun read(key: String): String? {
        val gen: Long
        val raw: String?
        synchronized(lock) {
            if (memory.containsKey(key)) return memory[key]
            gen = generation
            raw = prefs.getString(key, null)
        }
        val plain = raw?.let {
            when (val res = SessionCipher.decryptStrict(it)) {
                is DecryptResult.Ok -> res.plain
                is DecryptResult.Failed -> null
            }
        }
        synchronized(lock) {
            if (generation != gen) return memory[key]
            if (!memory.containsKey(key)) memory[key] = plain
            return memory[key]
        }
    }

    actual fun write(key: String, value: String) {
        val gen = synchronized(lock) {
            memory[key] = value
            generation
        }
        writer.execute {
            val encoded = SessionCipher.encryptStrict(value) ?: return@execute
            synchronized(lock) {
                if (generation == gen && memory[key] == value) {
                    prefs.edit().putString(key, encoded).apply()
                }
            }
        }
    }

    actual fun clear() {
        synchronized(lock) {
            memory.clear()
            generation++
            prefs.edit().clear().apply()
        }
    }

    private companion object {
        val writer = Executors.newSingleThreadExecutor { r ->
            Thread(r, "one-cache-io").apply { isDaemon = true }
        }
    }
}
