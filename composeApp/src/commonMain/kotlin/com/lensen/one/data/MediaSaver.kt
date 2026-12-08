package com.lensen.one.data

/**
 * 把一张图存到本地（账单的材料截图「保存到相册」）。
 * 返回失败的原因；成功返回 null。Android 存进系统相册的 Pictures/ONE；桌面存到「下载」文件夹；Web 是占位
 */
expect object MediaSaver {
    fun saveImage(bytes: ByteArray, fileName: String): String?
}

/** 看文件头判断是什么图：PNG / JPEG / WebP / GIF，认不出来按 JPEG 算 */
fun imageMimeOf(bytes: ByteArray): String = when {
    bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() -> "image/png"
    bytes.size >= 12 && bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() -> "image/webp"
    bytes.size >= 6 && bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() -> "image/gif"
    else -> "image/jpeg"
}

/** 上面那种图对应的扩展名（不含点） */
fun imageExtensionOf(bytes: ByteArray): String = imageMimeOf(bytes).substringAfter('/').let {
    if (it == "jpeg") "jpg" else it
}
