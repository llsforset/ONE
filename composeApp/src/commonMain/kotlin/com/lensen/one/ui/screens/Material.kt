package com.lensen.one.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import com.lensen.one.data.OneRepository
import com.lensen.one.data.PickedImage
import com.lensen.one.data.decodeImageScaled
import com.lensen.one.data.imageExtensionOf
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * 账单的材料在各个页面共用的几样东西：表单里的材料位（可以是多张）、详情里只看的大图、全屏看图。
 * 材料是「选了就上传」：选完马上传，传成功了小图留在材料位上，可以点开看、可以撤掉；
 * 保存表单时交给服务端的是上传后的路径。没保存就退出的那些上传没人引用，服务端定时清掉
 */

/** 一笔账最多几张材料 */
const val MAX_MATERIALS = 9

/** 材料位的状态：上传中、传好了、传失败 */
enum class UploadState { UPLOADING, DONE, FAILED }

/** 新选的一张材料：选进来就开始上传 */
class MaterialItem(pick: PickedImage) {
    val name: String = pick.fileName
    val mime: String = pick.mime
    /** 本机那份原始字节（点开看大图用） */
    var bytes: ByteArray? = pick.bytes
    /** 小图（从本机那份解一次） */
    var preview: ImageBitmap? by mutableStateOf(null)
    /** 上传后的路径；还没传完、没传上去是 null */
    var path: String? by mutableStateOf(null)
    var state: UploadState by mutableStateOf(UploadState.UPLOADING)
}

/**
 * 新选的材料：选了就上传。一张一张按顺序传，各记各的状态——
 * 哪张没传上去就只有那一张标成失败，删掉它或者点它再传一次，别的不受影响
 */
class MaterialUploader(
    private val repo: OneRepository,
    private val scope: CoroutineScope,
    private val showMessage: (String) -> Unit,
    private val onSessionExpired: () -> Unit,
) {
    /** 选进来的材料，按选的顺序 */
    val items = mutableStateListOf<MaterialItem>()

    /**
     * 加进几张。already = 这笔账上已经有的张数（改账单时原来留下的那几张也算），总共不能超过 [MAX_MATERIALS]；
     * 多出来的不收，提示一句
     */
    fun add(picks: List<PickedImage>, already: Int) {
        val room = (MAX_MATERIALS - already - items.size).coerceAtLeast(0)
        if (picks.size > room) showMessage("材料最多 $MAX_MATERIALS 张")
        val added = picks.take(room).map { MaterialItem(it) }
        items.addAll(added)
        scope.launch { added.forEach { upload(it) } }
    }

    fun remove(item: MaterialItem) {
        items.remove(item)
    }

    /** 没传上去的那张再传一次 */
    fun retry(item: MaterialItem) {
        if (item.state != UploadState.FAILED) return
        item.state = UploadState.UPLOADING
        scope.launch { upload(item) }
    }

    /** 现在能不能保存：还有材料在传、或者有没传上去的，都不让保存（返回的原因给用户看）；能保存是 null */
    val blockedReason: String?
        get() = when {
            items.any { it.state == UploadState.UPLOADING } -> "材料还在上传，稍等一下再保存"
            items.any { it.state == UploadState.FAILED } -> "有材料没传上去，点它再传一次，或者点 × 去掉它再保存"
            else -> null
        }

    /** 传上去的那几张的路径（按顺序）。没传完、没传上去的不算 */
    val uploaded: List<String> get() = items.mapNotNull { it.path }

    private suspend fun upload(item: MaterialItem) {
        // 不盖全屏的转圈：材料位自己的小图上有进度
        var ok = false
        safeCall(setBusy = {}, showMessage, onSessionExpired) {
            item.path = repo.uploadImage(item.bytes ?: return@safeCall, item.name, item.mime).path
            ok = true
        }
        item.state = if (ok) UploadState.DONE else UploadState.FAILED
    }
}

@Composable
fun rememberMaterialUploader(
    repo: OneRepository,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
): MaterialUploader {
    val scope = rememberCoroutineScope()
    // 回调每次重组都可能是新的 lambda： uploader 只建一次，里面转去调最新的
    val currentMessage by rememberUpdatedState(showMessage)
    val currentExpired by rememberUpdatedState(onSessionExpired)
    return remember { MaterialUploader(repo, scope, { currentMessage(it) }, { currentExpired() }) }
}

/** 存到相册时用的文件名里的时间：yyyyMMdd_HHmmss */
internal fun fileStamp(): String {
    val t = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
    fun Int.two() = if (this < 10) "0$this" else "$this"
    return "${t.year}${t.monthNumber.two()}${t.dayOfMonth.two()}_${t.hour.two()}${t.minute.two()}${t.second.two()}"
}

