package com.lensen.one.data

/** 本次更新的安装方式（根据服务端返回的包名与签名指纹对比当前已装应用） */
enum class InstallMode {
    /** 同包名同签名：直接覆盖安装 */
    OVERWRITE,

    /** 不同包名：会在设备上安装成新的独立应用，旧应用需手动删除 */
    NEW_PACKAGE,

    /** 同包名但更换了正式签名：Android 不允许直接覆盖，需先经浏览器下载，再卸载旧应用后安装 */
    NEW_SIGNATURE,
}

/** 安装包下载与校验阶段（用于给用户即时进度反馈） */
sealed interface UpdateProgress {
    data object Connecting : UpdateProgress
    data class Downloading(val bytesRead: Long, val totalBytes: Long) : UpdateProgress
    data object Verifying : UpdateProgress
    data object Launching : UpdateProgress
}

/** 应用内更新：流式下载 APK 并经完整性、包名、签名与防降级校验后触发系统安装（Android）；其他端为占位 */
expect object ApkInstaller {
    /** 判断目标版本相对当前已装应用是否为覆盖更新 */
    fun installModeFor(targetPackage: String?, targetSigningSha256: String?): InstallMode

    /** 用系统浏览器打开下载地址（用于换签名无法直接覆盖时的下载） */
    fun openInBrowser(url: String)

    suspend fun downloadAndInstall(
        url: String,
        expectedSha256: String? = null,
        expectedPackageName: String? = null,
        expectedSigningSha256: String? = null,
        onProgress: (UpdateProgress) -> Unit = {},
    )
}

/** 应用元信息（版本比较用） */
object AppMeta {
    const val VERSION_CODE = 17
    const val VERSION_NAME = "1.1.12-fix"
}
