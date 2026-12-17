package com.lensen.one.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AssignmentInd
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lensen.one.data.ApkInstaller
import com.lensen.one.data.AppMeta
import com.lensen.one.data.AppUpdateInfo
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.SessionExpiredException
import com.lensen.one.data.TokenStore
import com.lensen.one.ui.FieldError
import com.lensen.one.ui.FontScale
import com.lensen.one.ui.LockEvents
import com.lensen.one.ui.OnePalette
import com.lensen.one.ui.PasswordField
import com.lensen.one.ui.ThemeMode
import com.lensen.one.ui.dialogCall
import com.lensen.one.ui.notificationIssue
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 「我」页上点进去的小页面（App.kt 把它们做成整屏的覆盖页） */
enum class MePage { DISPLAY, LOCK, NOTIFY, ACCOUNTS, ADD_ACCOUNT, USERS, ID_PROTECTION, ASSIGN, RETENTION, FEEDBACK }

/**
 * 我：头像、名字、用户 ID（点一下复制）、身份；下面是按类分组的卡片，每行点进去是一个小页面——
 * 账号与安全（编辑资料 / 修改密码 / 应用锁 / 切换账号 / 添加账号）、显示与通知（外观与字体；通知与推送：内置推送的开关，
 * 通知或后台连接有问题时那一行上直接写出来）、
 * 权限管理（用户管理 / 用户 ID 保护名单 / 审核分配 / 账目保留期，只有管理员有这一组）、
 * 关于（版本 / 使用反馈），最下面是退出登录。
 * 多账号（切换 / 添加）在假界面里不给：它们背后撑着的是真实账号的登录态，切了会乱
 */
