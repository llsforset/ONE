package com.lensen.one

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubble
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lensen.one.data.ApiClient
import com.lensen.one.data.ApkInstaller
import com.lensen.one.data.AppUpdateInfo
import com.lensen.one.data.AppMeta
import com.lensen.one.data.ConversationView
import com.lensen.one.data.DecoyBackend
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.PushEvents
import com.lensen.one.data.PushManager
import com.lensen.one.data.RecordView
import com.lensen.one.data.ReleaseNotes
import com.lensen.one.data.TokenStore
import com.lensen.one.ui.AppLock
import com.lensen.one.ui.AppLockSettings
import com.lensen.one.ui.BackHandler
import com.lensen.one.ui.ChatFontScale
import com.lensen.one.ui.FontScale
import com.lensen.one.ui.LockEvents
import com.lensen.one.ui.LockScreen
import com.lensen.one.ui.LockSetup
import com.lensen.one.ui.LoadingOverlay
import com.lensen.one.ui.NotificationPermissionRequest
import com.lensen.one.ui.OneTheme
import com.lensen.one.ui.exitApp
import com.lensen.one.ui.safeCall
import com.lensen.one.ui.ThemeMode
import com.lensen.one.ui.applySystemBarsTheme
import com.lensen.one.ui.screens.AddBillScreen
import com.lensen.one.ui.screens.AddTodoScreen
import com.lensen.one.ui.screens.AssignmentsScreen
import com.lensen.one.ui.screens.BillEntry
import com.lensen.one.ui.screens.CalendarScreen
import com.lensen.one.ui.screens.ChatDetailScreen
import com.lensen.one.ui.screens.DisplaySettingsScreen
import com.lensen.one.ui.screens.ChatListScreen
import com.lensen.one.ui.screens.LoginScreen
import com.lensen.one.ui.screens.NotificationSettingsScreen
import com.lensen.one.ui.screens.MePage
import com.lensen.one.ui.screens.MeScreen
import com.lensen.one.ui.screens.RecordDetailScreen
import com.lensen.one.ui.screens.RetentionScreen
import com.lensen.one.ui.screens.ReviewScreen
import com.lensen.one.ui.screens.UsersScreen
import com.lensen.one.ui.screens.SettingPage
import com.lensen.one.ui.screens.UpdateDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.time.Clock

