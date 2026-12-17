package com.lensen.one.data

actual object ApkInstaller {
    actual fun installModeFor(targetPackage: String?, targetSigningSha256: String?): InstallMode = InstallMode.OVERWRITE

    actual fun openInBrowser(url: String) {
        // Web 端占位：V1 仅 Android 发布
    }

    actual suspend fun downloadAndInstall(
        url: String,
        expectedSha256: String?,
        expectedPackageName: String?,
        expectedSigningSha256: String?,
        onProgress: (UpdateProgress) -> Unit,
    ) {
        // Web 端占位：V1 仅 Android 发布
    }
}