@Composable
fun MeScreen(
    repo: OneRepository,
    member: MemberInfo,
    /** 应用锁的本机设置：卡片上要显示应用锁开了哪几样 */
    lockStore: TokenStore,
    /** 现在是不是阴阳（假）界面：假界面里「应用锁」那行不透露还有保护密码 */
    decoy: Boolean,
    themeMode: String,
    /** 全局的字体大小：见 FontScale */
    fontScale: Float,
    /** 聊天界面单独的字体大小；null = 跟随全局 */
    chatFontScale: Float?,
    /** 从小页面回来时加一：卡片上的概要（共几人、保留期几个月…）跟着刷新 */
    meTick: Int,
    /** 还没看过的使用反馈有几条：大于 0 时使用反馈那一行上有红点（管理员才有） */
    feedbackUnread: Int = 0,
    /** 消息通知现在走哪条路的一句（「阿里云推送」/「内置推送」），写在「通知与推送」那一行上；null = 不写 */
    pushLabel: String? = null,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onLogout: () -> Unit,
    onMemberUpdated: (MemberInfo) -> Unit,
    onOpen: (MePage) -> Unit,
) {
    val isAdmin = member.role == "ADMIN"
    var editName by remember { mutableStateOf(false) }
    var editPass by remember { mutableStateOf(false) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateDialog by remember { mutableStateOf<AppUpdateInfo?>(null) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    /** 用户 ID 复制出去，发给要聊的人；对方在「发起会话」里粘贴 */
    fun copyChatId(id: String) {
        clipboard.setText(AnnotatedString(id))
        showMessage("用户 ID 已复制")
    }

    fun checkUpdate() {
        scope.launch {
            safeCall(
                setBusy = { checkingUpdate = it },
                showMessage = showMessage,
                onSessionExpired = onSessionExpired,
            ) {
                val info = repo.checkUpdate(AppMeta.VERSION_CODE)
                if (info.hasUpdate) updateDialog = info
                else showMessage("已是最新版本")
            }
        }
    }

    // ---------- 卡片上的概要 ----------

    // 假界面里只说「已开启」；从应用锁页回来后重新看
    val lockSummary = remember(meTick, decoy) {
        when {
            decoy -> "已开启"
            lockStore.readLockPin() == null -> "未开启"
            else -> listOfNotNull(
                "解锁密码",
                if (lockStore.readBioUnlock()) "指纹" else null,
                if (lockStore.readDecoyPin() != null) "保护密码" else null,
            ).joinToString(" · ")
        }
    }
    // 这台设备上登录过几个账号（多账号）：从切换账号的页面回来后重新看
    val accountCount = remember(meTick, decoy) { if (decoy) 0 else lockStore.accounts().size }
    val displaySummary = when (themeMode) {
        ThemeMode.LIGHT -> "浅色"
        ThemeMode.DARK -> "深色"
        else -> "跟随系统"
    } + " · 全局${FontScale.labelOf(fontScale)} · " +
        (chatFontScale?.let { "聊天${FontScale.labelOf(it)}" } ?: "聊天跟随全局")
    // 系统通知被关了、或省电策略还管着这个 App 时的那一句，写在「通知与推送」那一行上；从系统设置页回来后重新看
    val notifyIssue = remember(meTick) { notificationIssue() }

    // 权限管理那几张卡片的概要：共几人、几个人指派了审核人、保留期几个月
    var memberCount by remember { mutableStateOf<Int?>(null) }
    var assignedCount by remember { mutableStateOf<Int?>(null) }
    var retentionMonths by remember { mutableStateOf<Int?>(null) }
    var protectedCount by remember { mutableStateOf<Int?>(null) }

    /** 静默取数：取不到就不显示概要；会话过期除外 */
    suspend fun <T> summary(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: SessionExpiredException) {
        onSessionExpired()
        null
    } catch (_: Exception) {
        null
    }

    LaunchedEffect(member.id, isAdmin, meTick) {
        if (!isAdmin) return@LaunchedEffect
        memberCount = summary { repo.members().size }
        // 保护名单是聊天上的事，哪种视图都有
        protectedCount = summary { repo.protectedIds().size }
        // 审核分配管的是「谁审谁的提交」：管理员两种视图都有，都要看
        assignedCount = summary { repo.assignments().count { it.adminId != null } }
        // 账目保留期只清账单：假界面固定是报销视图的样子，没有这一行（假数据也不答这个接口）
        if (decoy) return@LaunchedEffect
        retentionMonths = summary { repo.retention().months }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        // 头部：头像；右边从上到下三行——名字、用户 ID（复制图标紧跟在 ID 右边）、身份
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 20.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                Modifier.size(64.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.Person,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    member.displayName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 点 ID 或点它右边的图标都能复制
                member.chatId?.let { id ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            id,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            letterSpacing = 1.sp,
                            modifier = Modifier.clickable { copyChatId(id) },
                        )
                        Icon(
                            Icons.Outlined.ContentCopy,
                            contentDescription = "复制用户 ID",
                            modifier = Modifier.clickable { copyChatId(id) }.padding(3.dp).size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    if (isAdmin) "管理员" else "成员",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        MeGroup(
            "账号与安全",
            listOfNotNull(
                MeEntry(Icons.Outlined.Edit, "编辑资料", onClick = { editName = true }),
                MeEntry(Icons.Outlined.Password, "修改密码", onClick = { editPass = true }),
                MeEntry(Icons.Outlined.Lock, "应用锁", lockSummary) { onOpen(MePage.LOCK) },
                // 多账号：假界面里不给（见文件头上的说明）
                if (!decoy) MeEntry(Icons.Outlined.SwapHoriz, "切换账号", if (accountCount > 1) "已登录 $accountCount 个" else null) {
                    onOpen(MePage.ACCOUNTS)
                } else null,
                if (!decoy) MeEntry(Icons.Outlined.PersonAdd, "添加账号", "不退出当前账号，再登录一个") {
                    onOpen(MePage.ADD_ACCOUNT)
                } else null,
            ),
        )
        MeGroup(
            "显示与通知",
            listOfNotNull(
                MeEntry(Icons.Outlined.Palette, "外观与字体", displaySummary) { onOpen(MePage.DISPLAY) },
                // 这一行一直有：里面是「内置推送」的开关；通知或省电策略有问题时，那一行上直接写出来
                MeEntry(Icons.Outlined.NotificationsActive, "通知与推送", notifyIssue ?: pushLabel) { onOpen(MePage.NOTIFY) },
            ),
        )
        if (isAdmin) {
            MeGroup(
                "权限管理",
                listOfNotNull(
                    MeEntry(Icons.Outlined.Group, "用户管理", memberCount?.let { "共 $it 人" }) { onOpen(MePage.USERS) },
                    // 普通用户完全没有这一行
                    MeEntry(Icons.Outlined.Security, "用户 ID 保护名单", protectedCount?.let { if (it > 0) "$it 个" else "还没有人" }) {
                        onOpen(MePage.ID_PROTECTION)
                    },
                    // 审核分配：管理员两种视图都有，照样有
                    MeEntry(Icons.Outlined.AssignmentInd, "审核分配", assignedCount?.let { if (it > 0) "$it 人已指派" else "尚未指派" }) {
                        onOpen(MePage.ASSIGN)
                    },
                    // 账目保留期只清账单：假界面固定是报销视图的样子，不显示
                    if (!decoy) MeEntry(Icons.Outlined.Schedule, "账目保留期", retentionMonths?.let { "$it 个月" }) { onOpen(MePage.RETENTION) } else null,
                ),
            )
        }
        MeGroup(
            "关于",
            listOfNotNull(
                MeEntry(
                    Icons.Outlined.Info,
                    "版本 v${AppMeta.VERSION_NAME}",
                    trailing = {
                        TextButton(onClick = { checkUpdate() }) {
                            if (checkingUpdate) CircularProgressIndicator(Modifier.size(16.dp))
                            else Text("检查更新")
                        }
                    },
                    onClick = { checkUpdate() },
                ),
                // 有人提了意见还没看过：图标右上角一个红点
                MeEntry(Icons.Outlined.Feedback, "使用反馈", "提意见、报问题", dot = feedbackUnread > 0) {
                    onOpen(MePage.FEEDBACK)
                },
            ),
        )

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = OnePalette.colors.settingCard,
            modifier = Modifier.padding(top = 18.dp),
        ) {
            TextButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
                Text("退出登录", color = MaterialTheme.colorScheme.error)
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    if (editName) {
        var newName by remember { mutableStateOf(member.displayName) }
        var submitted by remember { mutableStateOf(false) }
        // 服务端拒绝的原因：弹窗盖住了底部提示条，只能显示在弹窗里
        var requestError by remember { mutableStateOf<String?>(null) }
        val nameError = if (newName.isBlank()) "昵称不能为空" else null
        AlertDialog(
            onDismissRequest = { editName = false },
            title = { Text("编辑资料") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it; requestError = null },
                        label = { Text("昵称") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = submitted && nameError != null,
                        supportingText = { if (submitted && nameError != null) Text(nameError) },
                    )
                    FieldError(requestError)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    submitted = true
                    if (nameError != null) return@TextButton
                    scope.launch {
                        dialogCall(setBusy, onError = { requestError = it }, onSessionExpired) {
                            val p = repo.updateProfile(newName.trim())
                            onMemberUpdated(member.copy(displayName = p.displayName))
                            showMessage("已保存")
                            editName = false
                        }
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editName = false }) { Text("取消") } },
        )
    }

    if (editPass) {
        var oldPass by remember { mutableStateOf("") }
        var newPass by remember { mutableStateOf("") }
        var submitted by remember { mutableStateOf(false) }
        // 原密码不对这类原因要让人看见：弹窗盖住了底部提示条
        var requestError by remember { mutableStateOf<String?>(null) }
        val oldError = if (oldPass.isEmpty()) "请填写原密码" else null
        val newError = if (newPass.length !in 8..64) "新密码需为 8-64 位" else null
        AlertDialog(
            onDismissRequest = { editPass = false },
            title = { Text("修改密码") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PasswordField(
                        value = oldPass,
                        onValueChange = { oldPass = it },
                        label = "原密码",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (submitted) FieldError(oldError)
                    PasswordField(
                        value = newPass,
                        onValueChange = { newPass = it },
                        label = "新密码（8-64 位）",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (submitted) FieldError(newError)
                    FieldError(requestError)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    submitted = true
                    if (oldError != null || newError != null) return@TextButton
                    scope.launch {
                        dialogCall(setBusy, onError = { requestError = it }, onSessionExpired) {
                            repo.changePassword(oldPass, newPass)
                            showMessage("密码已修改，请重新登录")
                            editPass = false
                            onLogout()
                        }
                    }
                }) { Text("确认修改") }
            },
            dismissButton = { TextButton(onClick = { editPass = false }) { Text("取消") } },
        )
    }

    // 自己点「检查更新」看到的：锁屏期间不挂载，避免异步返回的弹窗叠在锁屏 Dialog 之上
    val locked by LockEvents.locked.collectAsState()
    if (!locked) {
        updateDialog?.let { info ->
            UpdateDialog(
                versionName = info.versionName,
                onLater = { updateDialog = null },
                onDownload = {
                    updateDialog = null
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            ApkInstaller.downloadAndInstall(repo.apkDownloadUrl(), info.sha256)
                            showMessage("下载完成，请在系统弹窗中确认安装")
                        }
                    }
                },
            )
        }
    }
}

/** 「我」页卡片上的一行 */
private class MeEntry(
    val icon: ImageVector,
    val title: String,
    /** 标题下面的一句概要 */
    val subtitle: String? = null,
    /** 右边自己放东西（比如一个按钮）；不放就是箭头 */
    val trailing: (@Composable () -> Unit)? = null,
    /** 图标右上角挂一个红点（比如有没看过的反馈） */
    val dot: Boolean = false,
    val onClick: () -> Unit,
)

/** 一张卡片：上面一行小标题，下面是圆角的卡片，行与行之间隔一条线 */
@Composable
private fun MeGroup(title: String, entries: List<MeEntry>) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 6.dp),
    )
    Surface(shape = RoundedCornerShape(16.dp), color = OnePalette.colors.settingCard) {
        Column(Modifier.fillMaxWidth()) {
            entries.forEachIndexed { index, entry ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 64.dp))
                MeEntryRow(entry)
            }
        }
    }
}

@Composable
private fun MeEntryRow(entry: MeEntry) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = entry.onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box {
            Box(
                Modifier
                    .size(36.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    entry.icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            // 红点压在图标方块的角上，描一圈和卡片同色的边
            if (entry.dot) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(12.dp)
                        .background(MaterialTheme.colorScheme.error, CircleShape)
                        .border(2.dp, OnePalette.colors.settingCard, CircleShape),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(entry.title, style = MaterialTheme.typography.bodyLarge)
            entry.subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        entry.trailing?.invoke() ?: Icon(
            Icons.Outlined.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
