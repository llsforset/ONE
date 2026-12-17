package com.lensen.one.ui.screens

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lensen.one.data.MediaSaver
import com.lensen.one.data.OneRepository
import com.lensen.one.data.PickedImage
import com.lensen.one.data.decodeImageScaled
import com.lensen.one.data.hasSaveImagePermission
import com.lensen.one.data.imageExtensionOf
import com.lensen.one.data.rememberSaveImagePermissionRequest
import com.lensen.one.ui.BackHandler
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt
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
    private val uploadJobs = mutableMapOf<MaterialItem, kotlinx.coroutines.Job>()

    fun add(picks: List<PickedImage>, already: Int) {
        val room = (MAX_MATERIALS - already - items.size).coerceAtLeast(0)
        if (picks.size > room) showMessage("材料最多 $MAX_MATERIALS 张")
        val added = picks.take(room).map { MaterialItem(it) }
        items.addAll(added)
        added.forEach { item ->
            uploadJobs[item] = scope.launch {
                try {
                    upload(item)
                } finally {
                    uploadJobs.remove(item)
                }
            }
        }
    }

    fun remove(item: MaterialItem) {
        uploadJobs.remove(item)?.cancel()
        items.remove(item)
    }

    /** 没传上去的那张再传一次 */
    fun retry(item: MaterialItem) {
        if (item.state != UploadState.FAILED) return
        item.state = UploadState.UPLOADING
        uploadJobs.remove(item)?.cancel()
        uploadJobs[item] = scope.launch {
            try {
                upload(item)
            } finally {
                uploadJobs.remove(item)
            }
        }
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
    if (peeking) ThumbPeek(bytes, material.recordId) { peeking = false }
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
    if (peeking) ThumbPeek(item.bytes, null) { peeking = false }
}