@Composable
fun App() {
    val tokenStore = remember { TokenStore() }
    var themeMode by remember { mutableStateOf(tokenStore.readThemeMode() ?: ThemeMode.SYSTEM) }
    // 字体大小：存在本机，只影响这台设备
    var fontScale by remember { mutableFloatStateOf(tokenStore.readFontScale() ?: FontScale.DEFAULT) }
    // 聊天界面单独的字体大小：没单独设过（null）就跟着全局，设了就按它自己的
    var chatFontScale by remember { mutableStateOf(tokenStore.readChatFontScale()) }
    val darkMode = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        else -> isSystemInDarkTheme()
    }
    // 系统状态栏 / 导航栏的图标颜色跟着 App 的深浅色走（应用内设置可能和系统设置不一致）
    LaunchedEffect(darkMode) { applySystemBarsTheme(darkMode) }
    OneTheme(darkTheme = darkMode, fontScale = fontScale) {
        val api = remember { ApiClient(tokenStore) }
        // 数据仓库：真界面、假界面各建一个，两边各有各的缓存，不串
        var repo by remember { mutableStateOf(OneRepository(api)) }
        var member by remember { mutableStateOf<MemberInfo?>(null) }
        var booting by remember { mutableStateOf(true) }
        var offline by remember { mutableStateOf(false) }
        var bootTick by remember { mutableIntStateOf(0) }
        // 现在是不是阴阳（假）界面（见 AppLock / DecoyBackend）
        val decoy = AppLock.decoy

        // ---------- 应用锁 ----------
        /** 锁屏开着：设过解锁密码的，每次冷启动都从这里开始 */
        var locked by remember { mutableStateOf(tokenStore.readLockPin() != null) }
        /** 还没设过解锁密码：第一次打开必须先设（关不掉的覆盖页） */
        var needSetup by remember { mutableStateOf(tokenStore.readLockPin() == null) }
        /** 忘记密码的确认框 */
        var confirmForgot by remember { mutableStateOf(false) }
        /** 这次启动以后解锁过没有。没解锁过之前真实界面根本不组成（不加载）；
         *  解锁过之后再锁上只是盖一层锁屏，底下填了一半的表单、选好的图片都还在 */
        var everUnlocked by remember { mutableStateOf(false) }
        // 退到后台时盖在界面上的遮罩（多任务列表的缩略图不露出真实内容）
        val covered by LockEvents.covered.collectAsState()
        // 回到前台、离开得太久：锁上
        LaunchedEffect(Unit) {
            LockEvents.relock.collect {
                if (tokenStore.readLockPin() != null) locked = true
            }
        }

        fun unlock(result: AppLock.Unlock) {
            val toDecoy = result == AppLock.Unlock.DECOY
            if (toDecoy != decoy) {
                // 真 / 假界面来回切：先把界面收成转圈，等下面的启动流程换成另一套数据
                booting = true
                if (toDecoy) {
                    AppLock.decoy = true
                    // 长连接照常连着：没锁屏的时候假界面里也照样收通知
                    // （配戏的是假数据里一条永远「刚刚」发来的消息，见 DecoyBackend）
                } else {
                    AppLock.decoy = false
                    DecoyBackend.leave()
                    PushManager.onLoggedIn()
                }
            }
            everUnlocked = true
            locked = false
            LockEvents.uncover()
        }

        fun logout() {
            tokenStore.clear()
            repo.clearCache()
            PushManager.onLoggedOut()
            member = null
        }

        // ---------- 启动：真界面拿会话换「我是谁」；假界面不连服务器 ----------
        LaunchedEffect(bootTick, decoy) {
            booting = true
            try {
                if (decoy) {
                    // 假界面照着真实账号的样子显示（昵称、角色、聊天 ID），数据另生成
                    DecoyBackend.enter(tokenStore, member)
                    repo = OneRepository(api)
                    member = DecoyBackend.me()
                    offline = false
                } else {
                    val stored = tokenStore.read()
                    if (stored == null) {
                        member = null
                        offline = false
                    } else {
                        repo = OneRepository(api)
                        repo.setBaseUrl(stored.baseUrl)
                        try {
                            member = repo.me()
                            offline = false
                        } catch (_: Exception) {
                            // 会话确实失效时 ApiClient 已清空本地会话 → 登录页；只是网络不可用则保留会话，提示重试
                            offline = tokenStore.read() != null
                        }
                    }
                }
            } finally {
                booting = false
            }
        }

        // ---------- 更新公告：装了新版之后第一次进真实界面时弹一次 ----------
        var notes by remember { mutableStateOf<List<String>?>(null) }
        LaunchedEffect(locked, needSetup, decoy) {
            // 锁屏、首次设置、假界面里都不弹（公告里写着有保护密码这回事）
            if (locked || needSetup || decoy) return@LaunchedEffect
            // 1.1.5 及更早的版本不记版本号：带着登录态进来的算从上一版升上来，新装的（还没登录）不弹
            val last = tokenStore.readLastVersionCode()
                ?: if (tokenStore.read() != null) AppMeta.VERSION_CODE - 1 else AppMeta.VERSION_CODE
            notes = ReleaseNotes.forUpgrade(last, AppMeta.VERSION_CODE)
            tokenStore.writeLastVersionCode(AppMeta.VERSION_CODE)
        }
        // 简洁视图的账号不弹更新公告：公告里说的多是账目功能
        LaunchedEffect(member?.simpleView) { if (member?.simpleView == true) notes = null }

        // ---------- 有新版本：打开 App 进了真实界面就查一次，有就提醒 ----------
        var updatePrompt by remember { mutableStateOf<AppUpdateInfo?>(null) }
        LaunchedEffect(locked, needSetup, decoy, booting, offline) {
            // 锁屏、首次设置、假界面里都不查不弹；还没启动完、没联网也先不查（重试连上之后会再走到这里）
            if (locked || needSetup || decoy || booting || offline) return@LaunchedEffect
            // 每次打开 App 只查一次：锁上再解开、换来换去页面都不会再弹
            if (updateCheckedThisRun) return@LaunchedEffect
            updateCheckedThisRun = true
            val info = quiet { repo.checkUpdate(AppMeta.VERSION_CODE) } ?: return@LaunchedEffect
            // 点过「不再弹出」的那个版本不再提醒，出了更新的版本才再弹；正在弹更新公告时不跟着凑热闹
            if (info.hasUpdate && info.versionCode != tokenStore.readIgnoredUpdateVersion() && notes == null) updatePrompt = info
        }

        Box(Modifier.fillMaxSize()) {
            if (locked && !everUnlocked) {
                // 锁屏下面什么都不画：没解锁之前真实界面根本不加载
                LockScreen(
                    store = tokenStore,
                    onUnlocked = { unlock(it) },
                    onForgot = { confirmForgot = true },
                )
            } else {
                key(if (decoy) "decoy" else "real") {
                    when {
                        booting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        member != null -> MainScreen(
                            repo = repo,
                            member = member!!,
                            lockStore = tokenStore,
                            decoy = decoy,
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
                            chatFontScale = chatFontScale,
                            onChatFontScaleChanged = { scale ->
                                chatFontScale = scale
                                tokenStore.writeChatFontScale(scale)
                            },
                            // 假界面里的「退出登录」只是回到锁屏：真实账号的登录态不能动
                            onLogout = {
                                if (decoy) locked = true else logout()
                            },
                            onMemberUpdated = { member = it },
                            updatePrompt = updatePrompt,
                            onUpdateLater = { updatePrompt = null },
                            onUpdateIgnored = { code ->
                                tokenStore.writeIgnoredUpdateVersion(code)
                                updatePrompt = null
                            },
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

            // 解锁过之后再锁上（退到后台太久回来）：锁屏盖在原界面上面，底下的内容不动
            if (locked && everUnlocked) {
                LockScreen(
                    store = tokenStore,
                    onUnlocked = { unlock(it) },
                    onForgot = { confirmForgot = true },
                )
            }

            // 刚退到后台（还没决定回来要不要锁）时的遮罩
            if (covered && !locked) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
            }

            // 第一次打开：必须先设解锁密码
            if (needSetup) {
                LockSetup(store = tokenStore, onDone = {
                    needSetup = false
                    locked = false
                    everUnlocked = true
                })
            }

            if (confirmForgot) {
                AlertDialog(
                    onDismissRequest = { confirmForgot = false },
                    title = { Text("忘记密码？") },
                    text = { Text("将退出登录并清除解锁密码，重新登录后需要重新设置。账号里的数据不受影响。") },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmForgot = false
                            if (decoy) {
                                AppLock.decoy = false
                                DecoyBackend.leave()
                            }
                            logout()
                            tokenStore.writeLockPin(null)
                            tokenStore.writeDecoyPin(null)
                            tokenStore.writeBioUnlock(false)
                            offline = false
                            everUnlocked = false
                            locked = false
                            LockEvents.uncover()
                            needSetup = true
                        }) { Text("退出并重置") }
                    },
                    dismissButton = { TextButton(onClick = { confirmForgot = false }) { Text("取消") } },
                )
            }

            notes?.let { list ->
                AlertDialog(
                    onDismissRequest = { notes = null },
                    title = { Text("更新内容 · v${AppMeta.VERSION_NAME}") },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            list.forEach { line ->
                                Text("• $line", style = MaterialTheme.typography.bodyMedium)
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { notes = null }) { Text("知道了") } },
                )
            }
        }
    }
}

