package com.lensen.one.data

actual object ApkInstaller {
    actual suspend fun downloadAndInstall(url: String, expectedSha256: String?) {
        // Web 端占位：V1 仅 Android 发布
    }
}
