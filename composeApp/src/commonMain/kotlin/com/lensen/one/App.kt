package com.lensen.one

import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import com.lensen.one.data.PushEvents
import com.lensen.one.data.PushManager
import com.lensen.one.data.RecordView
import com.lensen.one.data.TokenStore
import com.lensen.one.ui.BackHandler
import com.lensen.one.ui.FontScale
import com.lensen.one.ui.LoadingOverlay
import com.lensen.one.ui.NotificationPermissionRequest
import com.lensen.one.ui.OneTheme
import com.lensen.one.ui.exitApp
import com.lensen.one.ui.ThemeMode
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.time.Clock

@Composable
fun App() {
    val tokenStore = remember { TokenStore() }
    var themeMode by remember { mutableStateOf(tokenStore.readThemeMode() ?: ThemeMode.SYSTEM) }
    // 字体大小：存在本机，只影响这台设备
    var fontScale by remember { mutableFloatStateOf(tokenStore.readFontScale() ?: FontScale.DEFAULT) }
    val darkMode = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        else -> isSystemInDarkTheme()
    }
    // 系统状态栏 / 导航栏的图标颜色跟着 App 的深浅色走（应用内设置可能和系统设置不一致）
    LaunchedEffect(darkMode) { applySystemBarsTheme(darkMode) }
    OneTheme(darkTheme = darkMode, fontScale = fontScale) {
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
                themeMode = themeMode,
                onThemeChanged = { mode ->
                    themeMode = mode
                    tokenStore.writeThemeMode(mode)
                },
                fontScale = fontScale,
                onFontScaleChanged = { scale ->
                    fontScale = scale
                    tokenStore.writeFontScale(scale)
                },
                onLogout = {
                    tokenStore.clear()
                    repo.clearCache()
                    PushManager.onLoggedOut()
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
            else -> LoginScreen(repo, tokenStore, onLoggedIn = {
                member = it
                PushManager.onLoggedIn()
            })
        }
    }
}

/** 底部四栏：消息 ｜ 日历 ｜ 审核（成员看到的是「我的提交」）｜ 我 */
private enum class MainTab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    CHAT("消息", Icons.Outlined.ChatBubble),
    CALENDAR("日历", Icons.Outlined.DateRange),
    REVIEW("审核", Icons.Outlined.CheckCircle),
    ME("我", Icons.Outlined.Person),
}

/** 全屏覆盖页（打开时盖住底部导航栏） */
private sealed interface Overlay {
    data class Chat(val conversation: ConversationView) : Overlay
    /** date = 日历上选中的那一天：先点格子再记，表单的日期默认就是它 */
    data class AddBill(val date: LocalDate? = null) : Overlay
    /** existing 非空 = 编辑已有待办；date 只在新建时用（日历上选中的那一天） */
    data class AddTodo(val existing: RecordView? = null, val date: LocalDate? = null) : Overlay
    data object Settings : Overlay
    /** date = 待办「哪一天的那一次」（重复待办点开的是某一次）；账单为 null。默认看转账日条目 */
    data class RecordDetail(val recordId: Long, val entry: BillEntry = BillEntry.TRANSFER, val date: String? = null) : Overlay
}

/** 「再按一次返回退出」的时间窗口 */
private const val EXIT_WINDOW_MS = 2_000L

