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
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lensen.one.data.ApiClient
import com.lensen.one.data.AppUpdateInfo
import com.lensen.one.data.AppMeta
import com.lensen.one.data.ConversationView
import com.lensen.one.data.DEFAULT_BASE_URL
import com.lensen.one.data.DecoyBackend
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.PushEvents
import com.lensen.one.data.PushManager
import com.lensen.one.data.RecordView
import com.lensen.one.data.PushPath
import com.lensen.one.data.SavedAccount
import com.lensen.one.data.SessionExpiredException
import com.lensen.one.data.ReleaseNotes
import com.lensen.one.data.TokenStore
import com.lensen.one.data.cancelAllNotifications
import com.lensen.one.data.setScreenSecure
import com.lensen.one.ui.AppLock
import com.lensen.one.ui.AppLockSettings
import com.lensen.one.ui.BackHandler
import com.lensen.one.ui.ChatFontScale
import com.lensen.one.ui.DateUtil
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
import com.lensen.one.ui.screens.AddExpenseScreen
import com.lensen.one.ui.screens.AccountsScreen
import com.lensen.one.ui.screens.AssignmentsScreen
import com.lensen.one.ui.screens.BillEntry
import com.lensen.one.ui.screens.CalendarMode
import com.lensen.one.ui.screens.CalendarScreen
import com.lensen.one.ui.screens.ChatDetailScreen
import com.lensen.one.ui.screens.DisplaySettingsScreen
import com.lensen.one.ui.screens.ChatListScreen
import com.lensen.one.ui.screens.clearChatOutbox
import com.lensen.one.ui.screens.FeedbackScreen
import com.lensen.one.ui.screens.IdProtectionScreen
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
import kotlinx.coroutines.Job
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
        DisposableEffect(api) { onDispose { api.close() } }
        val appScope = rememberCoroutineScope()
        // 数据仓库：真界面、假界面各建一个，两边各有各的缓存，不串
        var repo by remember { mutableStateOf(OneRepository(api)) }
        var member by remember { mutableStateOf<MemberInfo?>(null) }
        var booting by remember { mutableStateOf(true) }
        var offline by remember { mutableStateOf(false) }
        var bootTick by remember { mutableIntStateOf(0) }
        // 现在是不是阴阳（假）界面（见 AppLock / DecoyBackend）
        val decoy = AppLock.decoy

        // ---------- 应用锁 ----------
        /** 本机只要存有任意已登录账号，应用锁就必须生效（防止退出当前号后通过多账号列表绕过锁屏） */
        fun hasAccount() = tokenStore.accounts().isNotEmpty()
        /** 锁屏开着：设过解锁密码、并且本机存有已登录账号，每次冷启动都从这里开始 */
        var locked by remember { mutableStateOf(tokenStore.readLockPin() != null && hasAccount()) }
        /** 还没设过解锁密码：登录进来之后必须先设（关不掉的覆盖页）。没登录之前不提这件事 */
        var needSetup by remember { mutableStateOf(tokenStore.readLockPin() == null) }
        /** 回到登录页时顶上的一句提示（比如刚才那个账号的登录过期了） */
        var loginNotice by remember { mutableStateOf<String?>(null) }
        /** 登录页的用户名先填好是谁：登录过期后重新登录，只要再输密码 */
        var prefillUsername by remember { mutableStateOf<String?>(null) }
        /** 这次启动以后解锁过没有。没解锁过之前真实界面根本不组成（也不连网） */
        var everUnlocked by remember { mutableStateOf(false) }
        // 退到后台时盖在界面上的遮罩（多任务列表的缩略图不露出真实内容）
        val covered by LockEvents.covered.collectAsState()
        // 回到前台、离开得太久：锁上
        LaunchedEffect(locked) {
            LockEvents.locked.value = locked
        }
        // 密码输入页（锁屏 / 首次设锁 / 登录）临时开启 FLAG_SECURE 防截屏与录屏
        var inAddAccount by remember { mutableStateOf(false) }
        LaunchedEffect(locked, needSetup, member, decoy, inAddAccount) {
            val needSecure = locked || member == null || (needSetup && !decoy) || inAddAccount
            setScreenSecure(needSecure)
        }
        LaunchedEffect(Unit) {
            LockEvents.relock.collect {
                if (tokenStore.readLockPin() != null && hasAccount()) locked = true
            }
        }

        fun unlock(result: AppLock.Unlock) {
            val toDecoy = result == AppLock.Unlock.DECOY
            if (toDecoy != decoy) {
                // 真 / 假界面来回切：先把界面收成转圈，并清掉残留待发队列与通知栏（进假界面绝不残留真通知）
                booting = true
                clearChatOutbox()
                if (toDecoy) {
                    cancelAllNotifications()
                    repo.clearCache()
                    AppLock.decoy = true
                } else {
                    appScope.launch {
                        DecoyBackend.leave()
                        AppLock.decoy = false
                    }
                }
            }
            everUnlocked = true
            locked = false
            LockEvents.uncover()
        }

        fun logout() {
            // 退出登录前尽力通知服务端吊销当前 refreshToken 并断开推送连接
            val dying = tokenStore.read()
            tokenStore.clear()
            repo.clearCache()
            clearChatOutbox()
            PushManager.onLoggedOut()
            member = null
            loginNotice = null
            prefillUsername = null
            repo.setBaseUrl(DEFAULT_BASE_URL)
            if (dying != null) {
                appScope.launch { quiet { api.logoutSession(dying) } }
            }
        }

        /** 会话被服务端拒绝过期：ApiClient 已仅移除该过期账号，这里切回登录页并预填用户名与提示 */
        fun handleSessionExpired() {
            val expiredUser = member?.username.orEmpty()
            repo.clearCache()
            clearChatOutbox()
            PushManager.onLoggedOut()
            member = null
            prefillUsername = expiredUser.ifEmpty { null }
            loginNotice = if (expiredUser.isEmpty()) "登录已过期，请重新登录" else "「$expiredUser」的登录已过期，重新输入密码就能登回来"
            repo.setBaseUrl(DEFAULT_BASE_URL)
        }

        /** 忘记应用锁密码：吊销并清空本机全部已保存账号（防止残留其他账号被免密切换） */
        fun forgotPinReset() {
            val allSessions = tokenStore.accounts().map { it.session }
            appScope.launch {
                if (AppLock.decoy) {
                    DecoyBackend.leave()
                    AppLock.decoy = false
                }
                tokenStore.clearAll()
                repo.clearCache()
                clearChatOutbox()
                cancelAllNotifications()
                PushManager.onLoggedOut()
                tokenStore.writeLockPin(null)
                tokenStore.writeDecoyPin(null)
                tokenStore.writeBioUnlock(false)
                tokenStore.writeLockFailures(0)
                tokenStore.writeLockUntilEpochMs(0L)
                member = null
                loginNotice = null
                prefillUsername = null
                repo.setBaseUrl(DEFAULT_BASE_URL)
                offline = false
                everUnlocked = false
                locked = false
                LockEvents.uncover()
                needSetup = true
                allSessions.forEach { s -> quiet { api.logoutSession(s) } }
            }
        }

        /** 切到另一个登录过的账号：当前账号原样留着，界面整个换成那个账号的 */
        fun switchAccount(key: String) {
            val target = tokenStore.switchAccount(key) ?: return
            repo.clearCache()
            clearChatOutbox()
            member = null
            PushManager.onLoggedIn(target.member?.id, target.member?.pushAlias, target.member?.pushSse, target.member?.emasPush)
            bootTick++
        }

        // ---------- 启动：未解锁前不发起真实网络请求；真界面拿会话换「我是谁」；假界面不连服务器 ----------
        val coldLocked = locked && !everUnlocked
        LaunchedEffect(bootTick, decoy, coldLocked) {
            if (coldLocked) return@LaunchedEffect
            booting = true
            loginNotice = null
            prefillUsername = null
            try {
                if (decoy) {
                    // 冷启动直接进假界面时 member 尚未从服务端拉取，从本机已保存的账号资料取模板身份
                    val template = member
                        ?: tokenStore.currentAccountKey()?.let { tokenStore.account(it)?.member }
                        ?: tokenStore.accounts().firstOrNull()?.member
                    DecoyBackend.enter(tokenStore, template)
                    repo = OneRepository(api, decoy = true).also { it.forgetChatDeletions() }
                    member = DecoyBackend.me()
                    offline = false
                } else {
                    if (DecoyBackend.active) DecoyBackend.leave()
                    val stored = tokenStore.read()
                    if (stored == null) {
                        member = null
                        offline = false
                    } else {
                        repo = OneRepository(api)
                        repo.setBaseUrl(stored.baseUrl)
                        tokenStore.touchAccount()
                        val key = tokenStore.currentAccountKey()
                        val username = key?.let { tokenStore.account(it)?.username }.orEmpty()
                        try {
                            member = repo.me()
                            offline = false
                        } catch (_: SessionExpiredException) {
                            repo.clearCache()
                            clearChatOutbox()
                            member = null
                            offline = false
                            prefillUsername = username.ifEmpty { null }
                            loginNotice = if (username.isEmpty()) "登录已过期，请重新登录" else "「$username」的登录已过期，重新输入密码就能登回来"
                        } catch (_: Exception) {
                            offline = tokenStore.read() != null
                        }
                    }
                }
            } finally {
                booting = false
            }
        }

        // 账号的资料记到本机上（多账号的列表上要显示昵称、用户 ID）；
        // 当前账号正常了，顺便替别的登录过的账号把续签令牌续一下，不然 7 天不用会过期
        LaunchedEffect(member, decoy, locked) {
            val me = member ?: return@LaunchedEffect
            if (decoy || locked) return@LaunchedEffect
            tokenStore.updateAccount(me)
            quiet { api.keepOtherAccountsAlive() }
        }

        // ---------- 推送走哪条路：跟着这个账号的设置和「我是谁」走 ----------
        LaunchedEffect(member?.id, member?.pushAlias, member?.pushSse, member?.emasPush, decoy) {
            if (decoy) return@LaunchedEffect
            val me = member
            PushManager.onLoggedIn(me?.id, me?.pushAlias, me?.pushSse, me?.emasPush)
        }
        // 「我」页「通知与推送」那一行上的一句：现在走的是哪条路
        val pushPath by PushManager.path.collectAsState()
        val pushLabel = when (pushPath) {
            PushPath.EMAS -> "阿里云推送"
            PushPath.SSE -> "内置推送"
            PushPath.NONE -> null
        }

        // ---------- 更新公告：装了新版之后第一次进真实界面时弹一次 ----------
        /** 这次升级该给当前这个人看的公告（通用内容 + 管理员才有的那一段），没弹着是 null */
        var notes by remember { mutableStateOf<ReleaseNotes.NotesFor?>(null) }
        // 新装的（启动时一个账号都没登录）：现在就把版本号记下，不算「从旧版升上来」。
        // 首次设置解锁密码排在登录之后，等下面那个检查第一次跑到的时候已经有登录态了，靠它判断就晚了
        LaunchedEffect(Unit) {
            if (tokenStore.readLastVersionCode() == null && tokenStore.read() == null) {
                tokenStore.writeLastVersionCode(AppMeta.VERSION_CODE)
            }
        }
        // 公告按「谁能用得上」分视图：换了账号（切到别的账号、或者刚登录进来）要按新账号重新挑一遍
        LaunchedEffect(locked, needSetup, decoy, member?.id, member?.simpleView) {
            // 锁屏、首次设置、假界面里都不弹（公告里写着有保护密码这回事）
            if (locked || needSetup || decoy) return@LaunchedEffect
            // 登录着谁还没定下来（还在启动、或者在登录页）：等定了再按这个人挑
            val me = member ?: return@LaunchedEffect
            // 1.1.5 及更早的版本不记版本号：带着登录态进来的算从上一版升上来，新装的（还没登录）不弹
            val last = tokenStore.readLastVersionCode()
                ?: if (tokenStore.read() != null) AppMeta.VERSION_CODE - 1 else AppMeta.VERSION_CODE
            // 管理员才有的功能只给管理员看；只有报销视图的成员看不到账目相关的内容（管理员两种视图都有，按能用的看）
            notes = ReleaseNotes.forUpgrade(last, AppMeta.VERSION_CODE, admin = me.role == "ADMIN", simpleView = me.simpleView && me.role != "ADMIN")
            tokenStore.writeLastVersionCode(AppMeta.VERSION_CODE)
        }

        // ---------- 有新版本：打开 App 进了真实界面就查一次，有就提醒 ----------
        var updatePrompt by remember { mutableStateOf<AppUpdateInfo?>(null) }
        // 锁屏时收起公告与更新弹窗，避免弹窗浮在锁屏之上
        LaunchedEffect(locked) {
            if (locked) {
                notes = null
                updatePrompt = null
            }
        }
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
                    onForgot = { forgotPinReset() },
                )
            } else {
                key(if (decoy) "decoy" else "real") {
                    when {
                        booting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        // 按 accountKey + member.id 重建：切到别的账号（包括跨服务器同 id）之后从头开始
                        member != null -> key(tokenStore.currentAccountKey(), member!!.id) { MainScreen(
                            repo = repo,
                            member = member!!,
                            lockStore = tokenStore,
                            decoy = decoy,
                            locked = locked,
                            pushLabel = pushLabel,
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
                            onSessionExpired = {
                                if (decoy) locked = true else handleSessionExpired()
                            },
                            onMemberUpdated = { member = it },
                            onSwitchAccount = { switchAccount(it) },
                            // 添加账号成功：清理旧账号缓存后整个界面换成新登录的这个账号
                            onAccountLoggedIn = { m ->
                                repo.clearCache()
                                clearChatOutbox()
                                member = m
                                PushManager.onLoggedIn(m.id, m.pushAlias, m.pushSse, m.emasPush)
                            },
                            updatePrompt = updatePrompt,
                            onUpdateLater = { updatePrompt = null },
                            onUpdateIgnored = { code ->
                                tokenStore.writeIgnoredUpdateVersion(code)
                                updatePrompt = null
                            },
                            onAddAccountChanged = { inAddAccount = it },
                        ) }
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
                        else -> LoginScreen(
                            repo = repo,
                            // 登录过、但现在不是当前的账号：点一个直接切过去
                            accounts = tokenStore.accounts(),
                            notice = loginNotice,
                            prefillUsername = prefillUsername,
                            onLoggedIn = {
                                repo.clearCache()
                                clearChatOutbox()
                                member = it
                                PushManager.onLoggedIn(it.id, it.pushAlias, it.pushSse, it.emasPush)
                            },
                            onSwitch = { switchAccount(it.key) },
                        )
                    }
                }
            }

            // 解锁过之后再锁上（退到后台太久回来）：
            // 底层盖实底遮罩 + 顶层用独立全屏 Dialog 渲染锁屏，确保压住 MainScreen 中任意已打开的 AlertDialog / FullScreenImage 窗口
            if (locked && everUnlocked) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                Dialog(
                    onDismissRequest = {},
                    properties = DialogProperties(
                        dismissOnBackPress = false,
                        dismissOnClickOutside = false,
                        usePlatformDefaultWidth = false,
                    ),
                ) {
                    LockScreen(
                        store = tokenStore,
                        onUnlocked = { unlock(it) },
                        onForgot = { forgotPinReset() },
                    )
                }
            }

            // 刚退到后台（还没决定回来要不要锁）时的遮罩
            if (covered && !locked) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
            }

            // 第一次登录进来（还没设过解锁密码）：必须先设一个。锁屏激活时不覆盖锁屏
            if (needSetup && member != null && !decoy && !locked) {
                LockSetup(store = tokenStore, onDone = {
                    needSetup = false
                    locked = false
                    everUnlocked = true
                })
            }

            if (!locked) {
                notes?.let { mine ->
                    AlertDialog(
                        onDismissRequest = { notes = null },
                        title = { Text("更新内容 · v${AppMeta.VERSION_NAME}") },
                        text = {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                // 通用内容在前
                                mine.common.forEach { line ->
                                    Text("• $line", style = MaterialTheme.typography.bodyMedium)
                                    Spacer(Modifier.height(6.dp))
                                }
                                // 只属于管理员的放在下面，单独一段（只有管理员登录的时候才看得到）
                                if (mine.adminExtra.isNotEmpty()) {
                                    if (mine.common.isNotEmpty()) {
                                        Spacer(Modifier.height(6.dp))
                                        Box(
                                            Modifier.fillMaxWidth().height(1.dp)
                                                .background(MaterialTheme.colorScheme.outlineVariant)
                                        )
                                        Spacer(Modifier.height(12.dp))
                                    }
                                    Text(
                                        "管理员",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    mine.adminExtra.forEach { line ->
                                        Text("• $line", style = MaterialTheme.typography.bodyMedium)
                                        Spacer(Modifier.height(6.dp))
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { notes = null }) { Text("知道了") } },
                    )
                }
            }
        }
    }
}