/** 存到相册时用的文件名：ONE_<这笔账的 id>_<时间>.jpg / .png */
internal fun savedImageName(recordId: Long?, bytes: ByteArray): String =
    "ONE_${recordId ?: 0}_${fileStamp()}.${imageExtensionOf(bytes)}"

/** 已经在这笔账上的一张材料：按 账目 id + 第几张（从 0 起）取图 */
class ExistingMaterial(val recordId: Long, val index: Int)

/** 材料位里的一格 */
private sealed interface Slot {
    data class Existing(val material: ExistingMaterial) : Slot
    data class New(val item: MaterialItem) : Slot
    data object Add : Slot
}

/**
 * 表单里的材料位（记一笔、提交账单、改账单共用）：这笔账上原来就有的 + 新选的，排成一行行的方图，后面跟着一格「添加」。
 * 点小图放大看，右上角的 × 去掉这一张。新选的是选了就上传：蒙着转圈的还没传完，叹号的是没传上去（点它再传一次）
 *
 * @param existing 这笔账上留下来的材料。去掉哪张由调用方记着（保存时要把整份清单交给服务端），这里只回调
 * @param onAdd 点「添加」（相册里可以一次选多张）
 */
@Composable
fun MaterialGrid(
    repo: OneRepository,
    existing: List<ExistingMaterial>,
    uploader: MaterialUploader,
    onAdd: () -> Unit,
    onRemoveExisting: (ExistingMaterial) -> Unit,
) {
    if (existing.isEmpty() && uploader.items.isEmpty()) {
        OutlinedButton(onClick = onAdd) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("选择材料")
        }
        return
    }
    val canAdd = existing.size + uploader.items.size < MAX_MATERIALS
    val slots = existing.map { Slot.Existing(it) } + uploader.items.map { Slot.New(it) } +
        listOfNotNull(if (canAdd) Slot.Add else null)
    slots.chunked(THUMB_COLUMNS).forEach { rowSlots ->
        Row(Modifier.fillMaxWidth()) {
            rowSlots.forEach {
                when (it) {
                    is Slot.Existing -> ExistingThumb(repo, it.material, onRemoveExisting)
                    is Slot.New -> NewThumb(it.item, uploader)
                    Slot.Add -> AddThumb(onAdd)
                }
            }
            // 最后一行没排满的补空格，格子才和上一行对齐
            repeat(THUMB_COLUMNS - rowSlots.size) { ThumbCell { } }
        }
    }
    if (uploader.items.any { it.state == UploadState.FAILED }) {
        Text(
            "有材料没传上去：点它再传一次，或者点 × 去掉它",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

/** 一行几张 */
private const val THUMB_COLUMNS = 3

/** 小图按这个长边解码（材料位里的方图够用了，不用整张原图） */
private const val THUMB_DIM = 512

/** 表单里点开小图看大图：按这个长边解码（原图留着传给服务端，这里不用整张） */
private const val PEEK_DIM = 2048

/** 材料位的一格：等分一行（宽屏上一格最多 120dp），正方形 */
@Composable
private fun RowScope.ThumbCell(content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = Modifier.weight(1f).widthIn(max = 120.dp).aspectRatio(1f).padding(3.dp),
        content = content,
    )
}

/** 这笔账上原来就有的一张：按账目 + 第几张取图 */
@Composable
private fun RowScope.ExistingThumb(repo: OneRepository, material: ExistingMaterial, onRemove: (ExistingMaterial) -> Unit) {
    var preview by remember(material.recordId, material.index) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(material.recordId, material.index) { mutableStateOf(false) }
    // 原始字节留着：点开看大图用它
    var bytes by remember(material.recordId, material.index) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(material.recordId, material.index) {
        failed = false
        try {
            val loaded = repo.fetchRecordImage(material.recordId, material.index)
            preview = decodeImageScaled(loaded, THUMB_DIM)
            failed = preview == null
            bytes = loaded.takeIf { preview != null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
        }
    }
    var peeking by remember { mutableStateOf(false) }
    ThumbCell {
        ThumbImage(preview, UploadState.DONE, failedToLoad = failed, onOpen = bytes?.let { { peeking = true } })
        RemoveButton { onRemove(material) }
    }
    if (peeking) ThumbPeek(bytes) { peeking = false }
}

/** 新选的一张：小图从本机那份解出来；上传状态是它自己的 */
@Composable
private fun RowScope.NewThumb(item: MaterialItem, uploader: MaterialUploader) {
    LaunchedEffect(item) {
        if (item.preview == null) item.preview = item.bytes?.let { decodeImageScaled(it, THUMB_DIM) }
    }
    var peeking by remember { mutableStateOf(false) }
    ThumbCell {
        ThumbImage(
            item.preview,
            item.state,
            failedToLoad = false,
            onOpen = item.bytes?.let { { peeking = true } },
            onRetry = { uploader.retry(item) },
        )
        RemoveButton { uploader.remove(item) }
    }
    if (peeking) ThumbPeek(item.bytes) { peeking = false }
}

/** 表单里点开一张材料看大图：还没记到哪笔账上，只看不存 */
@Composable
private fun ThumbPeek(bytes: ByteArray?, onDismiss: () -> Unit) {
    var full by remember(bytes) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(bytes) {
        if (full == null) full = bytes?.let { decodeImageScaled(it, PEEK_DIM) }
    }
    val shown = full
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            if (shown != null) {
                Image(bitmap = shown, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            } else {
                CircularProgressIndicator(color = Color.White)
            }
        }
    }
}

/** 方形的材料小图 */
@Composable
private fun BoxScope.ThumbImage(
    preview: ImageBitmap?,
    state: UploadState,
    /** 从服务端取图没取到 / 解不出来 */
    failedToLoad: Boolean,
    onOpen: (() -> Unit)?,
    onRetry: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(enabled = onOpen != null || onRetry != null) {
                if (state == UploadState.FAILED) onRetry?.invoke() else onOpen?.invoke()
            },
        contentAlignment = Alignment.Center,
    ) {
        when {
            preview != null -> Image(preview, contentDescription = "材料", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            state == UploadState.FAILED -> Icon(
                Icons.Outlined.ErrorOutline,
                contentDescription = "没传上去，点一下再传",
                tint = MaterialTheme.colorScheme.error,
            )
            failedToLoad -> Text("看不了", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> CircularProgressIndicator(modifier = Modifier.size(20.dp))
        }
        // 图有了、但还没传完或者没传上去：蒙一层说清楚
        if (preview != null && state != UploadState.DONE) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                if (state == UploadState.UPLOADING) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White)
                } else {
                    Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = Color.White)
                }
            }
        }
    }
}

