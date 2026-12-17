package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lensen.one.data.FeedbackView
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.SessionExpiredException
import com.lensen.one.ui.BackHandler
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.DiscardConfirmDialog
import com.lensen.one.ui.OnePalette
import com.lensen.one.ui.TagText
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.nameWithNote
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 一条反馈最多写多少字（和服务端一致） */
private const val FEEDBACK_MAX = 1000

/**
 * 使用反馈（「我 → 关于」里）：上面写一句提交，下面是提交记录。
 * 成员只看得到自己提的；管理员看得到本团队所有人提的，每条带着提交人，自己提的另标一个「我」。
 * 管理员打开这个页面，页面上有的这些条就都算看过了（「我」上的红点消掉）；比这一次看到的还新提的照样算没看过
 */
@Composable
fun FeedbackScreen(
    repo: OneRepository,
    me: MemberInfo,
    /** 别人刚提了一条（长连接推了「数据变了」）时加一：重新取一遍，新来的这条也一起看到 */
    refreshTick: Int = 0,
    /** 是否在前台且未锁屏（锁屏或后台时不自动 markSeen 消红点） */
    activeForeground: Boolean = true,
    /** 页面里看到过的都算看过了：红点消掉 */
    onSeen: () -> Unit = {},
    onClose: () -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    val isAdmin = me.role == "ADMIN"
    /** 反馈记录；null = 还没取回来 */
    var list by remember { mutableStateOf<List<FeedbackView>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var loadTick by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun requestClose() {
        if (text.isNotBlank()) showDiscard = true else onClose()
    }
    BackHandler(enabled = text.isNotBlank()) { showDiscard = true }

    LaunchedEffect(loadTick, refreshTick, activeForeground) {
        loadFailed = false
        // 取不到时 loadOr 返回 null：显示「重试」，不冒充「还没有反馈」
        val loaded = loadOr(onSessionExpired, showMessage, "feedback") { repo.feedback() }
        loadFailed = loaded == null
        list = loaded
        // 管理员：仅在前台未锁屏时记为已看，避免锁屏期间后台刷新误消红点
        val newest = loaded?.maxOfOrNull { it.id } ?: 0L
        if (isAdmin && activeForeground && newest > 0) {
            try {
                repo.feedbackSeen(newest)
                onSeen()
            } catch (e: CancellationException) {
                throw e
            } catch (_: SessionExpiredException) {
                onSessionExpired()
            } catch (_: Exception) {
            }
        }
    }

    fun submit() {
        if (submitting) return
        if (text.isBlank()) {
            showMessage("请先写点内容")
            return
        }
        scope.launch {
            submitting = true
            try {
                safeCall(setBusy, showMessage, onSessionExpired) {
                    repo.submitFeedback(text)
                    text = ""
                    showMessage("已提交，谢谢你的反馈")
                    loadTick++
                }
            } finally {
                submitting = false
            }
        }
    }

    DiscardConfirmDialog(
        show = showDiscard,
        onStay = { showDiscard = false },
        onDiscard = {
            showDiscard = false
            onClose()
        },
    )

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { requestClose() }) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭")
                }
                Text(
                    "使用反馈",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
            }
            // 键盘弹出时视口让到键盘上面，内容放不下可以滚
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(FEEDBACK_MAX) },
                    label = { Text("意见、建议，或遇到的问题", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    maxLines = 8,
                    supportingText = {
                        Row(Modifier.fillMaxWidth()) {
                            Text("提交后管理员能看到", Modifier.weight(1f))
                            Text("${text.length}/$FEEDBACK_MAX")
                        }
                    },
                )
                Button(
                    onClick = { submit() },
                    enabled = text.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) { Text("提交") }

                SettingHint(if (isAdmin) "本团队所有人提过的反馈" else "你提过的反馈", Modifier.padding(top = 8.dp))
                val items = list
                when {
                    // 还在加载、或者没取到：一行字（没取到的可以重试）
                    items == null -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (loadFailed) "反馈记录加载失败" else "加载中…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (loadFailed) TextButton(onClick = { loadTick++ }) { Text("重试") }
                    }
                    items.isEmpty() -> Text(
                        "还没有提交过反馈",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> Surface(shape = RoundedCornerShape(16.dp), color = OnePalette.colors.settingCard) {
                        Column {
                            items.forEachIndexed { index, f ->
                                if (index > 0) HorizontalDivider(Modifier.padding(start = 16.dp))
                                FeedbackItem(f, mine = f.memberId == me.id, showWho = isAdmin)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/** 一条反馈：谁、什么时候提的；下面是内容 */
@Composable
private fun FeedbackItem(f: FeedbackView, mine: Boolean, showWho: Boolean) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (showWho) {
                Text(
                    nameWithNote(f.memberName, f.memberRealName),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (mine) {
                    Spacer(Modifier.width(6.dp))
                    TagText("我", MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                DateUtil.dateTime(f.createdAt),
                style = MaterialTheme.typography.labelMedium,
                color = muted,
            )
        }
        Text(f.content, style = MaterialTheme.typography.bodyMedium)
    }
}
