package com.lensen.one.data

import androidx.compose.runtime.Composable

/** 从相册里选出来的一张图：字节 + MIME 类型 + 文件名 */
class PickedImage(val bytes: ByteArray, val mime: String, val fileName: String)

/**
 * 图片选择器（一次一张，聊天相册在用）：返回一个「触发选择」的 lambda，
 * 选中后回调 图片字节 + MIME 类型 + 文件名。Android 用系统相册选择器；桌面/Web 为占位实现。
 */
@Composable
expect fun rememberImagePicker(onPicked: (bytes: ByteArray, mime: String, fileName: String) -> Unit): () -> Unit

/**
 * 一次能选多张的图片选择器（账单材料用）：返回一个「触发选择」的 lambda，
 * 选完把这几张一起回调（按选的顺序）。maxItems 是相册里最多让选几张。
 * 安卓是系统相册选择器的多选模式；桌面 / Web 还是占位实现
 */
@Composable
expect fun rememberMultiImagePicker(maxItems: Int, onPicked: (List<PickedImage>) -> Unit): () -> Unit

/**
 * 全屏的拍照页（像微信聊天里的「拍摄」）：一打开就是取景框，按一下快门这张照片就交给 onPhoto。
 * 左上角的 ✕（或返回键）关掉它，什么都不发。
 * 这台设备用不了的时候回调 onUnavailable（带一句原因，给用户看），页面自己关掉。
 * 安卓是应用内的相机；桌面 / Web 没接摄像头，是一页说明
 */
@Composable
expect fun CameraCapture(
    onPhoto: (CompressedImage) -> Unit,
    onClose: () -> Unit,
    onUnavailable: (reason: String) -> Unit = {},
)
