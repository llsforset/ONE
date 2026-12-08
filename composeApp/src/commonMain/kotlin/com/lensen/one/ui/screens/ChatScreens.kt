package com.lensen.one.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardVoice
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupProperties
import com.lensen.one.data.AppLog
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
import com.lensen.one.data.rememberImagePicker
import com.lensen.one.ui.BackHandler
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.EmptyHint
import com.lensen.one.ui.PlainNextKeyboard
import com.lensen.one.ui.dialogCall
import com.lensen.one.ui.loadOr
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
import kotlinx.coroutines.withContext

/**
 * 消息：会话列表。先显示本地缓存再联网刷新，之后每 6 秒静默刷新一次（新消息、未读数不用切页签就能看到），
 * 长连接推来通知时马上刷新；也支持下拉刷新。会话永久保留，消息 3 个月自动清理。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    repo: OneRepository,
    member: MemberInfo,
    refreshTick: Int,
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
    val scope = rememberCoroutineScope()

    /** 静默刷新：失败不提示，会话过期才回登录页 */
    suspend fun refreshQuietly() {
        try {
            val fresh = repo.conversations(member.id)
            conversations = fresh
            onUnread(fresh.sumOf { it.unread })
        } catch (e: CancellationException) {
            throw e
        } catch (_: SessionExpiredException) {
            onSessionExpired()
        } catch (e: Exception) {
            AppLog.d("chat", "poll-fail ${e::class.simpleName}: ${e.message}")
        }
    }

    LaunchedEffect(refreshTick) {
        loadOr(onSessionExpired, showMessage, "chat-list") {
            repo.conversations(member.id).also { conversations = it }
        }
        loaded = true
        onUnread(conversations.sumOf { it.unread })
        // 轮询：静默刷新，失败不提示，会话过期才回登录页
        while (true) {
            delay(6_000)
            refreshQuietly()
        }
    }

    // 长连接推来通知：马上刷新，不用等下一次轮询
    LaunchedEffect(member.id) {
        PushEvents.notices.collect { refreshQuietly() }
    }

    fun createConversation() {
        val id = peerChatId.trim()
        // 自动生成的聊天 ID 是 8 位，但也可能有专门指定的短 ID（比如 000），所以放宽到 3–8 位
        if (!Regex("^[A-Z0-9]{3,8}$").matches(id)) {
            newError = "聊天 ID 是 3 到 8 位字母或数字"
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
                        val fresh = repo.conversations(member.id)
                        conversations = fresh
                        onUnread(fresh.sumOf { it.unread })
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
                conversations.isNotEmpty() -> LazyColumn {
                    items(conversations, key = { it.id }) { conv ->
                        val unread = conv.unread > 0
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickable { onOpenConversation(conv) }
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    conv.peerName,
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
                loaded -> EmptyHint("还没有会话。把你的聊天 ID 告诉对方，或在这里输入对方的 ID", "＋ 发起会话") { showNew = true }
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
                    label = { Text("对方的聊天 ID") },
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
}

/** 聊天详情里的一行：日期分隔线，或一条消息 */
private sealed interface ChatRow {
    data class Sep(val date: String) : ChatRow
    data class Msg(val message: MessageView) : ChatRow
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
 * 聊天详情：打开时先显示本地缓存里的记录并全量刷新，之后每 3 秒增量轮询；
 * 长连接推来这个会话的新消息时马上拉一次（这时不弹系统通知，人正在看）。
 * 退到后台后不再拉：新消息留着未读，回来时再拉。
 * 列表贴着最底下的时候（用户没有往上翻）：来新消息、键盘弹出屏幕变矮，都跟着留在最底下。
 * 输入栏照微信的排法：左边语音，中间输入框，右边表情和「+」。语音是「按住 说话」，松手发出去，往上滑取消；
 * 表情面板里是 emoji，点一下加到输入框里（发出去就是文字）；「+」里是相册和拍照：相册里选的图不马上发，
 * 先挂在输入栏上面，可以接着打字、点发送才发出去（文字一条、图片每张一条）；拍出来的照片直接发出去。
 * 面板开在输入栏下面（键盘原来的位置），把输入栏和聊天记录一起往上顶；点聊天区域，面板和键盘都收起、输入栏回到最下面。
 * 输入框像微信那样文字长了往下换行、跟着长高；长按一整块气泡可以引用它。
 */
@Composable
fun ChatDetailScreen(
    repo: OneRepository,
    member: MemberInfo,
    conversation: ConversationView,
    onClose: () -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    // 这里的状态都按会话 id 记：从一个会话换到另一个会话（比如点通知进来）时不会带着上一个的记录
    var messages by remember(conversation.id) { mutableStateOf(repo.cachedMessages(member.id, conversation.id)) }
    var input by remember(conversation.id) { mutableStateOf("") }
    var lastId by remember(conversation.id) { mutableLongStateOf(messages.lastOrNull()?.id ?: 0L) }
    /** 已经标记过已读的消息 id */
    var readId by remember(conversation.id) { mutableLongStateOf(0L) }
    /** 正要引用的那条消息：输入框上面显示一行，发出去的时候带上 */
    var quoting by remember(conversation.id) { mutableStateOf<MessageView?>(null) }
    /** 输入栏下面开着的面板：表情，或者「+」里的相册 / 拍照。null = 没开 */
    var panel by remember(conversation.id) { mutableStateOf<ChatPanel?>(null) }
    /** 长按着哪一条（弹出「引用 / 复制」） */
    var pressing by remember(conversation.id) { mutableStateOf<MessageView?>(null) }
    /** 点开看大图的那条图片消息 */
    var viewing by remember(conversation.id) { mutableStateOf<MessageView?>(null) }
    /** 相册里选好、还没发出去的图片：挂在输入栏上面，可以先打字，点发送才发出去 */
    val pending = remember(conversation.id) { mutableStateListOf<PendingImage>() }
    /** 正在放大看的、还没发出去的那张图 */
    var previewing by remember(conversation.id) { mutableStateOf<PendingImage?>(null) }
    /** 已经取到的图片，按消息 id 存：点开大图不用再取一遍 */
    val images = remember(conversation.id) { mutableStateMapOf<Long, ImageBitmap>() }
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

    val inForeground by PushEvents.inForeground.collectAsState()

    /** full=true 全量拉取并以服务端为准；否则只取 lastId 之后的新消息 */
    suspend fun poll(full: Boolean) {
        val fresh = repo.messages(member.id, conversation.id, if (full) 0L else lastId)
        if (fresh.isEmpty()) return
        messages = if (full) fresh else (messages + fresh).distinctBy { it.id }
        lastId = messages.last().id
        // 读到哪条就记到哪条：对方发来的新消息看过之后，列表上的未读角标随之消掉
        if (lastId > readId) {
            readId = lastId
            repo.markRead(conversation.id, lastId)
        }
    }

    suspend fun pollQuietly() {
        try {
            poll(full = false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: SessionExpiredException) {
            onSessionExpired()
        } catch (e: Exception) {
            AppLog.d("chat", "poll-fail ${e::class.simpleName}: ${e.message}")
        }
    }

    // 只在前台拉（回到前台时先全量对一遍）：在后台也拉的话，新消息会被当成「看过了」标掉已读，
    // 人其实没看到，角标却没了
    LaunchedEffect(conversation.id, inForeground) {
        if (!inForeground) return@LaunchedEffect
        loadOr(onSessionExpired, showMessage, "chat-detail") { poll(full = true) }
        while (true) {
            delay(3000)
            pollQuietly()
        }
    }

    // 告诉长连接服务「这个会话正开着」：它收到这个会话的通知时不弹系统通知，改由这里马上拉新消息。
    // App 在后台时这个会话不算「开着看」，通知照常弹
    LaunchedEffect(conversation.id) {
        PushEvents.visibleConversation.value = conversation.id
        try {
            PushEvents.notices.collect { notice ->
                if (notice.conversationId?.toLongOrNull() == conversation.id && inForeground) pollQuietly()
            }
        } finally {
            // 只清掉自己设的那个：中间可能已经被别的会话页面换掉了
            PushEvents.visibleConversation.compareAndSet(conversation.id, null)
        }
    }

    // 日期分隔线：换了一天就在前面插一条「今天 / 昨天 / x月x日」；气泡里只留时刻
    val rows = remember(messages) {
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

    /** 压小、上传、发出去。相册里选的和拍出来的照片最后都走这里 */
    suspend fun sendUploadedImage(bytes: ByteArray, quoteId: Long?) {
        val compressed = withContext(Dispatchers.Default) { compressForChat(bytes) }
            ?: throw IllegalStateException("这张图片处理不了，换一张试试")
        val uploaded = repo.uploadImage(compressed.bytes, "chat_${Clock.System.now().toEpochMilliseconds()}.jpg", "image/jpeg")
        repo.sendImage(
            conversation.id,
            uploaded.path,
            compressed.width.takeIf { it > 0 },
            compressed.height.takeIf { it > 0 },
            quoteId,
        )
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

    /** 发送：文字一条、挂着的图片每张一条，文字在前；引用跟着第一条发出去 */
    fun send() {
        val text = input.trim()
        if (text.isEmpty() && pending.isEmpty()) return
        val quote = quoting
        val attached = pending.toList()
        input = ""
        quoting = null
        pending.clear()
        stickToBottom = true
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                if (text.isNotEmpty()) repo.sendMessage(conversation.id, text, quote?.id)
                attached.forEachIndexed { i, image ->
                    sendUploadedImage(image.bytes, quote?.id.takeIf { text.isEmpty() && i == 0 })
                }
                poll(full = false)
            }
        }
    }

    /** 发一张拍出来的照片：压小、传上去、发出去，没有预览和确认这一步 */
    fun sendImage(bytes: ByteArray) {
        val quote = quoting
        quoting = null
        stickToBottom = true
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                sendUploadedImage(bytes, quote?.id)
                poll(full = false)
            }
        }
    }

    /** 发一条语音：先传上去，再发出去 */
    fun sendVoice(voice: RecordedVoice) {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                // 和图片同一个上传接口；m4a 是安卓录出来的格式
                val uploaded = repo.uploadImage(voice.bytes, "voice_${Clock.System.now().toEpochMilliseconds()}.m4a", "audio/mp4")
                stickToBottom = true
                repo.sendVoice(conversation.id, uploaded.path, voice.seconds, quoting?.id)
                quoting = null
                poll(full = false)
            }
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

    /** 点一条语音：没在放就放，正在放就停；同一时间只放一条 */
    fun togglePlay(msg: MessageView) {
        if (playingId == msg.id) {
            player.stop()
            return
        }
        player.stop()
        playingId = msg.id
        scope.launch {
            try {
                val bytes = repo.fetchMessageAudio(msg.id)
                // 取的这会儿又点了别的（或者关了页面）：这条不放了
                if (playingId == msg.id) player.play(bytes) { playingId = 0L }
            } catch (e: CancellationException) {
                throw e
            } catch (_: SessionExpiredException) {
                playingId = 0L
                onSessionExpired()
            } catch (e: Exception) {
                playingId = 0L
                AppLog.d("chat", "voice-fail ${e::class.simpleName}: ${e.message}")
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
    LaunchedEffect(fieldInteraction) {
        fieldInteraction.interactions.collect {
            if (it is PressInteraction.Release) panel = null
        }
    }

    val pickImage = rememberImagePicker { bytes, mime, name -> addPending(bytes, mime, name) }
    /** 应用内的拍照页开着：按一下快门照片就直接发出去 */
    var cameraOpen by remember(conversation.id) { mutableStateOf(false) }

    // 一次关一层：拍照页 → 待发图片的大图 → 已发图片的大图 → 引用菜单 → 面板 → 语音
    // （引用菜单不抢窗口焦点，返回键会走到这里，得自己关它）
    BackHandler(enabled = panel != null || pressing != null || viewing != null || previewing != null || cameraOpen || voiceMode) {
        when {
            cameraOpen -> cameraOpen = false
            previewing != null -> previewing = null
            viewing != null -> viewing = null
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
                Text(conversation.peerName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "聊天 ID：${conversation.peerChatId}",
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
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(rows, key = { if (it is ChatRow.Sep) "sep-${it.date}" else (it as ChatRow.Msg).message.id }) { row ->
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
                            // 长按弹出的菜单。不让它抢窗口焦点：抢的话键盘会先收起来、菜单关掉又弹回去，输入栏一跳一跳的
                            DropdownMenu(
                                expanded = pressing?.id == msg.id,
                                onDismissRequest = { pressing = null },
                                properties = PopupProperties(focusable = false),
                            ) {
                                DropdownMenuItem(
                                    text = { Text("引用") },
                                    onClick = {
                                        quoting = msg
                                        pressing = null
                                    },
                                )
                                if (!msg.isImage && !msg.isVoice) {
                                    DropdownMenuItem(
                                        text = { Text("复制") },
                                        onClick = {
                                            clipboard.setText(AnnotatedString(msg.content))
                                            showMessage("已复制")
                                            pressing = null
                                        },
                                    )
                                }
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
                        "引用 ${q.quoteName ?: conversation.peerName}",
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
                    placeholder = { Text("输入消息…") },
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

    // 看大图：盖住整个聊天页面，点一下或按返回关掉
    viewing?.let { photo ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable { viewing = null },
            contentAlignment = Alignment.Center,
        ) {
            images[photo.id]?.let {
                Image(bitmap = it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
    }

    // 放大看一张还没发出去的图：盖住整个聊天页面，点一下或按返回关掉（图还挂着，不会因此发出去或被撤掉）
    previewing?.let { image ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .clickable { previewing = null },
            contentAlignment = Alignment.Center,
        ) {
            Image(bitmap = image.preview, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }

    // 拍照页盖在整个聊天页上面：拍到的照片直接发，关掉就回到聊天
    if (cameraOpen) {
        CameraCapture(
            onPhoto = {
                cameraOpen = false
                sendImage(it)
            },
            onClose = { cameraOpen = false },
            onUnavailable = {
                cameraOpen = false
                showMessage(it)
            },
        )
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

/** 语音消息的内容：一个播放 / 停止的图标 + 多少秒，气泡随时长变长一点（点、长按都在整块气泡上，见 ChatBubble） */
@Composable
private fun VoiceBubble(message: MessageView, playing: Boolean) {
    val seconds = message.audioSec ?: 0
    // 1 秒和 60 秒的气泡不一样长，一眼看得出哪条长；最短 76dp
    val width = (72 + minOf(seconds, VOICE_MAX_SEC) * 1.6f).dp
    Row(
        modifier = Modifier.width(width).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(
            if (playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
            contentDescription = if (playing) "停止" else "播放",
            modifier = Modifier.size(22.dp),
        )
        // 放的时候也显示秒数（写「播放中」在短语音的窄气泡里会折行），只换左边的图标
        Text("$seconds″", style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * 一条消息的气泡。文字消息带引用时上面多一块引用；图片消息是一张图（先按宽高留好位置，取到后换上）；
 * 语音是一个播放按钮 + 多少秒。
 * 点和长按都在整块气泡上（文字周围的留白、下面时间那一小块也算），不是只有文字：长按弹出「引用 / 复制」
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
) {
    val shape = RoundedCornerShape(14.dp)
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
                ChatImage(message, images, repo, onSessionExpired)
            } else if (message.isVoice) {
                VoiceBubble(message, playing)
            } else {
                Text(message.content, style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                // 日期已经由分隔线交代，气泡里只显示几点几分；靠右下角
                message.createdAt?.take(16)?.takeLast(5) ?: "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.End),
            )
        }
    }
}

/** 图片消息的气泡内容：先按服务端给的宽高留位置，图取回来再换上（点、长按都在整块气泡上，见 ChatBubble） */
@Composable
private fun ChatImage(
    message: MessageView,
    images: SnapshotStateMap<Long, ImageBitmap>,
    repo: OneRepository,
    onSessionExpired: () -> Unit,
) {
    // 气泡里图片最大 220 × 260，按原比例缩在里面
    val maxW = 220.dp
    val maxH = 260.dp
    val ratio = if (message.imageW != null && message.imageH != null && message.imageW > 0 && message.imageH > 0) {
        message.imageW.toFloat() / message.imageH
    } else 1f
    val width = if (ratio >= 1f) maxW else maxOf(maxW, maxH * ratio)
    val height = if (ratio >= 1f) maxOf(maxW, maxH / ratio) else maxH
    var failed by remember(message.id) { mutableStateOf(false) }
    val bitmap = images[message.id]

    LaunchedEffect(message.id) {
        if (bitmap != null || failed) return@LaunchedEffect
        try {
            val bytes = repo.fetchMessageImage(message.id)
            images[message.id] = decodeImageScaled(bytes, 1080) ?: throw IllegalStateException("decode failed")
        } catch (e: CancellationException) {
            throw e
        } catch (_: SessionExpiredException) {
            onSessionExpired()
        } catch (e: Exception) {
            AppLog.d("chat", "image-fail ${e::class.simpleName}: ${e.message}")
            failed = true
        }
    }

    Box(
        modifier = Modifier
            .size(width, height)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.4f)),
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
