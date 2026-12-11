package com.lensen.one.data

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
actual fun rememberImagePicker(
    onPicked: (bytes: ByteArray, mime: String, fileName: String) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            // 读图在后台线程进行，避免大图卡住界面
            scope.launch(Dispatchers.IO) {
                val bytes = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }.getOrNull() ?: return@launch
                val mime = context.contentResolver.getType(uri)?.lowercase() ?: "image/jpeg"
                val name = "shot_${System.currentTimeMillis()}.${imageExtOf(mime)}"
                withContext(Dispatchers.Main) { onPicked(bytes, mime, name) }
            }
        }
    }
    return {
        launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
}

@Composable
actual fun rememberMultiImagePicker(
    maxItems: Int,
    onPicked: (List<PickedImage>) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 这个合同要求 maxItems 大于 1；有的系统相册不支持限定张数，会多选回来，由调用方截掉
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = maxOf(2, maxItems))
    ) { uris ->
        if (uris.isNotEmpty()) {
            // 读图在后台线程进行，避免大图卡住界面
            scope.launch(Dispatchers.IO) {
                val stamp = System.currentTimeMillis()
                val picked = uris.mapIndexedNotNull { index, uri ->
                    val bytes = runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull() ?: return@mapIndexedNotNull null
                    val mime = context.contentResolver.getType(uri)?.lowercase() ?: "image/jpeg"
                    // 同一次选的几张同一个毫秒：文件名里带上序号，免得重名
                    PickedImage(bytes, mime, "shot_${stamp}_$index.${imageExtOf(mime)}")
                }
                withContext(Dispatchers.Main) { onPicked(picked) }
            }
        }
    }
    return {
        launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
}

/** 相册选择器返回的地址末段是媒体编号，没有扩展名；按图片类型生成带扩展名的文件名 */
private fun imageExtOf(mime: String): String = when (mime) {
    "image/png" -> "png"
    "image/webp" -> "webp"
    else -> "jpg"
}