/** 静默取数：失败返回 null（角标这类后台刷新不该弹错误） */
private suspend fun <T> quiet(block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

@Composable
private fun MainScreen(
    repo: OneRepository,
    member: MemberInfo,
    themeMode: String,
    onThemeChanged: (String) -> Unit,
    fontScale: Float,
    onFontScaleChanged: (Float) -> Unit,
    onLogout: () -> Unit,
    onMemberUpdated: (MemberInfo) -> Unit,
) {
    // 这是记账工具：启动落在日历，消息是辅助
    var tab by remember { mutableStateOf(MainTab.CALENDAR) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val isAdmin = member.role == "ADMIN"
    val reviewLabel = if (isAdmin) "审核" else "我的提交"

    // 「有事待处理」的角标：消息未读数；管理员 = 待审核笔数，成员 = 被驳回的提交数
    var unreadTotal by remember { mutableIntStateOf(0) }
    var reviewBadge by remember { mutableIntStateOf(0) }
    // 长连接推来通知时加一：把下面角标的轮询重新从头跑一遍，角标立刻刷新
    var badgeTick by remember { mutableIntStateOf(0) }

    fun showMessage(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    // 安卓 13 起发系统通知要用户同意：登录后问一次
    NotificationPermissionRequest()

    // 长连接推来通知（新消息、审核提醒、还款提醒、数据变动）：角标不用等下一个 30 秒
    LaunchedEffect(member.id) {
        PushEvents.notices.collect { badgeTick++ }
    }

    // 实时同步：别人记了一笔 / 改了一笔（或者自己在别的设备上改的），这里马上重新拉数据。
    // 连着来几个信号只刷一次；发信号的这个人自己的 App 也会收到，多刷一次没有坏处
    LaunchedEffect(member.id) {
        PushEvents.notices.filter { it.isRecordsSync }.collectLatest {
            delay(250)
            refreshTick++
        }
    }

    // 点了系统通知（App 没开时冷启动、或开着时回到前台）：切到「消息」并打开那个会话
    LaunchedEffect(member.id) {
        PushEvents.openConversation.collect { id ->
            if (id == null) return@collect
            PushEvents.openConversation.value = null
            tab = MainTab.CHAT
            // 正填着表单 / 看着别的详情时不打断他：只把页签切过去，等他自己关掉当前页
            val busyElsewhere = overlay != null && overlay !is Overlay.Chat
            val conversation = quiet { repo.conversations(member.id).firstOrNull { it.id == id } }
            when {
                busyElsewhere -> {}
                conversation != null -> overlay = Overlay.Chat(conversation)
                else -> showMessage("这个会话暂时打不开，请稍后再试")
            }
        }
    }

    // 角标的后台刷新：不在对应页签时每 30 秒静默拉一次；页签内的页面加载完也会回报
    LaunchedEffect(tab, badgeTick) {
        while (true) {
            if (tab != MainTab.CHAT) {
                quiet { repo.conversations(member.id).sumOf { it.unread } }?.let { unreadTotal = it }
            }
            if (tab != MainTab.REVIEW) {
                quiet {
                    if (isAdmin) repo.recordsPending().size else repo.recordsMine().count { it.status == "REJECTED" }
                }?.let { reviewBadge = it }
            }
            delay(30_000)
        }
    }

    // 主页面上按返回不直接退到桌面：先提示「再按一次返回退出」，EXIT_WINDOW_MS 内再按一次才真的退出。
    // 换了页签、开关了覆盖页之后提示作废，免得顺手按一下就被带出 App。
    // 这个处理器要排在页签内容之前：日历收起详情列表这类页面自己的返回处理排在它后面（后注册的先响应）
    var exitArmedAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(tab, overlay) { exitArmedAt = 0L }
    BackHandler(enabled = overlay == null) {
        val now = Clock.System.now().toEpochMilliseconds()
        if (now - exitArmedAt < EXIT_WINDOW_MS) {
            exitArmedAt = 0L
            exitApp()
        } else {
            exitArmedAt = now
            scope.launch { snackbar.showSnackbar("再按一次返回退出") }
            // 时间窗口一过提示也收走：提示还在的时候按下去却又不退出，会像是坏了
            scope.launch {
                delay(EXIT_WINDOW_MS)
                if (exitArmedAt == now) {
                    exitArmedAt = 0L
                    snackbar.currentSnackbarData?.dismiss()
                }
            }
        }
    }

    Scaffold(
        // 打开覆盖页时底栏一并收起：表单和详情是整屏的事，底栏既占高度，误触页签还会把填了一半的内容丢掉
        bottomBar = {
            if (overlay == null) {
                NavigationBar {
                    MainTab.entries.forEach { t ->
                        val label = if (t == MainTab.REVIEW) reviewLabel else t.label
                        val badge = when (t) {
                            MainTab.CHAT -> unreadTotal
                            MainTab.REVIEW -> reviewBadge
                            else -> 0
                        }
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = {
                                if (badge > 0) {
                                    BadgedBox(badge = { Badge { Text(if (badge > 99) "99+" else "$badge") } }) {
                                        Icon(t.icon, contentDescription = label)
                                    }
                                } else {
                                    Icon(t.icon, contentDescription = label)
                                }
                            },
                            label = { Text(label) },
                        )
                    }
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
                    onUnread = { unreadTotal = it },
                )
                MainTab.CALENDAR -> CalendarScreen(
                    repo = repo,
                    refreshTick = refreshTick,
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                    onAddBill = { overlay = Overlay.AddBill(it) },
                    onAddTodo = { overlay = Overlay.AddTodo(date = it) },
                    isAdmin = isAdmin,
                    ownPersonId = member.personId,
                    onOpenRecord = { id, entry, date -> overlay = Overlay.RecordDetail(id, entry, date) },
                    onChanged = { refreshTick++ },
                )
                MainTab.REVIEW -> ReviewScreen(
                    repo = repo,
                    member = member,
                    refreshTick = refreshTick,
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                    onChanged = { refreshTick++ },
                    // 审核页的卡片不是日历条目：默认看转账日条目
                    onOpenRecord = { overlay = Overlay.RecordDetail(it) },
                    onAddBill = { overlay = Overlay.AddBill() },
                    onBadge = { reviewBadge = it },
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

            // 返回键：开着覆盖页就关掉它，而不是直接退出 App。
            // 位置有讲究：要排在页签内容之后（页签自己的返回处理，比如日历收起详情列表，不能盖过它）、
            // 覆盖页内容之前（表单里「填了内容先问要不要放弃」要盖过它）——后注册的先响应
            BackHandler(enabled = overlay != null) { overlay = null }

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
                is Overlay.AddBill -> AddBillScreen(
                    repo = repo,
                    member = member,
                    initialDate = o.date,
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
                is Overlay.AddTodo -> AddTodoScreen(
                    repo = repo,
                    existing = o.existing,
                    initialDate = o.date,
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
                    themeMode = themeMode,
                    onClose = { overlay = null },
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                    onLogout = onLogout,
                    onChanged = { refreshTick++ },
                    onThemeChanged = onThemeChanged,
                    fontScale = fontScale,
                    onFontScaleChanged = onFontScaleChanged,
                )
                is Overlay.RecordDetail -> RecordDetailScreen(
                    repo = repo,
                    member = member,
                    recordId = o.recordId,
                    entry = o.entry,
                    occurrenceDate = o.date,
                    onClose = { overlay = null },
                    onChanged = { refreshTick++ },
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                    onEditTodo = { overlay = Overlay.AddTodo(existing = it) },
                    onSwitchEntry = { overlay = Overlay.RecordDetail(o.recordId, it, o.date) },
                )
            }

            LoadingOverlay(busy)
        }
    }
}
