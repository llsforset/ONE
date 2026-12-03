package com.lensen.one

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubble
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.lensen.one.data.ApiClient
import com.lensen.one.data.ConversationView
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.TokenStore
import com.lensen.one.ui.LoadingOverlay
import com.lensen.one.ui.OneTheme
import com.lensen.one.ui.applySystemBarsTheme
import com.lensen.one.ui.screens.AddBillScreen
import com.lensen.one.ui.screens.AddTodoScreen
import com.lensen.one.ui.screens.BillEntry
import com.lensen.one.ui.screens.CalendarScreen
import com.lensen.one.ui.screens.ChatDetailScreen
import com.lensen.one.ui.screens.ChatListScreen
import com.lensen.one.ui.screens.LoginScreen
import com.lensen.one.ui.screens.MeScreen
import com.lensen.one.ui.screens.RecordDetailScreen
import com.lensen.one.ui.screens.ReviewScreen
import com.lensen.one.ui.screens.SettingsScreen
import kotlinx.coroutines.launch

@Composable
fun App() {
    val tokenStore = remember { TokenStore() }
    var darkMode by remember { mutableStateOf(tokenStore.readDarkTheme() ?: false) }
    // 系统状态栏 / 导航栏的图标颜色跟着 App 的深浅色走（应用内开关可能和系统设置不一致）
    LaunchedEffect(darkMode) { applySystemBarsTheme(darkMode) }
    OneTheme(darkTheme = darkMode) {
        val repo = remember { OneRepository(ApiClient(tokenStore)) }
        var member by remember { mutableStateOf<MemberInfo?>(null) }
        var booting by remember { mutableStateOf(true) }
        var offline by remember { mutableStateOf(false) }
        var bootTick by remember { mutableIntStateOf(0) }

        LaunchedEffect(bootTick) {
            val stored = tokenStore.read()
            if (stored == null) {
                booting = false
                return@LaunchedEffect
            }
            try {
                repo.setBaseUrl(stored.baseUrl)
                member = repo.me()
                offline = false
            } catch (_: Exception) {
                // 会话确实失效时 ApiClient 已清空本地会话 → 登录页；只是网络不可用则保留会话，提示重试
                offline = tokenStore.read() != null
            } finally {
                booting = false
            }
        }

        when {
            booting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            member != null -> MainScreen(
                repo = repo,
                member = member!!,
                darkMode = darkMode,
                onThemeChanged = { v ->
                    darkMode = v
                    tokenStore.writeDarkTheme(v)
                },
                onLogout = {
                    tokenStore.clear()
                    repo.clearCache()
                    member = null
                },
                onMemberUpdated = { member = it },
            )
            offline -> Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    "网络不可用，请检查网络连接",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = {
                    booting = true
                    bootTick++
                }) { Text("重试") }
            }
            else -> LoginScreen(repo, tokenStore, onLoggedIn = { member = it })
        }
    }
}

/** 底部四栏：信息 ｜ 日历 ｜ 审核 ｜ 我 */
private enum class MainTab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    CHAT("消息", Icons.Outlined.ChatBubble),
    CALENDAR("日历", Icons.Outlined.DateRange),
    REVIEW("审核", Icons.Outlined.CheckCircle),
    ME("我", Icons.Outlined.Person),
}

/** 全屏覆盖页 */
private sealed interface Overlay {
    data class Chat(val conversation: ConversationView) : Overlay
    data object AddBill : Overlay
    data object AddTodo : Overlay
    data object Settings : Overlay
    data class RecordDetail(val recordId: Long, val entry: BillEntry = BillEntry.REPAY) : Overlay
}

@Composable
private fun MainScreen(
    repo: OneRepository,
    member: MemberInfo,
    darkMode: Boolean,
    onThemeChanged: (Boolean) -> Unit,
    onLogout: () -> Unit,
    onMemberUpdated: (MemberInfo) -> Unit,
) {
    var tab by remember { mutableStateOf(MainTab.CHAT) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun showMessage(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    Scaffold(
        // 各页面自行置顶展示内容，不显示用户名顶栏
        bottomBar = {
            NavigationBar {
                MainTab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = {
                            overlay = null   // 切换时关闭任何覆盖页（设置/聊天详情/表单）
                            tab = t
                        },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                MainTab.CHAT -> ChatListScreen(
                    repo = repo,
                    member = member,
                    refreshTick = refreshTick,
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                    onOpenConversation = { overlay = Overlay.Chat(it) },
                )
                MainTab.CALENDAR -> CalendarScreen(
                    repo = repo,
                    refreshTick = refreshTick,
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                    onAddBill = { overlay = Overlay.AddBill },
                    onAddTodo = { overlay = Overlay.AddTodo },
                    isAdmin = member.role == "ADMIN",
                    ownPersonId = member.personId,
                    onOpenRecord = { id, entry -> overlay = Overlay.RecordDetail(id, entry) },
                )
                MainTab.REVIEW -> ReviewScreen(
                    repo = repo,
                    member = member,
                    refreshTick = refreshTick,
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                    onChanged = { refreshTick++ },
                    // 审核页的卡片不是日历条目，详情看全部
                    onOpenRecord = { overlay = Overlay.RecordDetail(it) },
                )
                MainTab.ME -> MeScreen(
                    repo = repo,
                    member = member,
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                    onLogout = onLogout,
                    onMemberUpdated = onMemberUpdated,
                    onOpenSettings = { overlay = Overlay.Settings },
                )
            }

            when (val o = overlay) {
                null -> {}
                is Overlay.Chat -> ChatDetailScreen(
                    repo = repo,
                    member = member,
                    conversation = o.conversation,
                    onClose = { overlay = null },
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                )
                Overlay.AddBill -> AddBillScreen(
                    repo = repo,
                    member = member,
                    onClose = { overlay = null },
                    onDone = { msg ->
                        overlay = null
                        refreshTick++
                        showMessage(msg)
                    },
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                )
                Overlay.AddTodo -> AddTodoScreen(
                    repo = repo,
                    onClose = { overlay = null },
                    onDone = { msg ->
                        overlay = null
                        refreshTick++
                        showMessage(msg)
                    },
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                )
                Overlay.Settings -> SettingsScreen(
                    repo = repo,
                    member = member,
                    darkMode = darkMode,
                    onClose = { overlay = null },
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                    onLogout = onLogout,
                    onChanged = { refreshTick++ },
                    onThemeChanged = onThemeChanged,
                )
                is Overlay.RecordDetail -> RecordDetailScreen(
                    repo = repo,
                    member = member,
                    recordId = o.recordId,
                    entry = o.entry,
                    onClose = { overlay = null },
                    onChanged = { refreshTick++ },
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                )
            }

            LoadingOverlay(busy)
        }
    }
}
