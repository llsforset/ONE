package com.lensen.one.data

/** 应用内更新：流式下载 APK 并经完整性、包名、签名与防降级校验后触发系统安装（Android）；其他端为占位 */
expect object ApkInstaller {
    suspend fun downloadAndInstall(url: String, expectedSha256: String? = null)
}

/** 应用元信息（版本比较用） */
object AppMeta {
    const val VERSION_CODE = 15
    const val VERSION_NAME = "1.1.11"
}
