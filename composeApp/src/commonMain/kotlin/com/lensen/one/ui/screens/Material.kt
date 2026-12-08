package com.lensen.one.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lensen.one.data.MediaSaver
import com.lensen.one.data.imageExtensionOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.decodeToImageBitmap

/**
 * 账单的材料截图在各个页面共用的几样东西：表单里的材料位、小图、全屏看图。
 * 材料是「选了就上传」：选完马上传，传成功了小图留在材料位上，可以点开预览、可以撤掉；
 * 保存表单时交给服务端的是上传后的路径。没保存就退出的那份上传没人引用，服务端定时清掉
 */

/** 材料位的状态：没选、上传中、传好了、传失败 */
enum class UploadState { NONE, UPLOADING, DONE, FAILED }

/** 图片字节 → 位图，解码放在后台线程；解不了返回 null */
internal suspend fun decodeImage(bytes: ByteArray): ImageBitmap? =
    withContext(Dispatchers.Default) { runCatching { bytes.decodeToImageBitmap() }.getOrNull() }

/** 存到相册时用的文件名：ONE_<这笔账的 id>_<时间>.jpg / .png */
internal fun savedImageName(recordId: Long?, bytes: ByteArray): String {
    val t = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
    fun Int.two() = if (this < 10) "0$this" else "$this"
    return "ONE_${recordId ?: 0}_${t.year}${t.monthNumber.two()}${t.dayOfMonth.two()}_${t.hour.two()}${t.minute.two()}${t.second.two()}.${imageExtensionOf(bytes)}"
}

/**
 * 表单里的材料位（记一笔、提交账单、改账单共用）：没选时是「选择材料」；选了马上上传——
 * 上传中小图上转圈，传好了小图留在材料位，点小图全屏看，右上角的 × 撤掉。
 * bytes 是本机选的那份（用来显示），path 是上传后服务端给的路径（保存表单时交给服务端）
 */
@Composable
fun MaterialPicker(
    bytes: ByteArray?,
    path: String?,
    state: UploadState,
    onPick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (bytes != null) {
            MaterialThumb(bytes = bytes, state = state, onRemove = onRemove)
            Column {
                Text(
                    when (state) {
                        UploadState.UPLOADING -> "上传中…"
                        UploadState.FAILED -> "上传失败，换一张试试"
                        else -> "已上传 · ${formatSize(bytes.size)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state == UploadState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 没传完（成功或失败）之前不换：免得两次上传撞在一起
                if (state != UploadState.UPLOADING) {
                    TextButton(onClick = onPick, contentPadding = PaddingValues(0.dp)) {
                        Text(if (state == UploadState.FAILED) "重新选择" else "更换")
                    }
                }
            }
        } else {
            OutlinedButton(onClick = onPick) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("选择材料")
            }
        }
    }
}

/** 材料小图（72dp）：点开全屏看，右上角的 × 撤掉；上传中蒙一层转圈，失败蒙一个叹号 */
@Composable
private fun MaterialThumb(bytes: ByteArray, state: UploadState, onRemove: () -> Unit) {
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var broken by remember(bytes) { mutableStateOf(false) }
    var viewing by remember { mutableStateOf(false) }
    LaunchedEffect(bytes) {
        val decoded = decodeImage(bytes)
        if (decoded == null) broken = true else preview = decoded
    }
    // 外面留出右上角 × 的位置
    Box(Modifier.padding(top = 10.dp, end = 10.dp)) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(enabled = preview != null) { viewing = true },
            contentAlignment = Alignment.Center,
        ) {
            when {
                preview != null -> Image(preview!!, contentDescription = "材料", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                broken -> Text("看不了", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> CircularProgressIndicator(modifier = Modifier.size(20.dp))
            }
            if (state == UploadState.UPLOADING) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White)
                }
            } else if (state == UploadState.FAILED) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.ErrorOutline, contentDescription = "上传失败", tint = Color.White)
                }
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 10.dp, y = (-10).dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Close, contentDescription = "撤掉这张图", modifier = Modifier.size(16.dp))
        }
    }
        // 表单里选的图还没记到哪笔账上：只看不存
    preview?.let { if (viewing) FullScreenImage(it, null, "", onDismiss = { viewing = false }) }
}

/**
 * 全屏看图：点哪里都关掉。bytes 非空时底部有「保存到相册」（存到系统相册的 Pictures/ONE）。
 * 存的结果就写在按钮上面：这一页盖着整个界面，别处的提示条压在底下看不见
 */
@Composable
fun FullScreenImage(bitmap: ImageBitmap, bytes: ByteArray?, fileName: String, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    // 结果显示一会儿就收起
    LaunchedEffect(result) {
        if (result != null) {
            delay(2_500)
            result = null
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            if (bytes != null) {
                Column(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    result?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (it == SAVED_TEXT) Color.White else MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    TextButton(
                        onClick = {
                            saving = true
                            scope.launch {
                                // 存相册要读写系统媒体库，放到后台线程
                                val problem = withContext(Dispatchers.Default) { MediaSaver.saveImage(bytes, fileName) }
                                saving = false
                                result = problem ?: SAVED_TEXT
                            }
                        },
                        enabled = !saving,
                    ) {
                        if (saving) CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White)
                        else Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("保存到相册", color = Color.White)
                    }
                }
            }
        }
    }
}

private const val SAVED_TEXT = "已保存到相册"

/** 文件大小的短写法 */
internal fun formatSize(bytes: Int): String = when {
    bytes >= 1 shl 20 -> "${(bytes * 10 shr 20) / 10.0} MB"
    bytes >= 1 shl 10 -> "${bytes shr 10} KB"
    else -> "$bytes B"
}
