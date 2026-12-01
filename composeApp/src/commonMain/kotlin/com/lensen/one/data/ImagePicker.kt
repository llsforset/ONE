package com.lensen.one.data

import androidx.compose.runtime.Composable

/**
 * 图片选择器（截图凭证）：返回一个「触发选择」的 lambda，
 * 选中后回调 图片字节 + MIME 类型 + 文件名。Android 用系统相册选择器；桌面/Web 为占位实现。
 */
@Composable
expect fun rememberImagePicker(onPicked: (bytes: ByteArray, mime: String, fileName: String) -> Unit): () -> Unit
