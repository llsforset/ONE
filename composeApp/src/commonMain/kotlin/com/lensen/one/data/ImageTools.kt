package com.lensen.one.data

import androidx.compose.ui.graphics.ImageBitmap

/** 压好的聊天图片：字节 + 像素宽高 */
class CompressedImage(val bytes: ByteArray, val width: Int, val height: Int)

/**
 * 发图之前先压小：长边不超过 1600 像素、转成 jpg。
 * 相册里的照片、相机拍出来的原图动辄好几 MB，直接传又慢又费流量，服务端也只收 5MB 以内的图片。
 * 压不了（格式不认识之类）返回 null，调用方按「发送失败」处理
 */
expect fun compressForChat(bytes: ByteArray): CompressedImage?

/** 解码成可以显示的位图；长边超过 maxDim 的按比例缩小（聊天里不用看原图，省内存）。解不了返回 null */
expect suspend fun decodeImageScaled(bytes: ByteArray, maxDim: Int): ImageBitmap?

/** 缩小倍数（只取 2 的整数次幂）：保留足够像素给后续双线性缩放到 maxDim（避免 4000px 被直接采成 1000px 变糊） */
fun sampleSizeFor(longest: Int, maxDim: Int): Int {
    if (maxDim <= 0) return 1
    var sample = 1
    while (longest / (sample * 2) >= maxDim) sample *= 2
    return sample
}
