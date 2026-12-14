package com.lensen.one.data

/** 应用内更新：下载好的 APK 触发系统安装（Android）；其他端为占位 */
expect object ApkInstaller {
    fun install(bytes: ByteArray)
}

/** 应用元信息（版本比较用） */
object AppMeta {
    const val VERSION_CODE = 14
    const val VERSION_NAME = "1.1.10"
}
