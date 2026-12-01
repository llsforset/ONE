package com.lensen.one

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubble
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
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
import com.lensen.one.data.ApiClient
import com.lensen.one.data.ConversationView
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.TokenStore
import com.lensen.one.ui.LoadingOverlay
import com.lensen.one.ui.OneTheme
import com.lensen.one.ui.screens.AddBillScreen
import com.lensen.one.ui.screens.AddTodoScreen
import com.lensen.one.ui.screens.CalendarScreen
import com.lensen.one.ui.screens.ChatDetailScreen
import com.lensen.one.ui.screens.ChatListScreen
import com.lensen.one.ui.screens.LoginScreen
import com.lensen.one.ui.screens.MeScreen
import com.lensen.one.ui.screens.ReviewScreen
import com.lensen.one.ui.screens.SettingsScreen
import kotlinx.coroutines.launch

@Composable
fun App() {
    OneTheme {
        val tokenStore = remember { TokenStore() }
        val repo = remember { OneRepository(ApiClient(tokenStore)) }
        var member by remember { mutableStateOf<MemberInfo?>(null) }
        var booting by remember { mutableStateOf(true) }

        LaunchedEffect(Unit) {
            val stored = tokenStore.read()
            if (stored == null) {
                booting = false
                return@LaunchedEffect
            }
            try {
                repo.setBaseUrl(stored.baseUrl)
                member = repo.me()
            } catch (_: Exception) {
            } finally {
                booting = false
            }
        }

        when {
            booting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            member == null -> LoginScreen(repo, tokenStore, onLoggedIn = { member = it })
            else -> MainScreen(
                repo = repo,
                member = member!!,
                onLogout = {
                    tokenStore.clear()
                    member = null
                },
                onMemberUpdated = { member = it },
            )
        }
    }
}

/** 底部四栏：信息 ｜ 日历 ｜ 审核 ｜ 我 */
private enum class MainTab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    CHAT("信息", Icons.Outlined.ChatBubble),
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(
    repo: OneRepository,
    member: MemberInfo,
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
        // 消息页直接置顶显示页面内容，不显示用户名；其余页顶栏显示用户名
        topBar = {
            if (tab != MainTab.CHAT) {
                CenterAlignedTopAppBar(
                    title = { Text(member.username) },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surface,
                    ),
                )
            }
        },
        bottomBar = {
            NavigationBar {
                MainTab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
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
                )
                MainTab.REVIEW -> ReviewScreen(
                    repo = repo,
                    member = member,
                    refreshTick = refreshTick,
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                    onChanged = { refreshTick++ },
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
                    onClose = { overlay = null },
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                    onLogout = onLogout,
                    onChanged = { refreshTick++ },
                )
            }

            LoadingOverlay(busy)
        }
    }
}
