package com.lensen.one.data

import androidx.compose.ui.graphics.ImageBitmap
import org.jetbrains.compose.resources.decodeToImageBitmap

/** Web 端（V1 仅 Android 发布）：不压缩，原图发出去，宽高不知道 */
actual fun compressForChat(bytes: ByteArray): CompressedImage? = CompressedImage(bytes, 0, 0)

/** Web 端：整张解码，不缩小 */
actual suspend fun decodeImageScaled(bytes: ByteArray, maxDim: Int): ImageBitmap? =
    try {
        bytes.decodeToImageBitmap()
    } catch (e: Exception) {
        null
    }