/**
 * 底部四栏：消息 ｜ 日历 ｜ 审核 ｜ 我。管理员和成员都叫「审核」（成员在里面看自己提交的单子走到哪一步了）。
 * 账目视图和报销视图都是这四栏，日历页和审核页里的内容按视图换（见 MainScreen）；
 * 假界面也是这四栏（照着报销视图的样子），只是少了几个入口（见 MeScreen）
 */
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
    /** 费用报销（日历、审核两页底部操作条上的按钮，见 SubmitBar）；date 同上 */
    data class AddExpense(val date: LocalDate? = null) : Overlay
    /** 「我」页上点进去的小页面（见 MePage） */
    data class Me(val page: MePage) : Overlay
    /** 一笔账单 / 报销单的详情。默认看转账日条目 */
    data class RecordDetail(val recordId: Long, val entry: BillEntry = BillEntry.TRANSFER) : Overlay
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
    /** 当前是否处于锁屏状态：锁屏期间暂停后台轮询与通知跳转 */
    locked: Boolean,
    /** 消息通知现在走哪条路的一句（「阿里云推送」/「内置推送」），写在「我」页「通知与推送」那一行上；null = 不写 */
    pushLabel: String?,
    themeMode: String,
    onThemeChanged: (String) -> Unit,
    fontScale: Float,
    onFontScaleChanged: (Float) -> Unit,
    /** 聊天界面单独的字体大小：只作用在聊天界面，优先于 fontScale；null = 跟随全局 */
    chatFontScale: Float?,
    onChatFontScaleChanged: (Float?) -> Unit,
    onLogout: () -> Unit,
    onSessionExpired: () -> Unit,
    onMemberUpdated: (MemberInfo) -> Unit,
    /** 切到另一个登录过的账号（多账号）：key 见 SavedAccount.key */
    onSwitchAccount: (String) -> Unit,
    /** 在设置里「添加账号」登录成功：整个界面换成新登录的这个账号 */
    onAccountLoggedIn: (MemberInfo) -> Unit,
    /** 打开 App 时发现的新版本（用户没点过「不再弹出」）：进界面后提醒一次 */
    updatePrompt: AppUpdateInfo?,
    onUpdateLater: () -> Unit,
    onUpdateIgnored: (versionCode: Int) -> Unit,
    onAddAccountChanged: (Boolean) -> Unit = {},
) {
    // 这是记账工具：启动落在日历，消息是辅助
    var tab by remember { mutableStateOf(MainTab.CALENDAR) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    LaunchedEffect(overlay) { onAddAccountChanged(overlay == Overlay.Me(MePage.ADD_ACCOUNT)) }
    DisposableEffect(Unit) { onDispose { onAddAccountChanged(false) } }
    // 从「我」的小页面回来时加一：「我」页卡片上的概要重新取
    var meTick by remember { mutableIntStateOf(0) }
    // 账目详情的进出场：每点开一次加一（同一条账关掉再点开，也重新放大出来一遍）；
    // detailClosing = 正在「缩小收回」，叉、保存、删除、返回都会走到它，动画放完才真的拿掉这一页
    var recordOpenTick by remember { mutableIntStateOf(0) }
    var detailClosing by remember { mutableStateOf(false) }
    // 长连接推来通知时加一：把下面角标的轮询重新从头跑一遍，角标立刻刷新
    var badgeTick by remember { mutableIntStateOf(0) }

    /** 关掉「我」的小页面：概要重新取，没看过的反馈数也重新数（刚从使用反馈页回来，红点该消了） */
    val closeMePage: () -> Unit = {
        overlay = null
        meTick++
        badgeTick++
    }

    /** 点开一笔账单 / 报销单的详情 */
    val openRecord: (Long, BillEntry) -> Unit = { id, entry ->
        // 上一条可能还在收回动画里：这一条是重新打开，不让它跟着关
        detailClosing = false
        recordOpenTick++
        overlay = Overlay.RecordDetail(id, entry)
    }
    var refreshTick by remember { mutableIntStateOf(0) }
    var busyCount by remember { mutableIntStateOf(0) }
    val setBusy: (Boolean) -> Unit = { on -> busyCount = if (on) busyCount + 1 else (busyCount - 1).coerceAtLeast(0) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val isAdmin = member.role == "ADMIN"

    /**
     * 两种视图（见 CalendarMode）只管两件事：日历上显示什么、总览看什么。
     * 假界面固定为纯报销视图（即使真实账号是管理员也不暴露账目入口，避免点击账目触发 403）。
     */
    val hasBillView = !decoy && (isAdmin || !member.simpleView)
    var expenseViewPref by remember { mutableStateOf(lockStore.readExpenseView()) }
    val expenseView = decoy || !hasBillView || expenseViewPref
    /** 能在两种视图之间来回切的：有账目视图的账号。假界面里没有这个按钮 */
    val canSwitchView = !decoy && hasBillView
    val calendarMode = if (expenseView) CalendarMode.EXPENSES else CalendarMode.BILLS
    val tabs: List<MainTab> = MainTab.entries
    val inForeground by PushEvents.inForeground.collectAsState()
    val activeForeground = inForeground && !locked

    // 没看过的使用反馈（管理员才有红点：「我」页签上、使用反馈那一行上）。有人提了意见长连接会推信号，下面重新数
    var feedbackUnread by remember { mutableIntStateOf(0) }

    // 「审核」页签上的红点：管理员 = 没看过的待审核有几条（见 reviewSeenId、reviewHold：在「待审核」页上看过、动一下才消）；成员 = 自己被驳回的有几条。
    // 都只数账单、报销单（不跟日历的视图走）；待审核一共有几条写在审核页自己的页签标题上（红圈，处理完才消），不挂在这儿
    var unreadTotal by remember { mutableIntStateOf(0) }
    var reviewBadge by remember { mutableIntStateOf(0) }

    /**
     * 管理员上一次打开「审核」页的待审核时，里面最大的一条的 id：比它新的待审核才是没看过的、才出红点。
     * 记在这台设备上，按账号各记各的（换了账号重新读）；还没打开过时是 0，现有的待审核都算没看过
     */
    var reviewSeenId by remember(member.id) {
        mutableLongStateOf(lockStore.currentAccountKey()?.let { lockStore.readReviewSeenId(it) } ?: 0L)
    }

    /**
     * 刚回到前台、还没在屏幕上动过的那一段。App 在后台的时候别人提了单子、「待审核」页又本来就开着，
     * 回到前台这一页自己刷新出来的那几条先不算看过——不然红点一回来就被清掉，他没机会看见。
     * 在这一页上动一下（点哪儿都算）才算看过；不在这一页上的时候照旧，打开它才算看过
     */
    var reviewHold by remember(member.id) { mutableStateOf(false) }
    /** 「待审核」页最近一次取到的待审核：动一下的时候拿它记「看到哪儿了」 */
    var pendingShown by remember(member.id) { mutableStateOf<List<RecordView>>(emptyList()) }
    /** 审核页开着的是哪一页（0 = 待审核，见 ReviewScreen 的 onTabShown） */
    var reviewSubTab by remember { mutableIntStateOf(0) }

    /** 到 newest 为止的待审核都算看过了：记到本机，红点清掉。假界面里不记（那是真账号的红点） */
    fun markPendingSeen(newest: Long) {
        if (newest > reviewSeenId) {
            reviewSeenId = newest
            if (!decoy) lockStore.currentAccountKey()?.let { lockStore.writeReviewSeenId(it, newest) }
        }
        reviewBadge = 0
    }

    // 回到前台：进入「还没动过」的那一段（见 reviewHold）
    LaunchedEffect(member.id) {
        PushEvents.inForeground.collect { if (it) reviewHold = true }
    }

    /**
     * 底下的提示条。millis > 0 是指定停留多久（毫秒）：系统自带的只有「短 / 长 / 不消失」三档，要别的时长得自己到点收
     */
    fun showMessage(text: String, millis: Long = 0L) {
        // 新提示顶掉还在显示的那条，不排队：连着切几次视图时，不会一条接一条地在底下演半天
        snackbar.currentSnackbarData?.dismiss()
        scope.launch {
            if (millis <= 0L) {
                snackbar.showSnackbar(text)
            } else {
                // 先挂一条不自己消失的，到点把它取消掉（取消 = 收起，和新提示顶掉旧提示是同一条路）
                val showing = launch { snackbar.showSnackbar(text, duration = SnackbarDuration.Indefinite) }
                delay(millis)
                showing.cancel()
            }
        }
    }

    // 安卓 13 起发系统通知要用户同意：登录后问一次
    NotificationPermissionRequest()

    // 长连接推来通知（新消息、审核提醒、还款提醒、数据变动）：角标不用等下一个 30 秒。
    // 假界面里：仅在真正的系统通知到来时（过滤掉静默的 isRecordsSync 信号）才触发配戏未读，避免静默同步误刷周洁消息
    LaunchedEffect(member.id, decoy) {
        PushEvents.notices.collect { notice ->
            badgeTick++
            if (decoy && !notice.isRecordsSync) {
                DecoyBackend.onNotice()
                repo.forgetChatDeletions()
            }
        }
    }

    // 实时同步：别人记了一笔 / 改了一笔（或者自己在别的设备上改的），这里马上重新拉数据。
    // 连着来几个信号只刷一次；发信号的这个人自己的 App 也会收到，多刷一次没有坏处
    // 从后台/锁屏回到前台且未锁屏时补刷一次，防止锁屏期间被跳过的 sync 信号漏刷列表；
    // 同时让日历回到当天（若当前正停在二级页如记账/详情/聊天里，不打断操作；若已跨午夜，等退出二级页再回当天）
    var calendarResetTick by remember { mutableIntStateOf(0) }
    var pendingCalendarReset by remember { mutableStateOf(false) }
    var lastForegroundDay by remember { mutableStateOf(DateUtil.today()) }
    var wasActiveForeground by remember { mutableStateOf(activeForeground) }
    LaunchedEffect(activeForeground) {
        if (activeForeground && !wasActiveForeground) {
            refreshTick++
            badgeTick++
            val today = DateUtil.today()
            if (overlay == null) {
                calendarResetTick++
                pendingCalendarReset = false
            } else if (today != lastForegroundDay) {
                pendingCalendarReset = true
            }
            lastForegroundDay = today
        } else if (!activeForeground && wasActiveForeground) {
            lastForegroundDay = DateUtil.today()
        }
        wasActiveForeground = activeForeground
    }
    LaunchedEffect(overlay) {
        if (overlay == null && pendingCalendarReset) {
            pendingCalendarReset = false
            calendarResetTick++
        }
    }

    LaunchedEffect(member.id, activeForeground) {
        if (!activeForeground) return@LaunchedEffect
        PushEvents.notices.filter { it.isRecordsSync }.collectLatest {
            delay(250)
            refreshTick++
        }
    }

    // 「我是谁」在服务端变了（管理员给这个账号打开 / 关掉了账目视图）：仅在前台未锁屏时响应刷新
    val currentMember by rememberUpdatedState(member)
    LaunchedEffect(member.id, activeForeground) {
        if (!activeForeground) return@LaunchedEffect
        PushEvents.notices.filter { it.isMeChanged }.collectLatest {
            val fresh = quiet { repo.me() } ?: return@collectLatest
            if (fresh.simpleView != currentMember.simpleView || fresh.role != currentMember.role) {
                repo.clearCache()
                refreshTick++
            }
            onMemberUpdated(fresh)
            badgeTick++
        }
    }

    // 点了系统通知（App 没开时冷启动、或开着时回到前台）：等锁屏解开后再切到「消息」并打开那个会话
    val isLockedState by rememberUpdatedState(locked)
    LaunchedEffect(member.id) {
        PushEvents.openConversation.collect { id ->
            if (id == null) return@collect
            if (isLockedState) snapshotFlow { isLockedState }.first { !it }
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

    // 角标的后台刷新：仅在前台且未锁屏时每 30 秒静默拉一次，退后台或锁屏暂停轮询（不因切换底栏页签反复触发多余请求）
    val currentTab by rememberUpdatedState(tab)
    LaunchedEffect(badgeTick, activeForeground) {
        if (!activeForeground) return@LaunchedEffect
        while (true) {
            if (currentTab != MainTab.CHAT) {
                quiet { repo.conversations(member.id).sumOf { it.unread } }?.let { unreadTotal = it }
            }
            // 「审核」页开着的时候页面自己回报；账单、报销单一起数（不跟日历的视图走）
            if (currentTab != MainTab.REVIEW) {
                quiet {
                    if (isAdmin) {
                        repo.recordsPending().count { it.id > reviewSeenId }
                    } else {
                        repo.recordsMine().count { it.status == "REJECTED" }
                    }
                }?.let { reviewBadge = it }
            }
            // 有人提了意见，管理员的「我」上有红点。假界面里不出红点（没人真的提），不数
            if (isAdmin && !decoy) feedbackUnread = quiet { repo.feedbackUnread() } ?: feedbackUnread
            delay(30_000)
        }
    }

    // 主页面上按返回不直接退到桌面：先提示「再按一次返回退出」，EXIT_WINDOW_MS 内再按一次才真的退出。
    // 换了页签、开关了覆盖页之后提示作废，免得顺手按一下就被带出 App。
    // 这个处理器要排在页签内容之前：日历收起详情列表这类页面自己的返回处理排在它后面（后注册的先响应）
    var exitArmedAt by remember { mutableLongStateOf(0L) }
    /** 「再按一次返回退出」那句提示：窗口一过只把它收走 */
    var exitHint by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(tab, overlay) { exitArmedAt = 0L }
    BackHandler(enabled = overlay == null) {
        val now = Clock.System.now().toEpochMilliseconds()
        if (now - exitArmedAt < EXIT_WINDOW_MS) {
            exitArmedAt = 0L
            exitApp()
        } else {
            exitArmedAt = now
            // 底下正显示着的提示先收走，这句必须马上让人看见（不能排在别的提示后面）
            snackbar.currentSnackbarData?.dismiss()
            // 记着这一句：窗口过了只收它，别误收这期间顶上来的别的提示
            exitHint?.cancel()
            exitHint = scope.launch { snackbar.showSnackbar("再按一次返回退出") }
            scope.launch {
                delay(EXIT_WINDOW_MS)
                if (exitArmedAt == now) {
                    exitArmedAt = 0L
                    exitHint?.cancel()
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
                        val badge = when (t) {
                            MainTab.CHAT -> unreadTotal
                            MainTab.REVIEW -> reviewBadge
                            else -> 0
                        }
                        // 有人提了使用反馈：「我」页签的图标上挂一个红点，点进去使用反馈那一行上也有
                        val dot = t == MainTab.ME && feedbackUnread > 0
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = {
                                when {
                                    badge > 0 -> BadgedBox(badge = { Badge { Text(if (badge > 99) "99+" else "$badge") } }) {
                                        Icon(t.icon, contentDescription = t.label)
                                    }
                                    dot -> BadgedBox(badge = { Badge() }) {
                                        Icon(t.icon, contentDescription = t.label)
                                    }
                                    else -> Icon(t.icon, contentDescription = t.label)
                                }
                            },
                            label = { Text(t.label) },
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        // 日历页签结构最重（月历分页 + 多周网格）：首次进入后保留实例与已加载月份，切回时直接 place，避免每次重建卡顿
        var calendarMounted by remember { mutableStateOf(tab == MainTab.CALENDAR) }
        val calendarVisible = tab == MainTab.CALENDAR
        if (calendarVisible && !calendarMounted) calendarMounted = true

        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            if (calendarMounted) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, placeable.height) {
                                if (calendarVisible) placeable.place(0, 0)
                            }
                        },
                ) {
                    CalendarScreen(
                        repo = repo,
                        refreshTick = refreshTick,
                        setBusy = setBusy,
                        showMessage = { showMessage(it) },
                        onSessionExpired = onSessionExpired,
                        onAddBill = { overlay = Overlay.AddBill(it) },
                        isAdmin = isAdmin,
                        ownPersonId = member.personId,
                        mode = calendarMode,
                        // 没有账目视图的，操作条里只有「费用报销」
                        hasBillView = hasBillView,
                        onAddExpense = { overlay = Overlay.AddExpense(it) },
                        // 顶上总览入口左边的切换符号：切到另一种视图，记在本机
                        onToggleView = if (canSwitchView) {
                            {
                                val toExpense = !expenseView
                                expenseViewPref = toExpense
                                lockStore.writeExpenseView(toExpense)
                                showMessage(if (toExpense) "已切到报销视图" else "已切到账目视图", millis = 2_000L)
                            }
                        } else null,
                        onOpenRecord = { id, entry -> openRecord(id, entry) },
                        onChanged = { refreshTick++ },
                        resetTick = calendarResetTick,
                        visible = calendarVisible,
                    )
                }
            }
            when (tab) {
                MainTab.CALENDAR -> Unit
                // 聊天界面的文字按聊天自己的字体大小显示（没单独设过就是全局的）
                MainTab.CHAT -> ChatFontScale(chatFontScale ?: fontScale) {
                    ChatListScreen(
                        repo = repo,
                        member = member,
                        refreshTick = refreshTick,
                        activeForeground = activeForeground && overlay == null,
                        setBusy = setBusy,
                        showMessage = { showMessage(it) },
                        onSessionExpired = onSessionExpired,
                        onOpenConversation = { overlay = Overlay.Chat(it) },
                        onUnread = { unreadTotal = it },
                    )
                }
                // 仅在审核页内容区捕获首次触摸以结束 reviewHold，点底部导航栏切走不吞未读红点
                MainTab.REVIEW -> Box(
                    Modifier.fillMaxSize().pointerInput(member.id) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (reviewHold) {
                                reviewHold = false
                                if (reviewSubTab == 0) {
                                    markPendingSeen(pendingShown.maxOfOrNull { it.id } ?: 0L)
                                }
                            }
                        }
                    },
                ) {
                    ReviewScreen(
                        repo = repo,
                        member = member,
                        hasBillView = hasBillView,
                        refreshTick = refreshTick,
                        setBusy = setBusy,
                        showMessage = { showMessage(it) },
                        onSessionExpired = onSessionExpired,
                        onChanged = { refreshTick++ },
                        // 审核页的卡片不是日历条目：默认看转账日条目
                        onOpenRecord = { openRecord(it, BillEntry.TRANSFER) },
                        // 底部操作条的「记一笔」（有账目视图的才有这个按钮）
                        onAddBill = { overlay = Overlay.AddBill() },
                        onBadge = { reviewBadge = it },
                        pendingSeenId = reviewSeenId,
                        // 管理员正看着待审核这一页：这一页上的交过来
                        onPendingShown = { pending ->
                            pendingShown = pending
                            // App 在后台/锁屏时刷出来的、刚回到前台还没动过的，不算看过：红点照出没看过的条数
                            if (!activeForeground || reviewHold) {
                                reviewBadge = pending.count { it.id > reviewSeenId }
                            } else {
                                markPendingSeen(pending.maxOfOrNull { it.id } ?: 0L)
                            }
                        },
                        onTabShown = { reviewSubTab = it },
                        // 底部操作条的「费用报销」
                        onAddExpense = { overlay = Overlay.AddExpense() },
                    )
                }
                MainTab.ME -> MeScreen(
                    repo = repo,
                    member = member,
                    lockStore = lockStore,
                    decoy = decoy,
                    themeMode = themeMode,
                    fontScale = fontScale,
                    chatFontScale = chatFontScale,
                    meTick = meTick,
                    // 还没看过的反馈：使用反馈那一行上的红点；推送现在走哪条路：写在「通知与推送」那一行上
                    feedbackUnread = feedbackUnread,
                    pushLabel = pushLabel,
                    setBusy = setBusy,
                    showMessage = { showMessage(it) },
                    onSessionExpired = onSessionExpired,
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
                            activeForeground = activeForeground,
                            onClose = { overlay = null },
                            setBusy = setBusy,
                            showMessage = { showMessage(it) },
                            onSessionExpired = onSessionExpired,
                            // 删过消息：底下的会话列表重新取一遍（最后一条的预览可能变了）
                            onChanged = { refreshTick++ },
                        )
                    }
                }
                is Overlay.AddExpense -> AddExpenseScreen(
                    repo = repo,
                    initialDate = o.date,
                    onClose = { overlay = null },
                    onDone = { msg ->
                        overlay = null
                        refreshTick++
                        showMessage(msg)
                    },
                    setBusy = setBusy,
                    showMessage = { showMessage(it) },
                    onSessionExpired = onSessionExpired,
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
                    setBusy = setBusy,
                    showMessage = { showMessage(it) },
                    onSessionExpired = onSessionExpired,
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
                        simpleView = expenseView,
                    )
                    // 使用反馈：谁都能提；成员看自己提的，管理员看本团队全部的。
                    // 有人刚提了一条（长连接推了「数据变了」）：页面重新取一遍，新来的这条也一起看到了
                    MePage.FEEDBACK -> FeedbackScreen(
                        repo = repo,
                        me = member,
                        refreshTick = refreshTick,
                        activeForeground = activeForeground,
                        // 页面里看到过的都算看过了：红点消掉
                        onSeen = { feedbackUnread = 0 },
                        onClose = closeMePage,
                        setBusy = setBusy,
                        showMessage = { showMessage(it) },
                        onSessionExpired = onSessionExpired,
                    )
                    MePage.LOCK -> SettingPage("应用锁", onClose = closeMePage) {
                        AppLockSettings(store = lockStore, decoy = decoy, showMessage = { showMessage(it) })
                    }
                    MePage.ACCOUNTS -> AccountsScreen(
                        store = lockStore,
                        currentKey = lockStore.currentAccountKey().orEmpty(),
                        onSwitch = onSwitchAccount,
                        onAdd = { overlay = Overlay.Me(MePage.ADD_ACCOUNT) },
                        onClose = closeMePage,
                    )
                    // 添加账号：就是登录页，登录成功整个界面换成新账号；取消就回到当前账号
                    MePage.ADD_ACCOUNT -> LoginScreen(
                        repo = repo,
                        accounts = lockStore.accounts().filter { it.key != lockStore.currentAccountKey() },
                        onLoggedIn = { overlay = null; onAccountLoggedIn(it) },
                        onSwitch = { onSwitchAccount(it.key) },
                        adding = true,
                        onCancel = closeMePage,
                    )
                    // 用户 ID 保护名单：只有管理员有（普通用户完全看不到这个页面）
                    MePage.ID_PROTECTION -> IdProtectionScreen(
                        repo = repo,
                        onClose = closeMePage,
                        setBusy = setBusy,
                        showMessage = { showMessage(it) },
                        onSessionExpired = onSessionExpired,
                    )
                    // 通知与推送：内置推送的开关 + 通知 / 省电策略有问题时的提示。拨了开关，界面按服务器返回的「我是谁」换推送的路数
                    MePage.NOTIFY -> NotificationSettingsScreen(
                        member = member,
                        repo = repo,
                        decoy = decoy,
                        setBusy = setBusy,
                        showMessage = { showMessage(it) },
                        onSessionExpired = onSessionExpired,
                        onUpdated = onMemberUpdated,
                        onClose = closeMePage,
                    )
                    MePage.USERS -> UsersScreen(
                        repo = repo,
                        me = member,
                        onClose = closeMePage,
                        setBusy = setBusy,
                        showMessage = { showMessage(it) },
                        onSessionExpired = onSessionExpired,
                        onLogout = onLogout,
                        canUseFingerprint = lockStore.readBioUnlock() && com.lensen.one.ui.biometricAvailable(),
                    )
                    MePage.ASSIGN -> AssignmentsScreen(
                        repo = repo,
                        onClose = closeMePage,
                        setBusy = setBusy,
                        showMessage = { showMessage(it) },
                        onSessionExpired = onSessionExpired,
                        onLogout = onLogout,
                    )
                    MePage.RETENTION -> RetentionScreen(
                        repo = repo,
                        onClose = closeMePage,
                        setBusy = setBusy,
                        showMessage = { showMessage(it) },
                        onSessionExpired = onSessionExpired,
                        onLogout = onLogout,
                    )
                }
                is Overlay.RecordDetail -> key(o.recordId, recordOpenTick) {
                    // 点开时从缩小的状态放大出来；关掉时缩小收回到点开它的那个列表。
                    // 换条目（转账日 ⇄ 还款日）不算重新点开：不重放放大动画
                    val visibility = remember { MutableTransitionState(false).apply { targetState = true } }
                    LaunchedEffect(detailClosing) {
                        if (!detailClosing) return@LaunchedEffect
                        try {
                            visibility.targetState = false
                            // 等收回动画放完
                            snapshotFlow { visibility.isIdle }.first { it }
                            overlay = null
                        } finally {
                            detailClosing = false
                        }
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
                            onClose = { detailClosing = true },
                            onChanged = { refreshTick++ },
                            setBusy = setBusy,
                            showMessage = { showMessage(it) },
                            onSessionExpired = onSessionExpired,
                            onSwitchEntry = { overlay = Overlay.RecordDetail(o.recordId, it) },
                        )
                    }
                }
            }

            // 打开 App 时发现的新版本：这次打开只弹一次，点外面收起来下次打开还会弹；「不再弹出」记到本机，出了更新的版本才再弹
            if (!locked) {
                updatePrompt?.let { info ->
                    UpdateDialog(
                        versionName = info.versionName,
                        downloadUrl = repo.apkDownloadUrl(),
                        expectedSha256 = info.sha256,
                        targetPackageName = info.packageName,
                        targetSigningSha256 = info.signingSha256,
                        onLater = onUpdateLater,
                        onIgnore = { onUpdateIgnored(info.versionCode) },
                        // 不放「暂不更新」按钮：点窗口外面就收起来，下次打开还会弹
                        laterLabel = null,
                        onDone = { showMessage(it) },
                    )
                }
            }

            LoadingOverlay(busyCount > 0)
        }
    }
}
