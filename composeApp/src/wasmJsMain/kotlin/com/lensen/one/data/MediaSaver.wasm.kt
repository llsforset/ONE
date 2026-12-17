package com.lensen.one.data

import androidx.compose.runtime.Composable

actual object MediaSaver {
    actual fun saveImage(bytes: ByteArray, fileName: String): String? = "Web 端暂不支持保存到本地"
}

actual fun hasSaveImagePermission(): Boolean = true

@Composable
actual fun rememberSaveImagePermissionRequest(onResult: (Boolean) -> Unit): () -> Unit = { onResult(true) }
