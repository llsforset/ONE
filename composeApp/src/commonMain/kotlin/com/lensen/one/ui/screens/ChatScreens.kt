package com.lensen.one.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.lensen.one.data.AppLog
import com.lensen.one.data.ConversationView
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.MessageView
import com.lensen.one.data.OneRepository
import com.lensen.one.data.SessionExpiredException
import com.lensen.one.ui.EmptyHint
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 消息：会话列表（先显示本地缓存再联网刷新；会话永久保留，消息 3 个月自动清理） */
@Composable
fun ChatListScreen(
    repo: OneRepository,
    member: MemberInfo,
    refreshTick: Int,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onOpenConversation: (ConversationView) -> Unit,
) {
    var conversations by remember { mutableStateOf(repo.cachedConversations(member.id)) }
    var loaded by remember { mutableStateOf(false) }
    var showNew by remember { mutableStateOf(false) }
    var peerChatId by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(refreshTick) {
        loadOr(onSessionExpired, showMessage, "chat-list") {
            conversations = repo.conversations(member.id)
        }
        loaded = true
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
        when {
            conversations.isNotEmpty() -> LazyColumn {
                items(conversations, key = { it.id }) { conv ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable { onOpenConversation(conv) }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    conv.peerName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "ID：${conv.peerChatId}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            conv.lastMessage?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        conv.lastMessageAt?.let {
                            Text(it.take(16), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp))
                }
            }
            // 首次联网完成前不显示空态，避免缓存为空时「没有会话」闪一下
            loaded -> EmptyHint("还没有会话，输入对方的 ID 发起聊天")
        }
    }

    if (showNew) {
        AlertDialog(
            onDismissRequest = { showNew = false },
            title = { Text("发起会话") },
            text = {
                OutlinedTextField(
                    value = peerChatId,
                    onValueChange = { peerChatId = it },
                    label = { Text("对方的聊天 ID（在对方的「我」页可见）") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            if (peerChatId.isBlank()) throw IllegalStateException("请输入对方 ID")
                            val conv = repo.createConversation(peerChatId)
                            showNew = false
                            onOpenConversation(conv)
                        }
                    }
                }) { Text("建立会话") }
            },
            dismissButton = { TextButton(onClick = { showNew = false }) { Text("取消") } },
        )
    }
}

/**
 * 聊天详情：打开时先显示本地缓存里的记录并全量刷新，之后每 3 秒增量轮询。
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
    var lastId by remember { mutableStateOf(messages.lastOrNull()?.id ?: 0L) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    /** full=true 全量拉取并以服务端为准；否则只取 lastId 之后的新消息 */
    suspend fun poll(full: Boolean) {
        val fresh = repo.messages(member.id, conversation.id, if (full) 0L else lastId)
        if (fresh.isEmpty()) return
        messages = if (full) fresh else (messages + fresh).distinctBy { it.id }
        lastId = messages.last().id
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

    LaunchedEffect(Unit) {
        loadOr(onSessionExpired, showMessage, "chat-detail") { poll(full = true) }
        while (true) {
            delay(3000)
            pollQuietly()
        }
    }

    // 打开时直接定位到最新一条；之后来新消息平滑滚到底
    var jumped by remember { mutableStateOf(false) }
    LaunchedEffect(messages.size) {
        if (messages.isEmpty()) return@LaunchedEffect
        if (jumped) listState.animateScrollToItem(messages.size - 1)
        else {
            listState.scrollToItem(messages.size - 1)
            jumped = true
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Text("←") }
            Column {
                Text(conversation.peerName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "ID：${conversation.peerChatId}",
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
            items(messages, key = { it.id }) { msg ->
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
                                msg.createdAt?.take(16) ?: "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp).imePadding(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("输入消息…") },
                modifier = Modifier.weight(1f),
                singleLine = true,
            )
            IconButton(
                onClick = {
                    if (input.isBlank()) return@IconButton
                    val text = input
                    input = ""
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            repo.sendMessage(conversation.id, text)
                            poll(full = false)
                        }
                    }
                },
            ) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "发送")
            }
        }
    }
}
