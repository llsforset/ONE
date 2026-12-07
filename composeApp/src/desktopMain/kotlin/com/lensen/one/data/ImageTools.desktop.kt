package com.lensen.one.data

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/** 桌面端（JVM）：用 ImageIO 压缩 / 解码。Web 端发送图片是占位实现，不依赖这里 */
actual fun compressForChat(bytes: ByteArray): CompressedImage? {
    return try {
        val image = ImageIO.read(ByteArrayInputStream(bytes)) ?: return null
        val longest = maxOf(image.width, image.height)
        val ratio = if (longest > CHAT_IMAGE_MAX) CHAT_IMAGE_MAX.toFloat() / longest else 1f
        val w = (image.width * ratio).toInt().coerceAtLeast(1)
        val h = (image.height * ratio).toInt().coerceAtLeast(1)
        // jpg 不带透明：透明的 png 直接存会变成黑底，先垫一层白的
        val rgb = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = rgb.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.color = java.awt.Color.WHITE
        g.fillRect(0, 0, w, h)
        g.drawImage(image, 0, 0, w, h, null)
        g.dispose()
        val out = ByteArrayOutputStream()
        ImageIO.write(rgb, "jpg", out)
        CompressedImage(out.toByteArray(), w, h)
    } catch (e: Exception) {
        null
    }
}

actual suspend fun decodeImageScaled(bytes: ByteArray, maxDim: Int): ImageBitmap? = withContext(Dispatchers.Default) {
    try {
        val image = ImageIO.read(ByteArrayInputStream(bytes)) ?: return@withContext null
        val longest = maxOf(image.width, image.height)
        if (longest <= maxDim) {
            image.toComposeImageBitmap()
        } else {
            val ratio = maxDim.toFloat() / longest
            val w = (image.width * ratio).toInt().coerceAtLeast(1)
            val h = (image.height * ratio).toInt().coerceAtLeast(1)
            val scaled = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
            val g = scaled.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.drawImage(image, 0, 0, w, h, null)
            g.dispose()
            scaled.toComposeImageBitmap()
        }
    } catch (e: Exception) {
        null
    }
}

private const val CHAT_IMAGE_MAX = 1600
