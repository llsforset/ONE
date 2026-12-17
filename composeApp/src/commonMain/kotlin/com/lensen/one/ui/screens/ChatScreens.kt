package com.lensen.one.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardVoice
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.lensen.one.data.AppLog
import com.lensen.one.data.CompressedImage
import com.lensen.one.data.ConversationView
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.MessageView
import com.lensen.one.data.OneRepository
import com.lensen.one.data.PushEvents
import com.lensen.one.data.RecordedVoice
import com.lensen.one.data.SessionExpiredException
import com.lensen.one.data.VoicePlayer
import com.lensen.one.data.VoiceRecorder
import com.lensen.one.data.hasMicPermission
import com.lensen.one.data.rememberMicPermissionRequest
import com.lensen.one.data.compressForChat
import com.lensen.one.data.decodeImageScaled
import com.lensen.one.data.CameraCapture
import com.lensen.one.data.MediaSaver
import com.lensen.one.data.copySensitiveText
import com.lensen.one.data.hasSaveImagePermission
import com.lensen.one.data.rememberImagePicker
import com.lensen.one.data.rememberSaveImagePermissionRequest
import com.lensen.one.ui.AdminName
import com.lensen.one.ui.BackHandler
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.EmptyHint
import com.lensen.one.ui.PlainNextKeyboard
import com.lensen.one.ui.dialogCall
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.popDarkSystemBars
import com.lensen.one.ui.pushDarkSystemBars
import com.lensen.one.ui.safeCall
import kotlin.math.abs
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 消息：会话列表。先显示本地缓存再联网刷新，之后每 6 秒静默刷新一次（新消息、未读数不用切页签就能看到），
 * 长连接推来通知时马上刷新；也支持下拉刷新。服务端上会话永久保留，消息 3 个月自动清理。
 * 点一行进聊天；长按一行可以删掉这个会话里的聊天记录——只从自己这边去掉，会话还留着（见 clearConversation），服务端上都在。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatListScreen(
    repo: OneRepository,
    member: MemberInfo,
    refreshTick: Int,
    activeForeground: Boolean = true,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onOpenConversation: (ConversationView) -> Unit,
    onUnread: (Int) -> Unit = {},
) {
    var conversations by remember { mutableStateOf(repo.cachedConversations(member.id)) }
    var loaded by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var showNew by remember { mutableStateOf(false) }
    var peerChatId by remember { mutableStateOf("") }
    // 弹窗里的错误（格式不对、是自己的 ID、对方不存在…）：弹窗盖住了底部提示条，只能显示在弹窗里
    var newError by remember { mutableStateOf<String?>(null) }
    /** 长按着哪个会话、正在问要不要删它的聊天记录（见 clearConversation） */
    var clearing by remember { mutableStateOf<ConversationView?>(null) }
    /** 删过一个会话的聊天记录：列表要马上重算（conversations 自己没变，得换个 key） */
    var clearedTick by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    /** 静默刷新：失败不提示，会话过期才回登录页 */
    suspend fun refreshQuietly() {
        try {
            conversations = repo.conversations(member.id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: SessionExpiredException) {
            onSessionExpired()
        } catch (e: Exception) {
            AppLog.d("chat", "poll-fail ${e::class.simpleName}")
        }
    }

    LaunchedEffect(refreshTick, activeForeground) {
        if (!activeForeground) return@LaunchedEffect
        loadOr(onSessionExpired, showMessage, "chat-list") {
            repo.conversations(member.id).also { conversations = it }
        }
        loaded = true
        // 轮询：仅在前台、未锁屏且未被覆盖页遮挡时静默刷新
        while (true) {
            delay(6_000)
            refreshQuietly()
        }
    }

    // 长连接推来非同步通知（消息/提醒）：仅在前台未锁屏时马上刷新
    LaunchedEffect(member.id, activeForeground) {
        if (!activeForeground) return@LaunchedEffect
        PushEvents.notices.filter { !it.isRecordsSync }.collect { refreshQuietly() }
    }

    fun createConversation() {
        val id = peerChatId.trim()
        // 自动生成的用户 ID 是 8 位，但也可能有专门指定的短 ID（比如 000），所以放宽到 3–8 位
        if (!Regex("^[A-Z0-9]{3,8}$").matches(id)) {
            newError = "用户 ID 是 3 到 8 位字母或数字"
            return
        }
        scope.launch {
            dialogCall(setBusy, onError = { newError = it }, onSessionExpired) {
                val conv = repo.createConversation(id)
                showNew = false
                peerChatId = ""
                newError = null
                onOpenConversation(conv)
            }
        }
    }

    val clipboard = LocalClipboardManager.current

    /**
     * 列表里真正画的。一行的「最后一条」已经被自己删掉了的话——在聊天里一条条删的（见 ChatDetailScreen 的 deleteMessage），
     * 或者长按把整个会话的聊天记录删了（见 clearConversation）——预览和时间换成剩下的一条，删光了就都不显示。
     * 剩下的是哪条只有本地缓存知道，缓存过期了（一天没打开这个会话）也先不显示预览
     */
    fun shown(list: List<ConversationView>): List<ConversationView> =
        list.map { conv ->
            val lastId = conv.lastMessageId ?: return@map conv
            if (lastId !in repo.hiddenMessages(member.id, conv.id) && lastId > repo.clearedUpto(member.id, conv.id)) return@map conv
            val last = repo.cachedMessages(member.id, conv.id).lastOrNull()
            conv.copy(lastMessage = last?.summary?.take(30), lastMessageAt = last?.createdAt)
        }
    // refreshTick 也当 key：在聊天里删过消息回来时（onChanged 会把它加一）预览要马上跟着换
    val shownList = remember(conversations, refreshTick, clearedTick) { shown(conversations) }
    // 底下「消息」页签上的未读数
    LaunchedEffect(shownList) { onUnread(shownList.sumOf { it.unread }) }

    /**
     * 长按一行删掉这个会话的聊天记录，只动自己这边：记录清空，会话还留在列表里；
     * 服务端上都在、对方照样看得到，对方再发消息时新消息照常出现。
     * 没读过的顺手记成读过了，不然未读数里还算着已经删掉的
     */
    fun clearConversation(conv: ConversationView) {
        repo.clearConversation(member.id, conv.id, conv.lastMessageId ?: 0L)
        clearedTick++
        // 预览和角标马上变，不等下一次轮询
        conversations = conversations.map { if (it.id == conv.id) it.copy(unread = 0) else it }
        conv.lastMessageId?.let { last -> scope.launch { repo.markRead(conv.id, last) } }
        showMessage("已删除")
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("消息", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            TextButton(onClick = { showNew = true }) { Text("＋ 发起会话") }
        }
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    try {
                        conversations = repo.conversations(member.id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: SessionExpiredException) {
                        onSessionExpired()
                    } catch (_: Exception) {
                        showMessage("刷新失败，请检查网络")
                    } finally {
                        refreshing = false
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                shownList.isNotEmpty() -> LazyColumn {
                    items(shownList, key = { it.id }) { conv ->
                        val unread = conv.unread > 0
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .combinedClickable(onClick = { onOpenConversation(conv) }, onLongClick = { clearing = conv })
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                AdminName(
                                    conv.peerName,
                                    conv.peerRealName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                conv.lastMessage?.let {
                                    Text(
                                        // 没读的消息用正常文字色，读过的一行淡下去
                                        it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (unread) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                conv.lastMessageAt?.let {
                                    Text(
                                        DateUtil.relativeTime(it),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (unread) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (unread) Badge { Text("${conv.unread}") }
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp))
                    }
                }
                // 首次联网完成前不显示空态，避免缓存为空时「没有会话」闪一下
                loaded -> EmptyHint("还没有会话。把你的用户 ID 告诉对方，或在这里输入对方的用户 ID", "＋ 发起会话") { showNew = true }
                else -> {}
            }
        }
    }

    if (showNew) {
        AlertDialog(
            onDismissRequest = { showNew = false },
            title = { Text("发起会话") },
            text = {
                OutlinedTextField(
                    value = peerChatId,
                    onValueChange = { peerChatId = it.uppercase().take(8); newError = null },
                    label = { Text("对方的用户 ID", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    isError = newError != null,
                    supportingText = {
                        Text(newError ?: "3 到 8 位字母或数字，在对方的「我」页可以复制", color = if (newError != null) MaterialTheme.colorScheme.error else Color.Unspecified)
                    },
                    singleLine = true,
                    keyboardOptions = PlainNextKeyboard.copy(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { createConversation() }),
                    trailingIcon = {
                        // 对方把 ID 发过来之后不用手抄：直接粘贴
                        IconButton(onClick = {
                            val text = clipboard.getText()?.text?.trim()?.uppercase()?.take(8).orEmpty()
                            if (text.isEmpty()) newError = "剪贴板里没有内容" else {
                                peerChatId = text
                                newError = null
                            }
                        }) {
                            Icon(Icons.Outlined.ContentPaste, contentDescription = "粘贴")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = { createConversation() }) { Text("建立会话") }
            },
            dismissButton = { TextButton(onClick = { showNew = false }) { Text("取消") } },
        )
    }

    // 长按一行之后先问一句：删了本机就找不回来了（服务端上还在，对方看得到）
    clearing?.let { target ->
        AlertDialog(
            onDismissRequest = { clearing = null },
            title = { Text("删除聊天记录？") },
            text = { Text("只从你这边清空这个会话的聊天记录，会话还留在列表里，对方仍然看得到。对方再发消息时会照常出现。") },
            confirmButton = {
                TextButton(onClick = {
                    clearing = null
                    clearConversation(target)
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { clearing = null }) { Text("取消") } },
        )
    }
}

/** 聊天详情里的一行：日期分隔线，或一条消息 */
private sealed interface ChatRow {
    data class Sep(val date: String) : ChatRow
    data class Msg(val message: MessageView) : ChatRow

    /** 还没发出去的一条（正在发，或者没发出去等人点重发），排在所有消息的后面 */
    data class Sending(val out: Outgoing) : ChatRow
}

/** 输入框最多长到几行：到了就在输入框里面滚动，不再往上长 */
private const val INPUT_MAX_LINES = 5

/** 语音最长多少秒：到了自动停、按松手发出去（和服务端的上限一致） */
private const val VOICE_MAX_SEC = 60

/** 输入栏下面那块面板多高：表情和「+」一样高，两个面板换来换去时输入栏不动 */
private val PANEL_HEIGHT = 288.dp

/** 面板展开 / 收起用多长时间 */
private const val PANEL_ANIM_MS = 200

/** 输入栏下面开着的面板 */
private enum class ChatPanel { EMOJI, PLUS }

/** 挂在输入栏上面的图片最多几张（和微信一样） */
private const val PENDING_IMAGE_MAX = 9

/** 相册里选好、还没发出去的图片：bytes 是原图（发的时候再压小），preview 是挂在输入栏上面的缩略图 */
private class PendingImage(val bytes: ByteArray, val mime: String, val name: String, val preview: ImageBitmap)

/**
 * 正在发 / 没发出去的一条消息（照微信）：服务端上还没有它，列表里只有本地这一份。
 * 发的时候气泡左边转圈；发成功就换成服务端那一条（气泡原地不动，只是转圈没了）；
 * 没发出去换成红色感叹号，点一下重发。
 * 按会话记在 [outbox] 里：关掉聊天页再回来，没发出去的那条还在，还能点重发
 */
private class Outgoing(
    /** 列表用的 key：本地的负数 id，不会和服务端的 id 撞 */
    val localId: Long,
    /** 画气泡用的：除了 id，就是最终发出去的样子 */
    val view: MessageView,
    /** 是图片的话，这张图在本地的那份（缩略图 + 原图）；不是图片、或者拍的那张还没解出来时是 null */
    val pending: MutableState<PendingImage?>,
    /** 真正发出去的那一段，返回服务端存下来的那条消息。重发就是再调一次 */
    val send: suspend () -> MessageView,
) {
    /** 上一次没发出去：气泡左边是红色感叹号 */
    var failed by mutableStateOf(false)
}

/** 各个会话里还没发出去的消息（(memberId, conversationId) → 按点的先后的顺序）。切号或退出时必须清空 */
private val outbox = mutableStateMapOf<Pair<Long, Long>, SnapshotStateList<Outgoing>>()

/** 清空内存发件箱（退出登录、切号、会话过期时调用，避免跨账号串消息） */
fun clearChatOutbox() {
    outbox.clear()
}

/** 本地的下一条还没发出去的消息用这个 id（负数，不和服务端的撞） */
private var nextLocalId = -1L

/**
 * 聊天详情：打开时先显示本地缓存里的记录并全量刷新，之后每 3 秒增量轮询；
 * 长连接推来这个会话的新消息时马上拉一次（这时不弹系统通知，人正在看）。
 * 退到后台后不再拉：新消息留着未读，回来时再拉。
 * 列表贴着最底下的时候（用户没有往上翻）：来新消息、键盘弹出屏幕变矮，都跟着留在最底下。
 * 输入栏照微信的排法：左边语音，中间输入框，右边表情和「+」。语音是「按住 说话」，松手发出去，往上滑取消；
 * 表情面板里是 emoji，点一下加到输入框里（发出去就是文字）；「+」里是相册和拍照：相册里选的图不马上发，
 * 先挂在输入栏上面，可以接着打字、点发送才发出去（文字一条、图片每张一条）；拍出来的照片直接发出去。
 * 面板开在输入栏下面（键盘原来的位置），把输入栏和聊天记录一起往上顶；点聊天区域，面板和键盘都收起、输入栏回到最下面。
 * 输入框像微信那样文字长了往下换行、跟着长高；长按一整块气泡可以引用它、复制它，也可以把它删掉
 * （删除只动自己这边：服务端上那条还在，对方照样看得到；会话本身不动，见 deleteMessage；
 * 这个会话的聊天记录在列表里被整个删过的话，那次删到的那一条及之前的也都不显示，见 ChatListScreen 的 clearConversation）。
 * 发消息也照微信（见 [Outgoing]）：点发送气泡马上出来，左边转圈是正在发；转圈没了是发成功，气泡原地换成服务端那一条；
 * 红色感叹号是没发出去，点一下重发。不弹全屏的「处理中」
 */
@Composable
fun ChatDetailScreen(
    repo: OneRepository,
    member: MemberInfo,
    conversation: ConversationView,
    activeForeground: Boolean = true,
    onClose: () -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    /** 这里删过消息：底下的会话列表要跟着换它那一行的预览（最后一条可能就是被删的那条） */
    onChanged: () -> Unit = {},
) {
    // 这里的状态都按会话 id 记：从一个会话换到另一个会话（比如点通知进来）时不会带着上一个的记录
    /** 自己在这个会话里一条条删掉的消息（只是本地不显示，见 deleteMessage）。缓存里读出来的已经把它们滤掉了 */
    var hidden by remember(conversation.id) { mutableStateOf(repo.hiddenMessages(member.id, conversation.id)) }
    /** 这个会话在列表里被整个删过的话，删到了哪一条（那一条及之前的都不显示）；没删过是 0 */
    var clearedUpto by remember(conversation.id) { mutableLongStateOf(repo.clearedUpto(member.id, conversation.id)) }
    var messages by remember(conversation.id) { mutableStateOf(repo.cachedMessages(member.id, conversation.id)) }
    var input by remember(conversation.id) { mutableStateOf("") }
    var lastId by remember(conversation.id) { mutableLongStateOf(messages.lastOrNull()?.id ?: 0L) }
    /** 已经标记过已读的消息 id */
    var readId by remember(conversation.id) { mutableLongStateOf(0L) }
    /** 正要引用的那条消息：输入框上面显示一行，发出去的时候带上 */
    var quoting by remember(conversation.id) { mutableStateOf<MessageView?>(null) }
    /** 输入栏下面开着的面板：表情，或者「+」里的相册 / 拍照。null = 没开 */
    var panel by remember(conversation.id) { mutableStateOf<ChatPanel?>(null) }
    /** 长按着哪一条（弹出「引用 / 复制 / 删除」） */
    var pressing by remember(conversation.id) { mutableStateOf<MessageView?>(null) }
    /** 点了菜单里的「删除」、正在问要不要删的那条（见 deleteMessage） */
    var deleting by remember(conversation.id) { mutableStateOf<MessageView?>(null) }
    /** 点开看大图的那条图片消息 */
    var viewing by remember(conversation.id) { mutableStateOf<MessageView?>(null) }
    /** 拍到了、还没确认的照片：先给人看一眼，点「发送」才发出去（拍照页已转正并压好，避免二次压缩） */
    var shot by remember(conversation.id) { mutableStateOf<CompressedImage?>(null) }
    /** 相册里选好、还没发出去的图片：挂在输入栏上面，可以先打字，点发送才发出去 */
    val pending = remember(conversation.id) { mutableStateListOf<PendingImage>() }
    /** 正在放大看的、还没发出去的那张图 */
    var previewing by remember(conversation.id) { mutableStateOf<PendingImage?>(null) }
    /** 已经取到的图片，按消息 id 存：点开大图不用再取一遍 */
    val images = remember(conversation.id) { mutableStateMapOf<Long, ImageBitmap>() }
    /** 还没发出去的那几条（见 Outgoing）：按账号 + 会话存在 outbox 里 */
    val sending = remember(member.id, conversation.id) { outbox.getOrPut(member.id to conversation.id) { mutableStateListOf() } }
    /** 一条一条发：排在前面的发完了才轮到下一条，服务端落下的顺序和列表里的一样 */
    val sendGate = remember(conversation.id) { Mutex() }
    /** 左边的按钮是语音还是键盘：语音的时候输入框换成「按住 说话」 */
    var voiceMode by remember(conversation.id) { mutableStateOf(false) }
    /** 正按着说话 */
    var recording by remember(conversation.id) { mutableStateOf(false) }
    /** 按着的时候手指往上滑了：松开是取消 */
    var slideCancel by remember(conversation.id) { mutableStateOf(false) }
    var recordSeconds by remember(conversation.id) { mutableIntStateOf(0) }
    var recordJob by remember(conversation.id) { mutableStateOf<Job?>(null) }
    /** 正在放的语音是哪一条 */
    var playingId by remember(conversation.id) { mutableLongStateOf(0L) }
    val recorder = remember(conversation.id) { VoiceRecorder() }
    val player = remember(conversation.id) { VoicePlayer() }
    var micGranted by remember { mutableStateOf(hasMicPermission()) }
    val requestMic = rememberMicPermissionRequest { granted ->
        micGranted = granted
        if (!granted) showMessage("没有麦克风权限，不能发语音")
    }
    /** 点输入框就是 要打字了：把开着的面板收起来 */
    val fieldInteraction = remember(conversation.id) { MutableInteractionSource() }
    /** 列表是不是贴着最底下（用户没有往上翻）。是的话来新消息、键盘弹出都跟着走到底 */
    var stickToBottom by remember(conversation.id) { mutableStateOf(true) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboardManager.current

    /** 从服务端取回来的消息里，去掉自己删掉的：一条条删的那些（见 deleteMessage），和整个会话删掉时清掉的那一批 */
    fun List<MessageView>.visible(): List<MessageView> =
        if (hidden.isEmpty() && clearedUpto <= 0L) this else filterNot { it.id in hidden || it.id <= clearedUpto }

    /**
     * full=true 全量拉取并以服务端为准；否则只取 lastId 之后的新消息。
     * 自己删掉的不显示：它们服务端上还在，每次全量都会再取回来一遍，靠 hidden / clearedUpto 把它们滤掉
     */
    suspend fun poll(full: Boolean) {
        val fresh = repo.messages(member.id, conversation.id, if (full) 0L else lastId)
        if (full) {
            // 服务端上已经没有的（到期清理了）不用再记着「删过」
            repo.pruneHiddenMessages(member.id, conversation.id, fresh.map { it.id }.toSet())
            hidden = repo.hiddenMessages(member.id, conversation.id)
            clearedUpto = repo.clearedUpto(member.id, conversation.id)
        }
        // 先更新服务端游标（含已隐藏/清空的消息），避免空展示结果导致每次轮询都重复拉取旧消息
        val maxFresh = fresh.maxOfOrNull { it.id }
        if (maxFresh != null && maxFresh > lastId) {
            lastId = maxFresh
        }
        val shown = fresh.visible()
        // 增量没有新可见消息就只推进已读游标不重排列表；全量以服务端为准
        if (full || shown.isNotEmpty()) {
            messages = if (full) shown else (messages + shown).distinctBy { it.id }.sortedBy { it.id }
        }
        // 仅在前台未锁屏时推进已读，避免锁屏后在后台误标已读
        if (activeForeground && lastId > readId) {
            readId = lastId
            repo.markRead(conversation.id, lastId)
        }
    }

    /**
     * 删一条消息（长按菜单里的「删除」，点了先问一句），和微信一样只动自己这边：服务端上那条还在（到期照旧清理），
     * 对方照样看得到；会话本身也不动。这里记下它的 id，以后重新拉下来也不显示
     */
    fun deleteMessage(target: MessageView) {
        repo.hideMessage(member.id, conversation.id, target.id)
        hidden = hidden + target.id
        messages = messages.filterNot { it.id == target.id }
        images.remove(target.id)
        // 正在放的语音停掉；正引用着它的话收掉
        if (playingId == target.id) {
            player.stop()
            playingId = 0L
        }
        if (quoting?.id == target.id) quoting = null
        showMessage("已删除")
        onChanged()
    }

    suspend fun pollQuietly() {
        try {
            // 假界面数据在内存中且 pokeLure() 会换新 id 移到末尾，用 full=true 直接覆盖避免增量合并出现重复「一会儿有空不」
            poll(full = com.lensen.one.data.DecoyBackend.active)
        } catch (e: CancellationException) {
            throw e
        } catch (_: SessionExpiredException) {
            onSessionExpired()
        } catch (e: Exception) {
            AppLog.d("chat", "poll-fail ${e::class.simpleName}")
        }
    }

    // 只在前台且未锁屏时拉（回到前台时先全量对一遍）
    LaunchedEffect(conversation.id, activeForeground) {
        if (!activeForeground) return@LaunchedEffect
        loadOr(onSessionExpired, showMessage, "chat-detail") { poll(full = true) }
        while (true) {
            delay(3000)
            pollQuietly()
        }
    }

    // 告诉长连接服务「这个会话正开着且在前台未锁屏」：锁屏或退后台时立即清空，避免在锁屏界面误吞/清除通知
    LaunchedEffect(conversation.id, activeForeground) {
        if (!activeForeground) {
            PushEvents.visibleConversation.compareAndSet(conversation.id, null)
            return@LaunchedEffect
        }
        PushEvents.visibleConversation.value = conversation.id
        try {
            PushEvents.notices.collect { notice ->
                if (notice.conversationId?.toLongOrNull() == conversation.id) pollQuietly()
            }
        } finally {
            // 只清掉自己设的那个：中间可能已经被别的会话页面换掉了
            PushEvents.visibleConversation.compareAndSet(conversation.id, null)
        }
    }

    // 日期分隔线：换了一天就在前面插一条「今天 / 昨天 / x月x日」；气泡里只留时刻
    // sending 是状态列表：里面加了一条、去掉一条都要重排，所以拿它的内容当 key
    val rows = remember(messages, sending.toList()) {
        val list = mutableListOf<ChatRow>()
        var lastDate: String? = null
        messages.forEach { msg ->
            val date = msg.createdAt?.take(10)
            if (date != null && date != lastDate) {
                list += ChatRow.Sep(date)
                lastDate = date
            }
            list += ChatRow.Msg(msg)
        }
        // 还没发出去的那几条排在最后；前面的消息都不是今天的，先补一条「今天」
        val today = DateUtil.today().toString()
        if (sending.isNotEmpty() && lastDate != today) list += ChatRow.Sep(today)
        sending.forEach { list += ChatRow.Sending(it) }
        list
    }
    // 给「一直在跑的那几个监听」用的最新值：它们启动时拿到的 rows 会过时，要用的时候取现在这份
    val rowsNow = rememberUpdatedState(rows)
    val stickNow = rememberUpdatedState(stickToBottom)

    suspend fun scrollToBottom(animate: Boolean) {
        val last = rowsNow.value.lastIndex
        if (last < 0) return
        if (animate) listState.animateScrollToItem(last) else listState.scrollToItem(last)
    }

    /** 跳到某一条消息（点引用的时候）。找到了就停在它那儿，不再贴底 */
    suspend fun jumpTo(messageId: Long) {
        val index = rowsNow.value.indexOfFirst { it is ChatRow.Msg && it.message.id == messageId }
        if (index < 0) return
        stickToBottom = false
        listState.animateScrollToItem(index)
    }

    // 用户手指拖动列表：松手时看停在哪。在最底下就继续贴底，往上翻了就不再自动滚到底（翻回最底下又恢复）。
    // 只认手指拖：键盘弹出、自己滚到底这些不算
    LaunchedEffect(listState) {
        var dragged = false
        launch {
            listState.interactionSource.interactions.collect { if (it is DragInteraction.Start) dragged = true }
        }
        snapshotFlow { listState.isScrollInProgress }.filter { !it }.collect {
            if (dragged) {
                dragged = false
                stickToBottom = !listState.canScrollForward
            }
        }
    }

    // 打开时直接定位到最新一条；之后来新消息平滑滚到底（用户往上翻着看的时候不打扰）
    var jumped by remember(conversation.id) { mutableStateOf(false) }
    LaunchedEffect(conversation.id, rows.size) {
        if (rows.isEmpty()) return@LaunchedEffect
        if (!jumped) {
            listState.scrollToItem(rows.lastIndex)
            jumped = true
        } else if (stickToBottom) {
            listState.animateScrollToItem(rows.lastIndex)
        }
    }

    // 键盘弹出 / 收起、屏幕变高变矮：贴着底的列表跟着留在最底下，最新的消息不会被键盘挡住
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.viewportSize }
            .drop(1)
            .collect { if (stickNow.value) scrollToBottom(animate = false) }
    }

    /** 直接上传已经压好的图片并发出去（相机拍照已转正并压缩，直接走这里避免二次 JPEG 压缩） */
    suspend fun uploadAndSendCompressed(compressed: CompressedImage, quoteId: Long?): MessageView {
        val uploaded = repo.uploadImage(compressed.bytes, "chat_${Clock.System.now().toEpochMilliseconds()}.jpg", "image/jpeg")
        return repo.sendImage(
            conversation.id,
            uploaded.path,
            compressed.width.takeIf { it > 0 },
            compressed.height.takeIf { it > 0 },
            quoteId,
        )
    }

    /** 压小、上传、发出去（相册选出来的原图走这里） */
    suspend fun sendUploadedImage(bytes: ByteArray, quoteId: Long?): MessageView {
        val compressed = withContext(Dispatchers.Default) { compressForChat(bytes) }
            ?: throw IllegalStateException("这张图片处理不了，换一张试试")
        return uploadAndSendCompressed(compressed, quoteId)
    }

    /** 一条还没发出去的消息在列表里的样子：和发成功之后服务端给的那条一样，只是 id 是本地的（见 enqueue） */
    fun draft(type: String, content: String, quote: MessageView?, image: PendingImage? = null, audioSec: Int? = null) = MessageView(
        id = 0L,
        conversationId = conversation.id,
        senderId = member.id,
        mine = true,
        content = content,
        createdAt = DateUtil.nowDateTimeString(),
        type = type,
        audioSec = audioSec,
        imageW = image?.preview?.width,
        imageH = image?.preview?.height,
        // 引用的是谁说的：服务端填的是那个人的昵称，这里照着填（发成功就换成服务端那一条了）
        quoteId = quote?.id,
        quoteName = quote?.let { if (it.mine) member.displayName else conversation.peerName },
        quoteText = quote?.summary,
    )

    /** 发一条：成了换成服务端那一条，没成标成失败、等人点重发 */
    suspend fun deliver(out: Outgoing) {
        sendGate.withLock {
            val sent = try {
                out.send()
            } catch (e: CancellationException) {
                // 页面关掉了，请求跟着取消：这条没发出去，标成失败留着，回来还能点重发
                out.failed = true
                throw e
            } catch (_: SessionExpiredException) {
                out.failed = true
                onSessionExpired()
                return@withLock
            } catch (e: Exception) {
                AppLog.d("chat", "send-fail ${e::class.simpleName}")
                out.failed = true
                return@withLock
            }
            // 发出去了：本地这条换成服务端那一条。气泡原地不动，只是转圈没了
            sending.remove(out)
            val arrived = if (sent.createdAt == null) sent.copy(createdAt = out.view.createdAt) else sent
            messages = (messages + arrived).distinctBy { it.id }.sortedBy { it.id }
            repo.cacheSentMessage(member.id, conversation.id, arrived)
            // 不直接把 lastId/readId 跳到 arrived.id：防止发消息瞬间对方刚发来的较小 id 消息被增量轮询跳过或误标已读；
            // 改由增量轮询从旧 lastId 顺次补齐并推进已读游标
            out.pending.value?.preview?.let { images[arrived.id] = it }
            scope.launch { pollQuietly() }
        }
    }

    /** 把一条要发的消息排进列表：气泡马上出来（左边转圈），然后按排队的顺序发 */
    fun enqueue(view: MessageView, pending: PendingImage? = null, send: suspend () -> MessageView): Outgoing {
        val localId = nextLocalId--
        val out = Outgoing(localId, view.copy(id = localId), mutableStateOf(pending), send)
        sending.add(out)
        stickToBottom = true
        scope.launch { deliver(out) }
        return out
    }

    /** 点红色感叹号：再发一次 */
    fun resend(out: Outgoing) {
        if (!out.failed) return
        out.failed = false
        stickToBottom = true
        scope.launch { deliver(out) }
    }

    /** 相册里选了一张：先挂在输入栏上面，不马上发。可以接着打字、再选几张，点发送才发出去 */
    fun addPending(bytes: ByteArray, mime: String, name: String) {
        if (pending.size >= PENDING_IMAGE_MAX) {
            showMessage("一次最多发 $PENDING_IMAGE_MAX 张图片")
            return
        }
        scope.launch {
            val preview = withContext(Dispatchers.Default) { decodeImageScaled(bytes, 720) }
            if (preview == null) {
                showMessage("这张图片处理不了，换一张试试")
                return@launch
            }
            pending.add(PendingImage(bytes, mime, name, preview))
        }
    }

    /** 发送：文字一条、挂着的图片每张一条，文字在前；引用跟着第一条发出去。各条排在列表里，一条一条发 */
    fun send() {
        val text = input.trim()
        if (text.isEmpty() && pending.isEmpty()) return
        val quote = quoting
        val attached = pending.toList()
        input = ""
        quoting = null
        pending.clear()
        if (text.isNotEmpty()) {
            enqueue(draft("TEXT", text, quote)) { repo.sendMessage(conversation.id, text, quote?.id) }
        }
        attached.forEachIndexed { i, image ->
            val withQuote = quote?.id.takeIf { text.isEmpty() && i == 0 }
            enqueue(draft("IMAGE", "", if (withQuote != null) quote else null, image), image) { sendUploadedImage(image.bytes, withQuote) }
        }
    }

    /** 发一张照片（拍完点过「发送」的）：气泡先出来，缩略图解出来再补上；直接复用已压缩结果上传发送 */
    fun sendImage(compressed: CompressedImage) {
        val quote = quoting
        quoting = null
        val out = enqueue(draft("IMAGE", "", quote)) { uploadAndSendCompressed(compressed, quote?.id) }
        scope.launch {
            val preview = withContext(Dispatchers.Default) { decodeImageScaled(compressed.bytes, 720) }
            out.pending.value = preview?.let { PendingImage(compressed.bytes, "image/jpeg", "shot.jpg", it) }
        }
    }

    /** 发一条语音：先传上去，再发出去 */
    fun sendVoice(voice: RecordedVoice) {
        val quote = quoting
        quoting = null
        enqueue(draft("VOICE", "", quote, audioSec = voice.seconds)) {
            // 和图片同一个上传接口；m4a 是安卓录出来的格式
            val uploaded = repo.uploadImage(voice.bytes, "voice_${Clock.System.now().toEpochMilliseconds()}.m4a", "audio/mp4")
            repo.sendVoice(conversation.id, uploaded.path, voice.seconds, quote?.id)
        }
    }

    /** 松开：上滑过就取消，不然录完了发出去。按着的时间不到 1 秒不算 */
    fun finishTalking(cancel: Boolean) {
        if (!recording) return
        recording = false
        recordJob?.cancel()
        scope.launch {
            // Web 上没有 Dispatchers.IO；停录音、读文件都很快，放在 Default 上就行
            val voice = withContext(Dispatchers.Default) {
                if (cancel) {
                    recorder.cancel()
                    null
                } else runCatching { recorder.stop() }.getOrNull()
            }
            when {
                cancel -> Unit
                voice == null -> showMessage("没有录到声音，再试一次")
                voice.seconds < 1 -> showMessage("说话时间太短")
                else -> sendVoice(voice)
            }
        }
    }

    /** 按住「说话」：开始录。没有麦克风权限就先申请，这一次不算 */
    fun startTalking() {
        if (!micGranted) {
            requestMic()
            return
        }
        try {
            recorder.start()
        } catch (e: IllegalStateException) {
            showMessage(e.message ?: "不能录音")
            return
        }
        recording = true
        slideCancel = false
        recordSeconds = 0
        recordJob = scope.launch {
            while (recordSeconds < VOICE_MAX_SEC) {
                delay(1_000)
                recordSeconds++
            }
            // 到 60 秒了：就算系统没有回调，也按「松手」处理
            finishTalking(cancel = false)
        }
    }

    fun saveImageNow(msg: MessageView) {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                val bytes = repo.fetchMessageImage(msg.id)
                // 存相册要读写系统媒体库，放到后台线程
                val problem = withContext(Dispatchers.Default) {
                    MediaSaver.saveImage(bytes, "ONE_chat_${msg.id}_${fileStamp()}.${imageExtOf(bytes)}")
                }
                showMessage(problem ?: "已保存到相册")
            }
        }
    }

    var pendingSaveMsg by remember(conversation.id) { mutableStateOf<MessageView?>(null) }
    val requestSavePermission = rememberSaveImagePermissionRequest { granted ->
        val target = pendingSaveMsg ?: return@rememberSaveImagePermissionRequest
        pendingSaveMsg = null
        if (granted) saveImageNow(target) else showMessage("没有存储权限，保存失败")
    }

    /** 把一条图片消息存到相册。存的是服务端上那张原图，不是列表里的缩略图 */
    fun saveImage(msg: MessageView) {
        if (!hasSaveImagePermission()) {
            pendingSaveMsg = msg
            requestSavePermission()
            return
        }
        saveImageNow(msg)
    }

    /** 点一条语音：没在放就放，正在放或正在下载就停；同一时间只放一条 */
    fun togglePlay(msg: MessageView) {
        if (playingId == msg.id) {
            player.stop()
            playingId = 0L
            return
        }
        player.stop()
        playingId = msg.id
        scope.launch {
            try {
                val bytes = repo.fetchMessageAudio(msg.id)
                // 取的这会儿又点了别的（或者关了页面）：这条不放了
                if (playingId == msg.id) player.play(bytes) { if (playingId == msg.id) playingId = 0L }
            } catch (e: CancellationException) {
                throw e
            } catch (_: SessionExpiredException) {
                playingId = 0L
                onSessionExpired()
            } catch (e: Exception) {
                playingId = 0L
                AppLog.d("chat", "voice-fail ${e::class.simpleName}")
                showMessage("语音播放失败")
            }
        }
    }

    /** 点聊天区域：面板收起、键盘收起，输入栏回到最下面 */
    fun collapseBottom() {
        panel = null
        keyboard?.hide()
    }

    // 录满 60 秒系统自己停：按「松手」处理。页面关掉的时候录音、播放都停
    val finishRef = rememberUpdatedState { cancel: Boolean -> finishTalking(cancel) }
    DisposableEffect(recorder, player) {
        recorder.onMax = { finishRef.value(false) }
        onDispose {
            recorder.onMax = null
            recorder.cancel()
            player.stop()
        }
    }
    // 锁屏或退到后台时立即停止正在进行的录音与语音播放
    LaunchedEffect(activeForeground) {
        if (!activeForeground) {
            if (recording) {
                recording = false
                slideCancel = false
                recorder.cancel()
            }
            if (playingId != 0L) {
                player.stop()
                playingId = 0L
            }
        }
    }
    LaunchedEffect(fieldInteraction) {
        fieldInteraction.interactions.collect {
            if (it is PressInteraction.Release) panel = null
        }
    }

    val pickImage = rememberImagePicker { bytes, mime, name -> addPending(bytes, mime, name) }
    /** 应用内的拍照页开着：按一下快门照片就直接发出去 */
    var cameraOpen by remember(conversation.id) { mutableStateOf(false) }

    // 一次关一层：拍照页 → 待发图片的大图 → 引用菜单 → 面板 → 语音。
    // 拍完的预览、已发图片的大图各有自己的返回处理，排在后面、先响应
    // （引用菜单不抢窗口焦点，返回键会走到这里，得自己关它）
    BackHandler(enabled = panel != null || pressing != null || previewing != null || cameraOpen || voiceMode) {
        when {
            cameraOpen -> cameraOpen = false
            previewing != null -> previewing = null
            pressing != null -> pressing = null
            panel != null -> panel = null
            else -> voiceMode = false
        }
    }

    // 面板收起的动画期间还要画着刚才那个面板的内容，所以记一下最后开的是哪个
    var lastPanel by remember(conversation.id) { mutableStateOf(ChatPanel.EMOJI) }
    LaunchedEffect(panel) { panel?.let { lastPanel = it } }

    Column(
        Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回") }
            Column {
                AdminName(
                    conversation.peerName,
                    conversation.peerRealName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "用户 ID：${conversation.peerChatId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider()

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                // 点聊天区域（气泡上、空白处都算）：面板和键盘收起，输入栏回到最下面。
                // 气泡和列表会先处理手势，所以在最前面（Initial）先看一眼、不消费事件，两边互不影响
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var upAt = -1L
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                upAt = change.uptimeMillis
                                break
                            }
                            // 手指滑动过（在滚列表）就不算点
                            if (abs(change.position.x - down.position.x) > viewConfiguration.touchSlop ||
                                abs(change.position.y - down.position.y) > viewConfiguration.touchSlop
                            ) {
                                break
                            }
                        }
                        // 按住了一会儿才松开的是长按（弹引用菜单），也不算点
                        if (upAt >= 0 && upAt - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) collapseBottom()
                    }
                }
                .padding(horizontal = 12.dp),
            // 最底下留一点空：最后一条消息不贴着输入栏
            contentPadding = PaddingValues(top = 8.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(rows, key = { row ->
                when (row) {
                    is ChatRow.Sep -> "sep-${row.date}"
                    is ChatRow.Msg -> row.message.id
                    else -> "out-${(row as ChatRow.Sending).out.localId}"
                }
            }) { row ->
                when (row) {
                    is ChatRow.Sep -> Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                        Text(
                            DateUtil.dayLabel(DateUtil.dateOf(row.date) ?: DateUtil.today()),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is ChatRow.Msg -> {
                        val msg = row.message
                        Box(Modifier.fillMaxWidth(), contentAlignment = if (msg.mine) Alignment.CenterEnd else Alignment.CenterStart) {
                            // 菜单挂在这个 Box 上：弹出来的位置按气泡自己算（它的正下方），不是按整行
                            Box {
                                ChatBubble(
                                    message = msg,
                                    images = images,
                                    repo = repo,
                                    onSessionExpired = onSessionExpired,
                                    // 点一下气泡：图片是看大图、语音是放 / 停，文字没有别的动作（键盘和面板的收起在列表上统一做）
                                    onClick = {
                                        when {
                                            msg.isImage -> viewing = msg
                                            msg.isVoice -> togglePlay(msg)
                                        }
                                    },
                                    onLongPress = { pressing = msg },
                                    playing = playingId == msg.id,
                                )
                                // 长按弹出的菜单：贴在长按的那一条气泡的正下方，自己的消息靠右、别人的靠左
                                BubbleMenu(expanded = pressing?.id == msg.id, mine = msg.mine, onDismiss = { pressing = null }) {
                                    BubbleMenuItem(Icons.AutoMirrored.Outlined.Reply, "引用") {
                                        quoting = msg
                                        pressing = null
                                    }
                                    if (msg.isImage) {
                                        BubbleMenuItem(Icons.Outlined.Download, "保存") {
                                            pressing = null
                                            saveImage(msg)
                                        }
                                    } else if (!msg.isVoice) {
                                        BubbleMenuItem(Icons.Outlined.ContentPaste, "复制") {
                                            if (!copySensitiveText(msg.content)) {
                                                clipboard.setText(AnnotatedString(msg.content))
                                            }
                                            showMessage("已复制")
                                            pressing = null
                                        }
                                    }
                                    // 只从自己这边去掉，对方照样看得到；删了找不回来，先问一句（弹窗在下面 deleting 那里）
                                    BubbleMenuItem(Icons.Outlined.Delete, "删除") {
                                        pressing = null
                                        deleting = msg
                                    }
                                }
                            }
                        }
                    }
                    is ChatRow.Sending -> {
                        val out = row.out
                        // 这张图在本地的那份缩略图（拍的那张要解码，稍后才补上）
                        val pending by out.pending
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // 状态在气泡左边（照微信）：转圈 = 正在发；红色感叹号 = 没发出去，点一下重发
                                if (out.failed) {
                                    Box(
                                        Modifier.size(36.dp).clip(CircleShape).clickable { resend(out) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Filled.Error,
                                            contentDescription = "发送失败，点一下重新发送",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                } else {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                }
                                Spacer(Modifier.width(8.dp))
                                // 点一下图片是放大看本地的这张；还没发出去的没有长按菜单（引用、复制、删除等它真正发出去再说）
                                ChatBubble(
                                    message = out.view,
                                    images = images,
                                    repo = repo,
                                    onSessionExpired = onSessionExpired,
                                    onClick = { out.pending.value?.let { previewing = it } },
                                    playing = false,
                                    onLongPress = {},
                                    local = true,
                                    localBitmap = pending?.preview,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 相册里选好、还没发的图片：挂在输入栏上面。点图放大看，点角上的 × 撤掉
        if (pending.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 4.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pending.forEach { image ->
                    key(image) {
                        PendingThumb(image, onOpen = { previewing = image }, onRemove = { pending.remove(image) })
                    }
                }
            }
        }

        // 正在引用的那一条：点它跳回原消息，点右边取消引用
        quoting?.let { q ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { scope.launch { jumpTo(q.id) } }
                    .padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "引用 ${if (q.mine) member.displayName else conversation.peerName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        q.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { quoting = null }) { Icon(Icons.Outlined.Close, contentDescription = "取消引用") }
            }
        }

        // 有文字、或者挂着没发的图片，就能发
        val canSend = input.isNotBlank() || pending.isNotEmpty()

        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 6.dp, top = 2.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            // 左边是语音：点一下在「打字」和「按住说话」之间切换
            IconButton(onClick = {
                voiceMode = !voiceMode
                if (voiceMode) {
                    // 换成「按住说话」就没有输入框了，面板跟着收起
                    panel = null
                    keyboard?.hide()
                }
            }) {
                Icon(
                    if (voiceMode) Icons.Outlined.Keyboard else Icons.Outlined.KeyboardVoice,
                    contentDescription = if (voiceMode) "切换到键盘" else "语音",
                )
            }
            if (voiceMode) {
                HoldToTalkBar(
                    modifier = Modifier.weight(1f),
                    onHoldStart = { startTalking() },
                    onSlide = { slideCancel = it },
                    onHoldEnd = { finishTalking(it) },
                )
            } else {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("输入消息…", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.weight(1f),
                    // 文字长了往下换行，输入框跟着长高；长到 INPUT_MAX_LINES 行就不再长，在里面滚动
                    minLines = 1,
                    maxLines = INPUT_MAX_LINES,
                    // 键盘上的回车就是「发送」
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    interactionSource = fieldInteraction,
                )
            }
            // 右边：表情、加号，再有东西要发（文字或挂着的图片）的时候多一个「发送」。
            // 加号一直在：挂着图片的时候还能接着从相册里再选几张
            IconButton(onClick = {
                panel = if (panel == ChatPanel.EMOJI) null else ChatPanel.EMOJI
                if (panel == ChatPanel.EMOJI) {
                    voiceMode = false
                    keyboard?.hide()
                }
            }) {
                Icon(
                    Icons.Outlined.EmojiEmotions,
                    contentDescription = "表情",
                    tint = if (panel == ChatPanel.EMOJI) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                )
            }
            IconButton(onClick = {
                panel = if (panel == ChatPanel.PLUS) null else ChatPanel.PLUS
                if (panel == ChatPanel.PLUS) {
                    voiceMode = false
                    keyboard?.hide()
                }
            }) {
                Icon(
                    Icons.Outlined.Add,
                    contentDescription = "相册和拍照",
                    tint = if (panel == ChatPanel.PLUS) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                )
            }
            if (panel == null && canSend) {
                Button(
                    onClick = { send() },
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                    modifier = Modifier.height(44.dp),
                ) { Text("发送") }
            }
        }

        // 面板在输入栏下面、键盘原来的位置：开的时候从上往下展开，把输入栏和聊天记录一起往上顶；
        // 收起的时候反过来，输入栏回到最下面。一次只开一个，收起的动画期间还画着刚才那个面板
        AnimatedVisibility(
            visible = panel != null,
            enter = expandVertically(animationSpec = tween(PANEL_ANIM_MS)),
            exit = shrinkVertically(animationSpec = tween(PANEL_ANIM_MS)),
        ) {
            Column(Modifier.fillMaxWidth()) {
                HorizontalDivider()
                when (panel ?: lastPanel) {
                    ChatPanel.EMOJI -> EmojiPanel(
                        onPick = { input += it },
                        onDelete = { input = dropLastEmoji(input) },
                        canSend = canSend,
                        onSend = { send() },
                    )
                    ChatPanel.PLUS -> PlusPanel(
                        onAlbum = { panel = null; pickImage() },
                        onCamera = { panel = null; cameraOpen = true },
                    )
                }
            }
        }
    }

    // 按住说话时盖在聊天上面的提示：松开发送；往上滑了变成松开取消
    if (recording) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Surface(shape = RoundedCornerShape(16.dp), color = Color.Black.copy(alpha = 0.72f)) {
                Column(
                    Modifier.padding(horizontal = 28.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        if (slideCancel) Icons.AutoMirrored.Outlined.Backspace else Icons.Outlined.Mic,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        if (slideCancel) "松开 取消" else "松开 发送",
                        color = Color.White,
                        fontWeight = FontWeight.Medium,
                    )
                    Text("$recordSeconds″", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }

    // 看大图：全屏看，底下有「保存到相册」，点一下或按返回关掉
    viewing?.let { photo ->
        ChatImageViewer(photo, images[photo.id], repo, onSessionExpired, onDismiss = { viewing = null })
    }

    // 放大看一张还没发出去的图：复用全屏看图（支持缩放，点一下或按返回关掉；图还挂着，不会因此发出去或被撤掉）
    previewing?.let { image ->
        FullScreenImage(image.preview, null, "", onDismiss = { previewing = null })
    }

    // 拍照页盖在整个聊天页上面：拍完先进预览，点了「发送」才发；关掉就回到聊天
    if (cameraOpen) {
        CameraCapture(
            onPhoto = {
                cameraOpen = false
                shot = it
            },
            onClose = { cameraOpen = false },
            onUnavailable = {
                cameraOpen = false
                showMessage(it)
            },
        )
    }
    shot?.let { photo ->
        PhotoConfirm(
            bytes = photo.bytes,
            onRetake = {
                shot = null
                cameraOpen = true
            },
            onSend = {
                shot = null
                sendImage(photo)
            },
            onCancel = { shot = null },
        )
    }
    // 删除之前问一句：删了本机就找不回来了（服务端上那条还在，对方照样看得到）
    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除这条消息？") },
            text = { Text("只从你的聊天记录里去掉，对方仍然看得到。") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    deleteMessage(target)
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
        )
    }
}

/**
 * 拍完的预览（照微信）：整屏看这张照片，底下「重拍」「发送」，左上角 × 是不要这张了。
 * 点「发送」照片才发出去；没点之前按返回等于取消
 */
@Composable
private fun PhotoConfirm(
    bytes: ByteArray,
    onRetake: () -> Unit,
    onSend: () -> Unit,
    onCancel: () -> Unit,
) {
    var photo by remember(bytes) { mutableStateOf<ImageBitmap?>(null) }
    var broken by remember(bytes) { mutableStateOf(false) }
    // 这一页是全黑的：系统栏的图标临时换成浅色，关掉时恢复
    DisposableEffect(Unit) {
        pushDarkSystemBars()
        onDispose { popDarkSystemBars() }
    }
    BackHandler(enabled = true) { onCancel() }
    LaunchedEffect(bytes) {
        // 拍出来的原图动辄好几 MB，先解一个够看的
        val decoded = withContext(Dispatchers.Default) { decodeImageScaled(bytes, 1600) }
        if (decoded == null) broken = true else photo = decoded
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            photo != null -> Image(bitmap = photo!!, contentDescription = "刚拍的照片", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            broken -> Text("这张照片看不了，重拍一张吧", color = Color.White, modifier = Modifier.align(Alignment.Center))
            else -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), color = Color.White, strokeWidth = 2.dp)
        }
        IconButton(onClick = onCancel, modifier = Modifier.align(Alignment.TopStart).statusBarsPadding()) {
            Icon(Icons.Outlined.Close, contentDescription = "不要这张了", tint = Color.White)
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 48.dp, vertical = 28.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onRetake) {
                Text("重拍", color = Color.White, style = MaterialTheme.typography.bodyLarge)
            }
            Button(onClick = onSend, enabled = photo != null, shape = RoundedCornerShape(22.dp)) {
                Text("发送", Modifier.padding(horizontal = 12.dp))
            }
        }
    }
}

/** 看聊天里的一张大图：全屏看，底下有「保存到相册」（存的是服务端上那张原图，不是列表里的缩略图） */
@Composable
private fun ChatImageViewer(
    photo: MessageView,
    bitmap: ImageBitmap?,
    repo: OneRepository,
    onSessionExpired: () -> Unit,
    onDismiss: () -> Unit,
) {
    var bytes by remember(photo.id) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(photo.id) {
        try {
            bytes = repo.fetchMessageImage(photo.id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: SessionExpiredException) {
            onSessionExpired()
        } catch (e: Exception) {
            // 取不到原图就不出「保存」那一栏，看图不受影响
            AppLog.d("chat", "image-bytes-fail ${e::class.simpleName}")
        }
    }
    bitmap?.let { FullScreenImage(it, bytes, "ONE_chat_${photo.id}_${fileStamp()}.${imageExtOf(bytes)}", onDismiss) }
}

private fun imageExtOf(bytes: ByteArray?): String {
    if (bytes == null || bytes.size < 12) return "jpg"
    return when {
        bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "png"
        bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() && bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
            bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() && bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte() -> "webp"
        bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() && bytes[2] == 0x46.toByte() -> "gif"
        else -> "jpg"
    }
}

/**
 * 长按气泡弹出的菜单。不用 DropdownMenu：那个是盖在锚点上的，而且按整行算位置，自己的消息也弹到左边去。
 * 这里弹在长按的那一条气泡的正下方（下面放不下就弹在上面），自己的消息右对齐、别人的左对齐。
 * 和以前一样不抢窗口焦点：抢的话键盘会先收起来、菜单关掉又弹回去，输入栏一跳一跳的
 */
@Composable
private fun BubbleMenu(expanded: Boolean, mine: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (!expanded) return
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    Popup(
        popupPositionProvider = BubbleMenuPosition(mine, gap),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = false),
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.width(IntrinsicSize.Max).widthIn(min = 136.dp), content = content)
        }
    }
}

/** 菜单弹在气泡的正下方（下面放不下就弹在上面）；自己的消息右对齐，别人的左对齐；都不出窗口 */
private class BubbleMenuPosition(private val mine: Boolean, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val x = (if (mine) anchorBounds.right - popupContentSize.width else anchorBounds.left).coerceIn(0, maxX)
        val below = anchorBounds.bottom + gap
        val maxY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
        val y = (if (below + popupContentSize.height <= windowSize.height) below else anchorBounds.top - gap - popupContentSize.height)
            .coerceIn(0, maxY)
        return IntOffset(x, y)
    }
}

/** 长按菜单里的一行：图标 + 字 */
@Composable
private fun BubbleMenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 18.dp)
            .heightIn(min = 46.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** 「+」面板里的一个入口：圆角方块图标 + 名字 */
@Composable
private fun PlusTile(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    // 图标和下面的字一起可点（只点得到图标的话，点字没反应像坏了）
    Column(
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(60.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(28.dp))
            }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 挂在输入栏上面的那张没发出去的图：方形缩略图，点图放大看，右上角的 × 撤掉 */
@Composable
private fun PendingThumb(image: PendingImage, onOpen: () -> Unit, onRemove: () -> Unit) {
    // 外面留出一圈，让探出缩略图一角的 × 不会被挤掉
    Box(Modifier.padding(top = 10.dp, end = 10.dp)) {
        Image(
            bitmap = image.preview,
            contentDescription = "待发送的图片",
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(80.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpen),
        )
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = 10.dp, y = (-10).dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.65f))
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Close, contentDescription = "撤掉这张图", tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

/** 「+」面板：相册 / 拍照。和表情面板一样高，两个面板换来换去时输入栏不动 */
@Composable
private fun PlusPanel(onAlbum: () -> Unit, onCamera: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(PANEL_HEIGHT).padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        PlusTile(Icons.Outlined.Image, "相册", onAlbum)
        PlusTile(Icons.Outlined.PhotoCamera, "拍照", onCamera)
    }
}

/** 「按住 说话」那一条：按下去开始录，松开发出去；按着的时候往上滑是取消 */
@Composable
private fun HoldToTalkBar(
    modifier: Modifier,
    onHoldStart: () -> Unit,
    /** 手指往上滑出取消范围了（true）/ 又滑回来了（false） */
    onSlide: (cancelled: Boolean) -> Unit,
    onHoldEnd: (cancelled: Boolean) -> Unit,
) {
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .pointerInput(Unit) {
                val cancelDistance = 90.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    onHoldStart()
                    var cancelled = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!pressed.pressed) break
                        val nowCancelled = pressed.position.y < -cancelDistance
                        if (nowCancelled != cancelled) {
                            cancelled = nowCancelled
                            onSlide(cancelled)
                        }
                    }
                    onHoldEnd(cancelled)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text("按住 说话", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}

/** 表情面板：一格格的 emoji，点一下加到输入框最后；最后一格是删除。输入框里有文字的话右上角能直接发 */
@Composable
private fun EmojiPanel(onPick: (String) -> Unit, onDelete: () -> Unit, canSend: Boolean, onSend: () -> Unit) {
    Column(Modifier.fillMaxWidth().height(PANEL_HEIGHT)) {
        // 顶上这一行的高度一直留着：选了第一个表情之后「发送」才出现，格子不能跟着往下跳
        Row(
            Modifier.fillMaxWidth().height(44.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canSend) TextButton(onClick = onSend) { Text("发送") }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(8),
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            items(CHAT_EMOJIS) { emoji ->
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clickable { onPick(emoji) }, contentAlignment = Alignment.Center) {
                    Text(emoji, style = MaterialTheme.typography.headlineSmall)
                }
            }
            item {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clickable(onClick = onDelete), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Outlined.Backspace, contentDescription = "删除", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * 语音消息的内容：一道声波 + 多少秒。没在放时声波是静止的，放的时候三道弧一前一后地亮。
 * 别人发来的声波在左、秒数在右，自己的反过来（照微信）。气泡随时长变长一点，一眼看得出哪条长
 */
@Composable
private fun VoiceBubble(message: MessageView, playing: Boolean) {
    val seconds = message.audioSec ?: 0
    val width = (96 + minOf(seconds, VOICE_MAX_SEC) * 1.4f).dp
    val tint = LocalContentColor.current
    Row(
        modifier = Modifier.width(width).height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (message.mine) {
            Text("$seconds″", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            SoundWave(mine = true, playing = playing, tint = tint)
        } else {
            SoundWave(mine = false, playing = playing, tint = tint)
            Spacer(Modifier.width(12.dp))
            Text("$seconds″", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
        }
    }
}

/** 三道弧的半径（从小到大）；没在放时一道比一道淡 */
private val VOICE_ARC_RADII = listOf(3.5.dp, 7.dp, 10.5.dp)
private val VOICE_ARC_IDLE_ALPHA = listOf(1f, 0.55f, 0.3f)

/** 声波图标：一个小点 + 三道弧，朝右（别人的）或朝左（自己的）。放的时候一道一道地亮，没放时静止 */
@Composable
private fun SoundWave(mine: Boolean, playing: Boolean, tint: Color) {
    // 动画只在放的时候建：没放的语音不占帧
    val waves = if (playing) {
        val transition = rememberInfiniteTransition(label = "voice")
        List(VOICE_ARC_RADII.size) { i ->
            transition.animateFloat(
                initialValue = 0.15f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(380, delayMillis = i * 150, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "wave$i",
            )
        }
    } else null
    Canvas(Modifier.size(22.dp)) {
        val origin = if (mine) Offset(size.width - 3.dp.toPx(), center.y) else Offset(3.dp.toPx(), center.y)
        drawCircle(tint, radius = 1.6.dp.toPx(), center = origin)
        VOICE_ARC_RADII.forEachIndexed { i, radius ->
            val r = radius.toPx()
            drawArc(
                color = tint,
                // 朝右的弧从 -40° 到 40°；朝左的是它在竖线上的镜像
                startAngle = if (mine) 140f else -40f,
                sweepAngle = 80f,
                useCenter = false,
                topLeft = Offset(origin.x - r, origin.y - r),
                size = Size(r * 2, r * 2),
                alpha = waves?.getOrNull(i)?.value ?: VOICE_ARC_IDLE_ALPHA[i],
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}

/**
 * 一条消息的气泡。文字消息带引用时上面多一块引用；图片消息是一张图（先按宽高留好位置，取到后换上）；
 * 语音是一道声波 + 多少秒。
 * 点和长按都在整块气泡上（文字周围的留白、下面时间那一小块也算），不是只有文字：长按弹出「引用 / 复制 / 保存 / 删除」。
 * 只有一张图、没带引用的消息不要气泡框，就是一张圆角图（照微信）；带引用的图和文字在一起，才有框
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatBubble(
    message: MessageView,
    images: SnapshotStateMap<Long, ImageBitmap>,
    repo: OneRepository,
    onSessionExpired: () -> Unit,
    /** 点一下气泡（看大图、放 / 停由外面按消息类型分） */
    onClick: () -> Unit,
    /** 这条语音是不是正在放 */
    playing: Boolean,
    onLongPress: () -> Unit,
    /** 还没发出去的那条（见 Outgoing）：图片用的是本地的那份缩略图 localBitmap，不去服务端取 */
    local: Boolean = false,
    localBitmap: ImageBitmap? = null,
) {
    val shape = RoundedCornerShape(14.dp)
    val bare = message.isImage && message.quoteId == null
    if (bare) {
        Column(
            modifier = Modifier
                .widthIn(max = 280.dp)
                .clip(shape)
                .combinedClickable(
                    // 图上不要点按的涟漪：盖在图片上很花
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick,
                    onLongClick = onLongPress,
                ),
        ) {
            ChatImage(message, images, repo, onSessionExpired, shape, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), local, localBitmap)
            TimeLabel(message, Modifier.padding(top = 3.dp, end = 2.dp))
        }
        return
    }
    Surface(
        color = if (message.mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        shape = shape,
        // 点、长按挂在整块气泡上。clip 放在 combinedClickable 前面，按下去的涟漪才不会溢出圆角
        // （这个版本的 Surface 没有带长按的重载，只能自己挂）
        modifier = Modifier
            .widthIn(max = 280.dp)
            .clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongPress),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            // 引用的那一条：谁说的 + 摘要
            if (message.quoteId != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.padding(bottom = 6.dp),
                ) {
                    Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                        Text(
                            message.quoteName ?: "",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            message.quoteText ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (message.isImage) {
                ChatImage(message, images, repo, onSessionExpired, RoundedCornerShape(10.dp), MaterialTheme.colorScheme.surface.copy(alpha = 0.4f), local, localBitmap)
            } else if (message.isVoice) {
                VoiceBubble(message, playing)
            } else {
                Text(message.content, style = MaterialTheme.typography.bodyMedium)
            }
            TimeLabel(message, Modifier)
        }
    }
}

/** 气泡里的时刻：日期由分隔线交代，这里只显示几点几分，靠右下角 */
@Composable
private fun ColumnScope.TimeLabel(message: MessageView, modifier: Modifier) {
    Text(
        DateUtil.timeOf(message.createdAt),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.align(Alignment.End),
    )
}

/** 图片消息的气泡内容：先按服务端给的宽高留位置，图取回来再换上（点、长按都在整块气泡上，见 ChatBubble） */
@Composable
private fun ChatImage(
    message: MessageView,
    images: SnapshotStateMap<Long, ImageBitmap>,
    repo: OneRepository,
    onSessionExpired: () -> Unit,
    shape: Shape,
    /** 图还没取回来时垫的颜色 */
    placeholder: Color,
    /** 还没发出去的那条（见 Outgoing）：图用本地的 localBitmap，不去服务端取 */
    local: Boolean = false,
    localBitmap: ImageBitmap? = null,
) {
    val bitmap = if (local) localBitmap else images[message.id]
    // 气泡里图片最大 220 × 260，按原比例缩在里面。还没发出去的图（拍的那张）宽高可能还不知道：有缩略图了按它的算
    val maxW = 220.dp
    val maxH = 260.dp
    val w = message.imageW ?: if (local) bitmap?.width else null
    val h = message.imageH ?: if (local) bitmap?.height else null
    val ratio = if (w != null && h != null && w > 0 && h > 0) w.toFloat() / h else 1f
    val (width, height) = if (ratio >= 1f) {
        maxW to (maxW / ratio).coerceIn(80.dp, maxH)
    } else {
        (maxH * ratio).coerceIn(80.dp, maxW) to maxH
    }
    var failed by remember(message.id) { mutableStateOf(false) }

    LaunchedEffect(message.id) {
        if (local || bitmap != null || failed) return@LaunchedEffect
        try {
            val bytes = repo.fetchMessageImage(message.id)
            val decoded = decodeImageScaled(bytes, 1080) ?: throw IllegalStateException("decode failed")
            if (images.size >= 40) {
                images.keys.firstOrNull { it != message.id }?.let { images.remove(it) }
            }
            images[message.id] = decoded
        } catch (e: CancellationException) {
            throw e
        } catch (_: SessionExpiredException) {
            onSessionExpired()
        } catch (e: Exception) {
            AppLog.d("chat", "image-fail ${e::class.simpleName}")
            failed = true
        }
    }

    Box(
        modifier = Modifier.size(width, height).clip(shape).background(placeholder),
        contentAlignment = Alignment.Center,
    ) {
        when {
            // 撑满留好的位置（位置本来就是按这张图的比例留的），不撑满的话图会按原始像素缩在中间
            bitmap != null -> Image(
                bitmap = bitmap,
                contentDescription = "图片消息",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            failed -> Text("图片加载失败", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }
    }
}
