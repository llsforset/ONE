package com.lensen.one.data

actual object ApkInstaller {
    actual suspend fun downloadAndInstall(url: String, expectedSha256: String?) {
        // 桌面端占位：V1 仅 Android 发布
    }
}