/** 底部四栏：消息 ｜ 日历 ｜ 审核（成员看到的是「我的提交」）｜ 我。
 *  简洁视图（见 MemberInfo.simpleView）只有三栏：消息 ｜ 待办（就是日历页，只显示待办）｜ 我 */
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
    /** 「我」页上点进去的小页面（见 MePage） */
    data class Me(val page: MePage) : Overlay
    /** date = 待办「哪一天的那一次」（重复待办点开的是某一次）；账单为 null。默认看转账日条目 */
    data class RecordDetail(val recordId: Long, val entry: BillEntry = BillEntry.TRANSFER, val date: String? = null) : Overlay
}

/** 「再按一次返回退出」的时间窗口 */
private const val EXIT_WINDOW_MS = 2_000L

/** 这次打开 App 查没查过新版本（进程活着就记着，冷启动才重来） */
private var updateCheckedThisRun = false

/** 静默取数：失败返回 null（角标这类后台刷新不该弹错误） */
private suspend fun <T> quiet(block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

/** 账目详情进出场动画：从多大开始放大 / 缩回到多小，各用多久 */
private const val DETAIL_SCALE = 0.9f
private const val DETAIL_ENTER_MS = 200
private const val DETAIL_EXIT_MS = 200

@Composable
private fun MainScreen(
    repo: OneRepository,
    member: MemberInfo,
    /** 应用锁的本机设置（「我 → 应用锁」里改密码用） */
    lockStore: TokenStore,
    /** 现在是不是阴阳（假）界面 */
    decoy: Boolean,
    themeMode: String,
    onThemeChanged: (String) -> Unit,
    fontScale: Float,
    onFontScaleChanged: (Float) -> Unit,
    /** 聊天界面单独的字体大小：只作用在聊天界面，优先于 fontScale；null = 跟随全局 */
    chatFontScale: Float?,
    onChatFontScaleChanged: (Float?) -> Unit,
    onLogout: () -> Unit,
    onMemberUpdated: (MemberInfo) -> Unit,
    /** 打开 App 时发现的新版本（用户没点过「不再弹出」）：进界面后提醒一次 */
    updatePrompt: AppUpdateInfo?,
    onUpdateLater: () -> Unit,
    onUpdateIgnored: (versionCode: Int) -> Unit,
) {
    // 这是记账工具：启动落在日历，消息是辅助
    var tab by remember { mutableStateOf(MainTab.CALENDAR) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    // 从「我」的小页面回来时加一：「我」页卡片上的概要重新取
    var meTick by remember { mutableIntStateOf(0) }
    // 账目详情的进出场：每点开一次加一（同一条账关掉再点开，也重新放大出来一遍）；
    // detailClosing = 正在「缩小收回」，叉、保存、删除、返回都会走到它，动画放完才真的拿掉这一页
    var recordOpenTick by remember { mutableIntStateOf(0) }
    var detailClosing by remember { mutableStateOf(false) }

    /** 关掉「我」的小页面 */
    val closeMePage: () -> Unit = {
        overlay = null
        meTick++
    }

    /** 点开一条账目 / 待办的详情 */
    val openRecord: (Long, BillEntry, String?) -> Unit = { id, entry, date ->
        // 上一条可能还在收回动画里：这一条是重新打开，不让它跟着关
        detailClosing = false
        recordOpenTick++
        overlay = Overlay.RecordDetail(id, entry, date)
    }
    var refreshTick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val isAdmin = member.role == "ADMIN"
    val reviewLabel = if (isAdmin) "审核" else "我的提交"
    // 简洁视图（管理员指定的）：只有消息、待办、我，记账、审核相关的入口都隐去
    val simpleView = member.simpleView
    val tabs: List<MainTab> = if (simpleView) listOf(MainTab.CHAT, MainTab.CALENDAR, MainTab.ME) else MainTab.entries
    /** 页签上的字：简洁视图里日历页只有待办 */
    fun labelOf(t: MainTab): String = when {
        t == MainTab.REVIEW -> reviewLabel
        t == MainTab.CALENDAR && simpleView -> "待办"
        else -> t.label
    }
    // 简洁视图没有审核页：正停在审核页时视图变了（重新登录回来），回到待办
    LaunchedEffect(simpleView) {
        if (simpleView && tab == MainTab.REVIEW) tab = MainTab.CALENDAR
    }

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

    // 长连接推来通知（新消息、审核提醒、还款提醒、数据变动）：角标不用等下一个 30 秒。
    // 假界面里：通知一来，那条「刚刚」发来的消息重新算没看过，列表上多一个没看的角标
    LaunchedEffect(member.id, decoy) {
        PushEvents.notices.collect {
            badgeTick++
            if (decoy) DecoyBackend.onNotice()
        }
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
            // 假界面里点开的是真通知、真会话它没有：打开那条「一会儿有空不」的会话
            val wanted = if (decoy) DecoyBackend.lureConversationId() ?: id else id
            val conversation = quiet { repo.conversations(member.id).firstOrNull { it.id == wanted } }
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
            // 简洁视图没有审核页，也就没有这个角标（服务端也不给查）
            if (!simpleView && tab != MainTab.REVIEW) {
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
            // 账目详情在缩小收回的时候底栏就出来：底下的列表是完整的，详情像收回到列表里
            if (overlay == null || detailClosing) {
                NavigationBar {
                    tabs.forEach { t ->
                        val label = labelOf(t)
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
                // 聊天界面的文字按聊天自己的字体大小显示（没单独设过就是全局的）
                MainTab.CHAT -> ChatFontScale(chatFontScale ?: fontScale) {
                    ChatListScreen(
                        repo = repo,
                        member = member,
                        refreshTick = refreshTick,
                        setBusy = { busy = it },
                        showMessage = { showMessage(it) },
                        onSessionExpired = onLogout,
                        onOpenConversation = { overlay = Overlay.Chat(it) },
                        onUnread = { unreadTotal = it },
                    )
                }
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
                    simpleView = simpleView,
                    onOpenRecord = { id, entry, date -> openRecord(id, entry, date) },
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
                    onOpenRecord = { openRecord(it, BillEntry.TRANSFER, null) },
                    onAddBill = { overlay = Overlay.AddBill() },
                    onBadge = { reviewBadge = it },
                )
                MainTab.ME -> MeScreen(
                    repo = repo,
                    member = member,
                    lockStore = lockStore,
                    decoy = decoy,
                    themeMode = themeMode,
                    fontScale = fontScale,
                    chatFontScale = chatFontScale,
                    meTick = meTick,
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                    onLogout = onLogout,
                    onMemberUpdated = onMemberUpdated,
                    onOpen = { overlay = Overlay.Me(it) },
                )
            }

            // 返回键：开着覆盖页就关掉它，而不是直接退出 App。
            // 位置有讲究：要排在页签内容之后（页签自己的返回处理，比如日历收起详情列表，不能盖过它）、
            // 覆盖页内容之前（表单里「填了内容先问要不要放弃」要盖过它）——后注册的先响应
            // 「我」的小页面按返回关掉时也要刷新「我」页上的概要
            BackHandler(enabled = overlay != null) {
                when (val current = overlay) {
                    // 账目详情：也走缩小收回（表单里有没保存的改动时，它自己的返回处理排在后面，先问「放弃」）
                    is Overlay.RecordDetail -> detailClosing = true
                    is Overlay.Me -> closeMePage()
                    else -> overlay = null
                }
            }

            when (val o = overlay) {
                null -> {}
                // 按会话 id 重建：正开着 A 的聊天时点了 B 的通知，要换成 B 的一整套（记录、轮询），
                // 不能只换顶上的名字、列表还是 A 的
                is Overlay.Chat -> key(o.conversation.id) {
                    // 和消息列表一样，按聊天自己的字体大小显示
                    ChatFontScale(chatFontScale ?: fontScale) {
                        ChatDetailScreen(
                            repo = repo,
                            member = member,
                            conversation = o.conversation,
                            onClose = { overlay = null },
                            setBusy = { busy = it },
                            showMessage = { showMessage(it) },
                            onSessionExpired = onLogout,
                        )
                    }
                }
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
                // 「我」页上的小页面，一个页面只管一件事
                is Overlay.Me -> when (o.page) {
                    MePage.DISPLAY -> DisplaySettingsScreen(
                        themeMode = themeMode,
                        fontScale = fontScale,
                        chatFontScale = chatFontScale,
                        onClose = closeMePage,
                        onThemeChanged = onThemeChanged,
                        onFontScaleChanged = onFontScaleChanged,
                        onChatFontScaleChanged = onChatFontScaleChanged,
                        simpleView = simpleView,
                    )
                    MePage.LOCK -> SettingPage("应用锁", onClose = closeMePage) {
                        AppLockSettings(store = lockStore, decoy = decoy, showMessage = { showMessage(it) })
                    }
                    MePage.NOTIFY -> NotificationSettingsScreen(onClose = closeMePage)
                    MePage.USERS -> UsersScreen(
                        repo = repo,
                        me = member,
                        onClose = closeMePage,
                        setBusy = { busy = it },
                        showMessage = { showMessage(it) },
                        onSessionExpired = onLogout,
                        onLogout = onLogout,
                    )
                    MePage.ASSIGN -> AssignmentsScreen(
                        repo = repo,
                        onClose = closeMePage,
                        setBusy = { busy = it },
                        showMessage = { showMessage(it) },
                        onSessionExpired = onLogout,
                        onLogout = onLogout,
                    )
                    MePage.RETENTION -> RetentionScreen(
                        repo = repo,
                        onClose = closeMePage,
                        setBusy = { busy = it },
                        showMessage = { showMessage(it) },
                        onSessionExpired = onLogout,
                        onLogout = onLogout,
                    )
                }
                is Overlay.RecordDetail -> key(o.recordId, recordOpenTick) {
                    // 点开时从缩小的状态放大出来；关掉时缩小收回到点开它的那个列表。
                    // 换条目（转账日 ⇄ 还款日）不算重新点开：不重放放大动画
                    val visibility = remember { MutableTransitionState(false).apply { targetState = true } }
                    LaunchedEffect(detailClosing) {
                        if (!detailClosing) return@LaunchedEffect
                        visibility.targetState = false
                        // 等收回动画放完
                        snapshotFlow { visibility.isIdle }.first { it }
                        overlay = null
                    }
                    // 动画放着的时候按返回不起作用，免得动画没放完就被拿掉
                    BackHandler(enabled = detailClosing) {}
                    AnimatedVisibility(
                        visibleState = visibility,
                        enter = fadeIn(tween(DETAIL_ENTER_MS)) +
                            scaleIn(initialScale = DETAIL_SCALE, animationSpec = tween(DETAIL_ENTER_MS)),
                        exit = fadeOut(tween(DETAIL_EXIT_MS)) +
                            scaleOut(targetScale = DETAIL_SCALE, animationSpec = tween(DETAIL_EXIT_MS)),
                    ) {
                        RecordDetailScreen(
                            repo = repo,
                            member = member,
                            recordId = o.recordId,
                            entry = o.entry,
                            occurrenceDate = o.date,
                            onClose = { detailClosing = true },
                            onChanged = { refreshTick++ },
                            setBusy = { busy = it },
                            showMessage = { showMessage(it) },
                            onSessionExpired = onLogout,
                            onEditTodo = { overlay = Overlay.AddTodo(existing = it) },
                            onSwitchEntry = { overlay = Overlay.RecordDetail(o.recordId, it, o.date) },
                        )
                    }
                }
            }

            // 打开 App 时发现的新版本：这次打开只弹一次，点外面收起来下次打开还会弹；「不再弹出」记到本机，出了更新的版本才再弹
            updatePrompt?.let { info ->
                UpdateDialog(
                    versionName = info.versionName,
                    onLater = onUpdateLater,
                    onIgnore = { onUpdateIgnored(info.versionCode) },
                    // 不放「暂不更新」按钮：点窗口外面就收起来，下次打开还会弹
                    laterLabel = null,
                    onDownload = {
                        onUpdateLater()
                        scope.launch {
                            safeCall(setBusy = { busy = it }, showMessage = { showMessage(it) }, onSessionExpired = onLogout) {
                                val bytes = repo.downloadApk()
                                ApkInstaller.install(bytes)
                                showMessage("下载完成，请在系统弹窗中确认安装")
                            }
                        }
                    },
                )
            }

            LoadingOverlay(busy)
        }
    }
}
