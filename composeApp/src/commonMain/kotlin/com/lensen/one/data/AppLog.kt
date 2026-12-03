package com.lensen.one.data

import kotlin.concurrent.Volatile

/** 运行日志：只有调试包开启（Android 上输出到 logcat），方便排查线上反馈的加载/请求失败 */
object AppLog {
    @Volatile
    var enabled: Boolean = false

    fun d(tag: String, message: String) {
        if (enabled) println("ONE/$tag: $message")
    }
}
