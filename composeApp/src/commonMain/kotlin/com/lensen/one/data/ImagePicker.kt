package com.lensen.one.data

import androidx.compose.runtime.Composable

/**
 * 图片选择器（截图凭证）：返回一个「触发选择」的 lambda，
 * 选中后回调 图片字节 + MIME 类型 + 文件名。Android 用系统相册选择器；桌面/Web 为占位实现。
 */
@Composable
expect fun rememberImagePicker(onPicked: (bytes: ByteArray, mime: String, fileName: String) -> Unit): () -> Unit

/**
 * 全屏的拍照页（像微信聊天里的「拍摄」）：一打开就是取景框，按一下快门这张照片就直接交给 onPhoto，
 * 没有预览和确认那一步。左上角的 ✕（或返回键）关掉它，什么都不发。
 * 这台设备用不了的时候回调 onUnavailable（带一句原因，给用户看），页面自己关掉。
 * 安卓是应用内的相机；桌面 / Web 没接摄像头，是一页说明
 */
@Composable
expect fun CameraCapture(
    onPhoto: (ByteArray) -> Unit,
    onClose: () -> Unit,
    onUnavailable: (reason: String) -> Unit = {},
)