/** 表单 / 可编辑账目详情里点开一张材料看大图：复用全屏看图（支持双指缩放、双击放大、长按/底部保存到相册） */
@Composable
private fun ThumbPeek(bytes: ByteArray?, recordId: Long?, onDismiss: () -> Unit) {
    var full by remember(bytes) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(bytes) {
        if (full == null) full = bytes?.let { decodeImageScaled(it, PEEK_DIM) }
    }
    val shown = full
    if (shown != null) {
        val fileName = remember(bytes, recordId) { bytes?.let { savedImageName(recordId, it) } ?: "" }
        FullScreenImage(shown, bytes, fileName, onDismiss)
        return
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = Color.White)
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
 * 全屏看图（账目的材料、聊天里的图片共用）。点一下关掉；长按弹出一个菜单，里面是「保存图片」
 * （bytes 非空时底部也有「保存到相册」按钮）。
 * 双指缩放，松开以后保持着缩放，下面出现「恢复比例」的小按钮，点一下回到原样；
 * 双击某处，把那一处放大 50% 并挪到屏幕中间；放大之后一根手指拖着可以挪图（见 [ImageZoom]）。
 * 存的结果就写在按钮上面：这一页盖着整个界面，别处的提示条压在底下看不见
 */
@Composable
fun FullScreenImage(bitmap: ImageBitmap, bytes: ByteArray?, fileName: String, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val zoom = remember { ImageZoom(bitmap.width, bitmap.height) }
    // 「恢复比例」的按钮：缩放着才出（放大过程中 scale 一直在变，只在「有没有放大」变了的时候重画这一块）
    val zoomed by remember { derivedStateOf { zoom.zoomed } }
    /** 双击放大、点「恢复比例」时那段动画；手指一碰就停 */
    var gliding by remember { mutableStateOf<Job?>(null) }
    /** 手指正按着（缩放 / 拖动中）：这时不出「恢复比例」，完全松开才出 */
    var touching by remember { mutableStateOf(false) }
    /** 长按弹出的菜单开在哪儿（手指按着的地方）；null = 没开着 */
    var menuAt by remember { mutableStateOf<Offset?>(null) }
    // 结果显示一会儿就收起
    LaunchedEffect(result) {
        if (result != null) {
            delay(2_500)
            result = null
        }
    }

    fun saveNow(data: ByteArray) {
        if (saving) return
        saving = true
        scope.launch {
            // 存相册要读写系统媒体库，放到后台线程
            val problem = withContext(Dispatchers.Default) { MediaSaver.saveImage(data, fileName) }
            saving = false
            result = problem ?: SAVED_TEXT
        }
    }

    var pendingSave by remember { mutableStateOf(false) }
    val requestSavePermission = rememberSaveImagePermissionRequest { granted ->
        if (!pendingSave) return@rememberSaveImagePermissionRequest
        pendingSave = false
        if (granted) {
            bytes?.let(::saveNow)
        } else {
            result = "没有存储权限，保存失败"
        }
    }

    fun save() {
        if (saving) return
        val data = bytes ?: return
        if (!hasSaveImagePermission()) {
            pendingSave = true
            requestSavePermission()
            return
        }
        saveNow(data)
    }

    fun glide(toScale: Float, toOffset: Offset) {
        gliding?.cancel()
        val fromScale = zoom.scale
        val fromOffset = zoom.offset
        gliding = scope.launch {
            animate(0f, 1f, animationSpec = tween(GLIDE_MILLIS)) { t, _ ->
                zoom.scale = lerp(fromScale, toScale, t)
                zoom.offset = Offset(lerp(fromOffset.x, toOffset.x, t), lerp(fromOffset.y, toOffset.y, t))
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { zoom.area = it }
                    .pointerInput(zoom) {
                        detectTapGestures(
                            // 菜单开着的时候点图上任何地方都只是收起菜单
                            onTap = { if (menuAt != null) menuAt = null else onDismiss() },
                            onLongPress = { if (bytes != null) menuAt = it },
                            onDoubleTap = { tap ->
                                if (menuAt != null) {
                                    menuAt = null
                                } else {
                                    zoom.doubleTapTarget(tap)?.let { (s, o) -> glide(s, o) }
                                }
                            },
                        )
                    }
                    // 认出缩放 / 拖动就把事件收走，上面那个就不会再当成点按或长按（见 detectZoomPan）
                    .pointerInput(zoom) {
                        detectZoomPan(
                            onStart = {
                                gliding?.cancel()
                                touching = true
                            },
                            onEnd = { touching = false },
                        ) { centroid, pan, change -> zoom.gesture(centroid, pan, change) }
                    },
            ) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = zoom.scale
                        scaleY = zoom.scale
                        translationX = zoom.offset.x
                        translationY = zoom.offset.y
                    },
                )
            }
            Column(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (zoomed && !touching) {
                    Text(
                        "恢复比例",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.2f))
                            .clickable {
                                menuAt = null
                                glide(1f, Offset.Zero)
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                }
                if (bytes != null) {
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
                            menuAt = null
                            save()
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
            // 长按弹出的菜单：左下角对准手指按着的地方，再往上抬一点（手指还按着时也看得到）；贴边时挪进来。
            // 直接画在看图自己这一层，不用 Popup：Popup 是单独一个窗口，点菜单外面那一下会穿到看图上，把看图也关了
            menuAt?.let { at ->
                var menuSize by remember { mutableStateOf(IntSize.Zero) }
                // 菜单开着时按返回只收起菜单
                BackHandler(enabled = true, onBack = { menuAt = null })
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .onSizeChanged { menuSize = it }
                        .offset {
                            val lift = 12.dp.roundToPx()
                            IntOffset(
                                (at.x - lift).roundToInt().coerceIn(0, (zoom.area.width - menuSize.width).coerceAtLeast(0)),
                                (at.y - lift - menuSize.height).roundToInt().coerceIn(0, (zoom.area.height - menuSize.height).coerceAtLeast(0)),
                            )
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .clickable {
                                menuAt = null
                                save()
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("保存图片", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

/** 双击放大、恢复比例那段动画多长 */
private const val GLIDE_MILLIS = 220

/** 最多放大到几倍（材料大图长边最多 2400 像素，再放大只是糊） */
private const val MAX_ZOOM = 5f

/** 双击一次放大多少 */
private const val DOUBLE_TAP_ZOOM = 1.5f

/**
 * 看大图时的缩放。scale = 相对「适应屏幕」的倍数；offset = 缩放之后整张图又挪了多少（像素）。
 * 图是绕屏幕中心缩放的：适应屏幕时画在 p 的那一点，现在画在「中点 + (p − 中点) × scale + offset」
 */
private class ImageZoom(private val imageWidth: Int, private val imageHeight: Int) {
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)

    /** 看图的区域有多大（像素），排版量出来才知道 */
    var area: IntSize = IntSize.Zero

    val zoomed: Boolean get() = scale > 1f

    /**
     * 手指动了一拍：centroid = 现在手指的中点，pan = 这一拍手指挪了多少，change = 这一拍两指间距变成原来的几倍。
     * 手指下面图上的那一点要一直在手指下面。倍数限制在 1 ~ [MAX_ZOOM]
     */
    fun gesture(centroid: Offset, pan: Offset, change: Float) {
        if (!ready() || !change.isFinite() || change <= 0f) return
        val center = Offset(area.width / 2f, area.height / 2f)
        val target = (scale * change).coerceIn(1f, MAX_ZOOM)
        val real = target / scale
        offset = centroid - center - (centroid - pan - offset - center) * real
        scale = target
        offset = bounded(offset, target)
    }

    /**
     * 双击 tap 那一处之后应该变成的样子：放大 [DOUBLE_TAP_ZOOM] 倍，并把那一处挪到屏幕中间。
     * 图片的边缘不许越过屏幕边缘，所以靠边上双击挪不到正中
     */
    fun doubleTapTarget(tap: Offset): Pair<Float, Offset>? {
        if (!ready()) return null
        val center = Offset(area.width / 2f, area.height / 2f)
        val target = (scale * DOUBLE_TAP_ZOOM).coerceAtMost(MAX_ZOOM)
        // 手指点的是图上（适应屏幕时）的哪一点
        val focus = center + (tap - offset - center) / scale
        return target to bounded(-(focus - center) * target, target)
    }

    private fun ready() = area.width > 0 && area.height > 0 && imageWidth > 0 && imageHeight > 0

    /**
     * 挪动之后的范围：图片（按 ContentScale.Fit 画出来，宽高比和屏幕不一样的短边留黑边）的边缘不许越过屏幕边缘；
     * 这一边图片本来就比屏幕窄（放大之后也是），那就居中，不许挪
     */
    private fun bounded(offset: Offset, at: Float): Offset {
        val wide = imageWidth.toLong() * area.height > imageHeight.toLong() * area.width
        val shownWidth = if (wide) area.width.toFloat() else area.height * imageWidth.toFloat() / imageHeight
        val shownHeight = if (wide) area.width * imageHeight.toFloat() / imageWidth else area.height.toFloat()
        val maxX = (shownWidth * at - area.width) / 2f
        val maxY = (shownHeight * at - area.height) / 2f
        return Offset(
            if (maxX > 0f) offset.x.coerceIn(-maxX, maxX) else 0f,
            if (maxY > 0f) offset.y.coerceIn(-maxY, maxY) else 0f,
        )
    }
}

/**
 * 看大图时的双指缩放、一根手指拖动。认出是缩放 / 拖动了，就把之后的事件收走，
 * 同一个地方认「点一下 / 双击 / 长按」的 detectTapGestures 收不到完整的一次点按，就不会再关页面或存图。
 * 抬起的那一下不收（别处还指着它判断松手）
 */
private suspend fun PointerInputScope.detectZoomPan(
    onStart: () -> Unit,
    onEnd: () -> Unit,
    onGesture: (centroid: Offset, pan: Offset, change: Float) -> Unit,
) {
    awaitEachGesture {
        val first = awaitFirstDown(requireUnconsumed = false)
        val slop = viewConfiguration.touchSlop
        /** 这次触摸用过两根以上的手指 */
        var pinched = false
        /** 一根手指从按下的地方挪过了拖动的阈值 */
        var dragged = false
        var taken = false
        do {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.size >= 2 && !pinched) {
                // 第二根手指一按下来就算缩放：这一拍整个收走，哪怕手指先不动也不会再触发长按
                pinched = true
                event.changes.fastForEach { it.consume() }
            }
            // 上一拍也按着的手指：刚按下、刚抬起的那一根会带来一个跳变，这一拍先不算它
            val steady = event.changes.filter { it.pressed && it.previousPressed }
            if (!pinched && !dragged && steady.size == 1) {
                val moved = steady[0].position - first.position
                dragged = abs(moved.x) > slop || abs(moved.y) > slop
            }
            if (pinched || dragged) {
                if (!taken) {
                    taken = true
                    onStart()
                }
                event.changes.fastForEach { if (it.positionChanged()) it.consume() }
                val now = steady.map { it.position }
                val before = steady.map { it.previousPosition }
                val wasSpread = before.spread(before.center())
                // 两指才算缩放；拖动（或者一直是两指在动）才算挪
                val change = if (steady.size >= 2 && wasSpread > 0f) now.spread(now.center()) / wasSpread else 1f
                val pan = if (steady.size >= 2 || dragged) now.center() - before.center() else Offset.Zero
                if (steady.isNotEmpty()) onGesture(now.center(), pan, change)
            }
        } while (event.changes.any { it.pressed })
        if (taken) onEnd()
    }
}

private fun List<Offset>.center(): Offset =
    if (isEmpty()) Offset.Zero else Offset(map { it.x }.average().toFloat(), map { it.y }.average().toFloat())

/** 几个点到它们中点的平均距离（两指时就是两指间距的一半） */
private fun List<Offset>.spread(center: Offset): Float =
    if (size < 2) 0f else map { (it - center).getDistance() }.average().toFloat()
private const val SAVED_TEXT = "已保存到相册"