/** 小图右上角的 ×：去掉这一张 */
@Composable
private fun BoxScope.RemoveButton(onRemove: () -> Unit) {
    Box(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .size(22.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.65f))
            .clickable(onClick = onRemove),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Outlined.Close, contentDescription = "去掉这张", tint = Color.White, modifier = Modifier.size(14.dp))
    }
}

/** 材料位最后那一格：再选几张 */
@Composable
private fun RowScope.AddThumb(onAdd: () -> Unit) {
    ThumbCell {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(10.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                .clickable(onClick = onAdd),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("添加", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * 一笔账的材料，只看（详情的转账日、还款日、待审核几个条目都用）：一张一张竖着排，
 * 竖图限高留边，其余按原比例铺满宽度。点开全屏看，底部有「保存到相册」
 *
 * @param count 这笔账有几张材料
 */
@Composable
fun RecordMaterials(repo: OneRepository, recordId: Long, count: Int) {
    repeat(count) { index -> RecordImage(repo, recordId, index) }
}

/** 详情里每张材料的长边上限：多张材料不至于把内存撑爆（手机截图原尺寸一般比它小，看不出差别） */
private const val PREVIEW_DIM = 2400

/** 已上传的一张材料：按账目 + 第几张取图，材料换了（账目或序号变了）重新取 */
@Composable
private fun RecordImage(repo: OneRepository, recordId: Long, index: Int) {
    var bitmap by remember(recordId, index) { mutableStateOf<ImageBitmap?>(null) }
    /** 原始字节留着：全屏看的时候「保存到相册」用它 */
    var bytes by remember(recordId, index) { mutableStateOf<ByteArray?>(null) }
    var failed by remember(recordId, index) { mutableStateOf(false) }
    LaunchedEffect(recordId, index) {
        failed = false
        try {
            val loaded = repo.fetchRecordImage(recordId, index)
            bitmap = decodeImageScaled(loaded, PREVIEW_DIM)
            failed = bitmap == null
            bytes = loaded.takeIf { bitmap != null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
        }
    }
    ImageSlot(bitmap, failed, bytes, bytes?.let { savedImageName(recordId, it) } ?: "")
}

/** 材料大图：点开全屏看 */
@Composable
private fun ImageSlot(bitmap: ImageBitmap?, failed: Boolean, bytes: ByteArray?, fileName: String) {
    var viewing by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp, max = 400.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        when {
            bitmap != null -> {
                // 竖图（手机截图）限高留边，其余按原比例铺满宽度
                val tall = bitmap.width.toFloat() / bitmap.height < 0.8f
                Image(
                    bitmap = bitmap,
                    contentDescription = "材料",
                    contentScale = ContentScale.Fit,
                    modifier = (if (tall) Modifier.fillMaxWidth().height(400.dp) else Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height))
                        .clickable { viewing = true },
                )
            }
            failed -> Text("材料加载失败", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> CircularProgressIndicator(modifier = Modifier.size(24.dp))
        }
    }
    val shown = bitmap
    // 全屏看：底部有「保存到相册」
    if (viewing && shown != null) {
        FullScreenImage(shown, bytes, fileName, onDismiss = { viewing = false })
    }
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
