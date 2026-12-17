package com.lensen.one.data

import androidx.compose.runtime.Composable
import java.io.File

/** 桌面：存到「下载」文件夹的 ONE 子目录 */
actual object MediaSaver {
    actual fun saveImage(bytes: ByteArray, fileName: String): String? = try {
        val dir = File(System.getProperty("user.home"), "Downloads/ONE")
        dir.mkdirs()
        File(dir, fileName).writeBytes(bytes)
        null
    } catch (_: Exception) {
        "保存失败，请稍后再试"
    }
}

actual fun hasSaveImagePermission(): Boolean = true

@Composable
actual fun rememberSaveImagePermissionRequest(onResult: (Boolean) -> Unit): () -> Unit = { onResult(true) }
