package com.lensen.one.data

actual object MediaSaver {
    actual fun saveImage(bytes: ByteArray, fileName: String): String? = "Web 端暂不支持保存到本地"
}
