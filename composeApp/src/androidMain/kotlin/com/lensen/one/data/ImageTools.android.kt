package com.lensen.one.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * 聊天图片发送前的压缩。安卓 9 以上用 ImageDecoder（会按 EXIF 把照片转正），
 * 更老的系统用 BitmapFactory（不处理 EXIF，横着拍的可能躺着）
 */
actual fun compressForChat(bytes: ByteArray): CompressedImage? {
    return try {
        toChatJpeg(decodeForChat(bytes) ?: return null)
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }
}

/**
 * 应用内相机刚拍出来的 JPEG。相机交回的像素是传感器那个方向（多半是横着的），
 * 要转多少度记在 rotationDegrees 里：这里解码后先转正，再按聊天图的大小压好
 */
fun compressShot(bytes: ByteArray, rotationDegrees: Int): CompressedImage? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(maxOf(bounds.outWidth, bounds.outHeight), CHAT_IMAGE_MAX)
        }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val upright = if (rotationDegrees % 360 == 0) {
            raw
        } else {
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(rotationDegrees.toFloat()) }, true)
        }
        toChatJpeg(upright)
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }
}

/** 压到聊天图的大小，存成 jpg（质量 85） */
private fun toChatJpeg(bitmap: Bitmap): CompressedImage? {
    val scaled = scaleDown(bitmap, CHAT_IMAGE_MAX)
    // jpg 不带透明：透明的 png 直接存会变成黑底，先垫一层白的
    val flat = if (scaled.hasAlpha()) flattenOnWhite(scaled) else scaled
    val out = ByteArrayOutputStream()
    return if (flat.compress(Bitmap.CompressFormat.JPEG, 85, out)) {
        CompressedImage(out.toByteArray(), flat.width, flat.height)
    } else {
        null
    }
}

/**
 * 解码成位图：按长边缩小的倍数采样，聊天里几十张图、材料小图都不至于把内存撑爆。
 * 安卓 9 以上用 ImageDecoder：相册照片上记着的旋转方向会转正；它解不了的（动图之类）或者更老的系统退回 BitmapFactory
 */
actual suspend fun decodeImageScaled(bytes: ByteArray, maxDim: Int): ImageBitmap? = withContext(Dispatchers.Default) {
    try {
        val upright = if (Build.VERSION.SDK_INT >= 28) {
            // 按转正之后的长边算（横着拍的照片，转正前后长短边是换过来的）
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                    decoder.setTargetSampleSize(sampleSizeFor(maxOf(info.size.width, info.size.height), maxDim))
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }.getOrNull()
        } else {
            null
        }
        (upright ?: decodeSampled(bytes, maxDim))?.asImageBitmap()
    } catch (e: Exception) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }
}

/** 先只读出宽高，再按长边缩小的倍数采样解码（不看照片上记的旋转方向） */
private fun decodeSampled(bytes: ByteArray, maxDim: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sampleSizeFor(maxOf(bounds.outWidth, bounds.outHeight), maxDim)
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}

/** 先按整数倍粗略缩小再解码，免得为一张几十 MB 的原图占一大块内存 */
private fun decodeForChat(bytes: ByteArray): Bitmap? {
    return if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            decoder.setTargetSampleSize(sampleSizeFor(maxOf(info.size.width, info.size.height), CHAT_IMAGE_MAX))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(maxOf(bounds.outWidth, bounds.outHeight), CHAT_IMAGE_MAX)
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }
}

/** 长边超过 maxDim 的等比缩小到 maxDim；不超的原样返回 */
private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
    val longest = maxOf(bitmap.width, bitmap.height)
    if (longest <= maxDim) return bitmap
    val ratio = maxDim.toFloat() / longest
    return Bitmap.createScaledBitmap(
        bitmap,
        (bitmap.width * ratio).toInt().coerceAtLeast(1),
        (bitmap.height * ratio).toInt().coerceAtLeast(1),
        true,
    )
}

private fun flattenOnWhite(bitmap: Bitmap): Bitmap {
    val base = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(base)
    canvas.drawColor(Color.WHITE)
    canvas.drawBitmap(bitmap, 0f, 0f, null)
    return base
}

/** 发出去的聊天图片长边的像素上限 */
private const val CHAT_IMAGE_MAX = 1600
