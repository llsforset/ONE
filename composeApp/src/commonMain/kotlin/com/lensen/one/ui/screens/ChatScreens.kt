package com.lensen.one.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lensen.one.data.AppLog
import com.lensen.one.data.ConversationView
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.MessageView
import com.lensen.one.data.OneRepository
import com.lensen.one.data.PushEvents
import com.lensen.one.data.SessionExpiredException
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.EmptyHint
import com.lensen.one.ui.PlainNextKeyboard
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.dialogCall
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

/**
 * 聊天详情：打开时先显示本地缓存里的记录并全量刷新，之后每 3 秒增量轮询；
 * 长连接推来这个会话的新消息时马上拉一次（这时不弹系统通知，人正在看）。
 * 退到后台后不再拉：新消息留着未读，回来时再拉。
 * 键盘弹出时整个页面（标题栏 + 消息 + 输入框）一起让到键盘上方。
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
    var messages by remember { mutableStateOf(repo.cachedMessages(member.id, conversation.id)) }
    var input by remember { mutableStateOf("") }
    var lastId by remember { mutableLongStateOf(messages.lastOrNull()?.id ?: 0L) }
    /** 已经标记过已读的消息 id */
    var readId by remember { mutableLongStateOf(0L) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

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
    LaunchedEffect(inForeground) {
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

    // 打开时直接定位到最新一条；之后来新消息平滑滚到底
    var jumped by remember { mutableStateOf(false) }
    LaunchedEffect(rows.size) {
        if (rows.isEmpty()) return@LaunchedEffect
        if (jumped) listState.animateScrollToItem(rows.lastIndex)
        else {
            listState.scrollToItem(rows.lastIndex)
            jumped = true
        }
    }

    fun send() {
        if (input.isBlank()) return
        val text = input
        input = ""
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                repo.sendMessage(conversation.id, text)
                poll(full = false)
            }
        }
    }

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
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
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
                            Surface(
                                color = if (msg.mine) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.widthIn(max = 280.dp),
                            ) {
                                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    Text(msg.content, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        // 日期已经由分隔线交代，气泡里只显示几点几分
                                        msg.createdAt?.take(16)?.takeLast(5) ?: "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.End,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("输入消息…") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                // 键盘上的回车就是「发送」
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
            )
            IconButton(onClick = { send() }) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "发送")
            }
        }
    }
}
