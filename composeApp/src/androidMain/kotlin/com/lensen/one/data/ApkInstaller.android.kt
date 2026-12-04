package com.lensen.one.data

import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

actual object ApkInstaller {
    actual fun install(bytes: ByteArray) {
        val ctx = TokenStore.applicationContext
        val dir = File(ctx.cacheDir, "apk").apply { mkdirs() }
        val file = File(dir, "update.apk")
        file.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
        ctx.startActivity(intent)
    }
}
