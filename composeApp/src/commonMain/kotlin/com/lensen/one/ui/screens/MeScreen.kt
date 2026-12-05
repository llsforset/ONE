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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lensen.one.data.ApkInstaller
import com.lensen.one.data.AppMeta
import com.lensen.one.data.MemberBrief
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.RetentionView
import com.lensen.one.ui.FieldError
import com.lensen.one.ui.FontScale
import com.lensen.one.ui.NotificationSettingItem
import com.lensen.one.ui.PasswordField
import com.lensen.one.ui.PlainNextKeyboard
import com.lensen.one.ui.SearchKeyboard
import com.lensen.one.ui.ThemeMode
import com.lensen.one.ui.dialogCall
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch

/** 我：头像，右边三行：名字、聊天 ID（点 ID 或右边的图标复制）、身份；下面是编辑资料、修改密码、设置入口、退出登录 */
@Composable
fun MeScreen(
    repo: OneRepository,
    member: MemberInfo,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onLogout: () -> Unit,
    onMemberUpdated: (MemberInfo) -> Unit,
    onOpenSettings: () -> Unit,
) {
    var editName by remember { mutableStateOf(false) }
    var editPass by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    /** 聊天 ID 复制出去，发给要聊的人；对方在「发起会话」里粘贴 */
    fun copyChatId(id: String) {
        clipboard.setText(AnnotatedString(id))
        showMessage("聊天 ID 已复制")
    }

    Column(Modifier.fillMaxSize()) {
        // 头部：头像；右边从上到下三行——名字、聊天 ID（复制图标紧跟在 ID 右边）、身份
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp),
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
                // 聊天 ID 复制出去，发给要聊的人；对方在「发起会话」里粘贴。点 ID 或点它右边的图标都行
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
                            contentDescription = "复制聊天 ID",
                            modifier = Modifier.clickable { copyChatId(id) }.padding(3.dp).size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    if (member.role == "ADMIN") "管理员" else "成员",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        HorizontalDivider()

        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            SettingsRow("编辑资料") { editName = true }
            SettingsRow("修改密码") { editPass = true }
            SettingsRow("设置") { onOpenSettings() }
        }

        Spacer(Modifier.weight(1f))
        TextButton(
            onClick = onLogout,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 24.dp),
        ) {
            Text("退出登录", color = MaterialTheme.colorScheme.error)
        }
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
}

/** 设置行：线条箭头，整行可点 */
@Composable
fun SettingsRow(text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        Icon(
            Icons.Outlined.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp))
}

/**
 * 设置页：所有账号有 外观（跟随系统 / 浅色 / 深色）/ 字体大小（只存本机）/ 版本更新 / 退出登录；
 * 管理员另外有 用户管理 / 审核分配 / 账目保留期（对普通成员完全不可见）。
 * 改角色、指派审核人、改保留期都要先确认：改角色后对方要重新登录，保留期关系到会不会删账。
 * 用户管理与审核分配列出全员，可按用户名 / 昵称搜索。
 */
@Composable
fun SettingsScreen(
    repo: OneRepository,
    member: MemberInfo,
    themeMode: String,
    onClose: () -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onLogout: () -> Unit,
    onChanged: () -> Unit,
    onThemeChanged: (String) -> Unit = {},
    /** 字体大小（只存本机）：见 FontScale */
    fontScale: Float = FontScale.DEFAULT,
    onFontScaleChanged: (Float) -> Unit = {},
) {
    val isAdmin = member.role == "ADMIN"
    var members by remember { mutableStateOf<List<MemberBrief>>(emptyList()) }
    var assignments by remember { mutableStateOf<Map<Long, Long>>(emptyMap()) }
    var retention by remember { mutableStateOf<RetentionView?>(null) }
    var showAddUser by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    var userQuery by remember { mutableStateOf("") }
    var assignQuery by remember { mutableStateOf("") }

    var newUsername by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var newDisplayName by remember { mutableStateOf("") }
    var newRole by remember { mutableStateOf("MEMBER") }
    var addUserSubmitted by remember { mutableStateOf(false) }
    // 各弹窗里服务端拒绝的原因（同 MeScreen：弹窗盖住了底部提示条）
    var addUserError by remember { mutableStateOf<String?>(null) }
    var roleError by remember { mutableStateOf<String?>(null) }
    var assignError by remember { mutableStateOf<String?>(null) }
    var retentionError by remember { mutableStateOf<String?>(null) }

    // 等确认的操作
    var roleTarget by remember { mutableStateOf<MemberBrief?>(null) }
    var assignTarget by remember { mutableStateOf<MemberBrief?>(null) }
    var assignPick by remember { mutableStateOf<Long?>(null) }
    var retentionTarget by remember { mutableStateOf<Int?>(null) }
    var retentionAffected by remember { mutableIntStateOf(0) }

    var checkingUpdate by remember { mutableStateOf(false) }
    var updateDialog by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(reload) {
        if (!isAdmin) return@LaunchedEffect
        loadOr({ onLogout() }, showMessage, "settings") {
            members = repo.members()
            assignments = repo.assignments().filter { it.adminId != null }.associate { it.memberId to it.adminId!! }
            retention = repo.retention()
        }
    }

    /** 关键词为空时即全员 */
    fun hits(query: String): List<MemberBrief> = members.filter {
        it.username.contains(query.trim(), ignoreCase = true) ||
            it.displayName.contains(query.trim(), ignoreCase = true)
    }

    val admins = members.filter { it.role == "ADMIN" }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            item { FormHeader("设置", onClose = onClose) }

            item { SettingsSection("通用") }
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text("外观", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "跟随系统" to ThemeMode.SYSTEM,
                            "浅色" to ThemeMode.LIGHT,
                            "深色" to ThemeMode.DARK,
                        ).forEach { (label, mode) ->
                            FilterChip(
                                selected = themeMode == mode,
                                onClick = { onThemeChanged(mode) },
                                label = { Text(label) },
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "「跟随系统」时和手机系统的深浅色保持一致",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            }
            // 字体大小：标准两边各两档；存在本机，只改自己这台设备上的显示
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text("字体大小", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(6.dp))
                    val index = FontScale.indexOf(fontScale)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedIconButton(
                            onClick = { onFontScaleChanged(FontScale.STEPS[index - 1]) },
                            enabled = index > 0,
                        ) { Icon(Icons.Outlined.Remove, contentDescription = "调小") }
                        Text(
                            FontScale.LABELS[index],
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedIconButton(
                            onClick = { onFontScaleChanged(FontScale.STEPS[index + 1]) },
                            enabled = index < FontScale.STEPS.lastIndex,
                        ) { Icon(Icons.Outlined.Add, contentDescription = "调大") }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "只影响这台设备上的显示，别人看到的字号不会变",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            }
            // 通知权限没给、或省电策略还管着这个 App 时才显示；正常时什么都不显示
            item { NotificationSettingItem() }

            if (isAdmin) {
                item { SettingsSection("用户管理") }
                item {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Button(onClick = {
                            newUsername = ""; newPassword = ""; newDisplayName = ""; newRole = "MEMBER"
                            addUserSubmitted = false
                            addUserError = null
                            showAddUser = true
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text("新增用户")
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = userQuery,
                            onValueChange = { userQuery = it },
                            label = { Text("搜索成员（用户名 / 昵称）") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            keyboardOptions = SearchKeyboard,
                        )
                        Spacer(Modifier.height(8.dp))
                        val users = hits(userQuery)
                        Text(
                            if (users.isEmpty()) "没有匹配的成员" else "共 ${users.size} 人",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        users.forEach { m ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${m.displayName}（${m.username}）", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        if (m.role == "ADMIN") "管理员" else "成员",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (m.role == "ADMIN") MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { roleError = null; roleTarget = m }) {
                                    Text(if (m.role == "ADMIN") "降为成员" else "升为管理员")
                                }
                            }
                        }
                    }
                }

                item { SettingsSection("审核分配") }
                item {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Text(
                            "指派后，成员新提交的账单只由这位管理员审核；不指派则所有管理员都能审。点一行修改。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = assignQuery,
                            onValueChange = { assignQuery = it },
                            label = { Text("搜索成员") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            keyboardOptions = SearchKeyboard,
                        )
                        Spacer(Modifier.height(8.dp))
                        val rows = hits(assignQuery).filter { it.role == "MEMBER" }
                        if (rows.isEmpty()) {
                            Text(
                                "没有匹配的成员",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        rows.forEach { m ->
                            val adminId = assignments[m.id]
                            val adminName = members.firstOrNull { it.id == adminId }?.displayName
                            // 整行可点，点开选审核人
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        assignPick = adminId
                                        assignError = null
                                        assignTarget = m
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(m.displayName, style = MaterialTheme.typography.bodyMedium)
                                    Text(m.username, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(
                                    adminName ?: "未指派",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (adminName != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Icon(
                                    Icons.Outlined.ChevronRight,
                                    contentDescription = "选择审核人",
                                    modifier = Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                }

                item { SettingsSection("账目保留期") }
                item {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 3, 6, 12).forEach { months ->
                                FilterChip(
                                    selected = retention?.months == months,
                                    onClick = {
                                        // 改之前先看会影响多少笔，确认了再改
                                        scope.launch {
                                            safeCall(setBusy, showMessage, onSessionExpired) {
                                                val view = repo.retention()
                                                retention = view
                                                retentionAffected = view.affected[months.toString()] ?: 0
                                                retentionError = null
                                                retentionTarget = months
                                            }
                                        }
                                    },
                                    label = { Text("$months 个月") },
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "超过保留期的账单会被自动清理。结算和还款都完成的账单才会被清理，只要有一个没完成就不受影响。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item { SettingsSection("版本更新") }
            item {
                // 与上面「降为成员」同一套样式：左侧说明、右侧文字按钮
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "当前版本 v${AppMeta.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        scope.launch {
                            safeCall(
                                setBusy = { checkingUpdate = it },
                                showMessage = showMessage,
                                onSessionExpired = onSessionExpired,
                            ) {
                                val info = repo.checkUpdate(AppMeta.VERSION_CODE)
                                if (info.hasUpdate) updateDialog = info.versionName
                                else showMessage("已是最新版本")
                            }
                        }
                    }) {
                        if (checkingUpdate) CircularProgressIndicator(Modifier.size(16.dp))
                        else Text("检查更新")
                    }
                }
            }

            item { SettingsSection("账号") }
            item {
                TextButton(
                    onClick = onLogout,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                ) { Text("退出登录", color = MaterialTheme.colorScheme.error) }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    // 改角色：先说清楚后果
    roleTarget?.let { m ->
        val promote = m.role != "ADMIN"
        val self = m.id == member.id
        AlertDialog(
            onDismissRequest = { roleTarget = null },
            title = { Text(if (promote) "把 ${m.displayName} 升为管理员？" else "把 ${m.displayName} 降为成员？") },
            text = {
                Column {
                    Text(
                        when {
                            // 自己降自己：改完当前登录立刻失效，回到登录页
                            self && !promote -> "降为成员后你只能提交自己的账单，看不到审核和管理功能。改完后需要重新登录。"
                            self -> "升为管理员后你能审核账单、看到全租户的账目、管理用户和保留期。改完后需要重新登录。"
                            promote -> "升为管理员后，TA 能审核账单、看到全租户的账目、管理用户和保留期。TA 需要重新登录后才会看到这些功能。"
                            else -> "降为成员后，TA 只能提交自己的账单，看不到审核和管理功能，名下的账目不受影响。TA 需要重新登录后才会生效。"
                        },
                    )
                    // 比如「至少保留一名管理员」
                    FieldError(roleError)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        dialogCall(setBusy, onError = { roleError = it }, onSessionExpired) {
                            repo.changeRole(m.id, if (promote) "ADMIN" else "MEMBER")
                            roleTarget = null
                            if (self) {
                                showMessage("角色已变更，请重新登录")
                                onLogout()
                            } else {
                                showMessage(if (promote) "已升为管理员，TA 需要重新登录" else "已降为成员，TA 需要重新登录")
                                reload++
                            }
                        }
                    }
                }) {
                    Text(
                        if (promote) "升为管理员" else "降为成员",
                        color = if (promote) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = { TextButton(onClick = { roleTarget = null }) { Text("取消") } },
        )
    }

    // 审核分配：从管理员里选一个
    assignTarget?.let { m ->
        AlertDialog(
            onDismissRequest = { assignTarget = null },
            title = { Text("审核分配 · ${m.displayName}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "指派后，TA 新提交的账单只由这位管理员审核；不指派则所有管理员都能审。已经在待审核里的不受影响。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().clickable { assignPick = null },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = assignPick == null, onClick = { assignPick = null })
                        Text("不指派（所有管理员可审）", style = MaterialTheme.typography.bodyMedium)
                    }
                    admins.forEach { a ->
                        Row(
                            Modifier.fillMaxWidth().clickable { assignPick = a.id },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = assignPick == a.id, onClick = { assignPick = a.id })
                            Text("${a.displayName}（${a.username}）", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    FieldError(assignError)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val pick = assignPick
                    scope.launch {
                        dialogCall(setBusy, onError = { assignError = it }, onSessionExpired) {
                            repo.assignReviewer(m.id, pick)
                            showMessage(if (pick == null) "已取消指派（所有管理员可审）" else "已指派给 ${admins.firstOrNull { it.id == pick }?.displayName}")
                            assignTarget = null
                            reload++
                        }
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { assignTarget = null }) { Text("取消") } },
        )
    }

    // 保留期：会删账的开关（只删结算和还款都完成的旧账），改之前确认，并说明会影响几笔
    retentionTarget?.let { months ->
        val current = retention?.months ?: months
        val shrinking = current > months
        AlertDialog(
            onDismissRequest = { retentionTarget = null },
            title = { Text("保留期改为 $months 个月？") },
            text = {
                Column {
                    Text(
                        when {
                            !shrinking -> "保留期变长，不会额外清理账单。以后超过 $months 个月、结算和还款都完成的账单会被自动清理。"
                            retentionAffected > 0 -> "按现在的数据，超过 $months 个月、结算和还款都完成的账单有 ${retentionAffected} 笔，确认后会在自动清理时删除，无法恢复。还有没结算或没还款的账单不会被清理。"
                            else -> "按现在的数据，目前没有超过 $months 个月、结算和还款都完成的账单，不会有账单被清理。还有没结算或没还款的账单不会被清理。"
                        },
                    )
                    FieldError(retentionError)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        dialogCall(setBusy, onError = { retentionError = it }, onSessionExpired) {
                            retention = repo.setRetentionMonths(months)
                            retentionTarget = null
                            showMessage("保留期已设为 $months 个月")
                        }
                    }
                }) {
                    Text(
                        if (shrinking) "确认清理" else "确认",
                        color = if (shrinking) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            },
            dismissButton = { TextButton(onClick = { retentionTarget = null }) { Text("取消") } },
        )
    }

    if (showAddUser) {
        val usernameError = if (newUsername.isBlank()) "请填写用户名" else null
        val passwordError = if (newPassword.length !in 8..64) "密码需为 8-64 位" else null
        val nameError = if (newDisplayName.isBlank()) "请填写昵称" else null
        val errors = listOfNotNull(usernameError, passwordError, nameError)
        AlertDialog(
            onDismissRequest = { showAddUser = false },
            title = { Text("新增用户") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (addUserSubmitted && errors.isNotEmpty()) {
                        Text(
                            if (errors.size == 1) errors.first() else "有 ${errors.size} 处还没填对，已标红",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    // 比如「用户名已存在」
                    FieldError(addUserError)
                    OutlinedTextField(
                        value = newUsername, onValueChange = { newUsername = it; addUserError = null },
                        label = { Text("用户名") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = PlainNextKeyboard,
                        isError = addUserSubmitted && usernameError != null,
                        supportingText = { if (addUserSubmitted && usernameError != null) Text(usernameError) },
                    )
                    PasswordField(
                        value = newPassword,
                        onValueChange = { newPassword = it },
                        label = "初始密码（8-64 位）",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (addUserSubmitted && passwordError != null) FieldError(passwordError)
                    OutlinedTextField(
                        value = newDisplayName, onValueChange = { newDisplayName = it },
                        label = { Text("昵称") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        isError = addUserSubmitted && nameError != null,
                        supportingText = { if (addUserSubmitted && nameError != null) Text(nameError) },
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = newRole == "MEMBER", onClick = { newRole = "MEMBER" }, label = { Text("成员") })
                        FilterChip(selected = newRole == "ADMIN", onClick = { newRole = "ADMIN" }, label = { Text("管理员") })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    addUserSubmitted = true
                    if (errors.isNotEmpty()) return@TextButton
                    scope.launch {
                        dialogCall(setBusy, onError = { addUserError = it }, onSessionExpired) {
                            val created = repo.createUser(newUsername.trim(), newPassword, newDisplayName.trim(), newRole)
                            showMessage("已创建 ${created.displayName}")
                            showAddUser = false
                            reload++
                        }
                    }
                }) { Text("创建") }
            },
            dismissButton = { TextButton(onClick = { showAddUser = false }) { Text("取消") } },
        )
    }

    updateDialog?.let { newVersion ->
        AlertDialog(
            onDismissRequest = { updateDialog = null },
            title = { Text("发现新版本 v$newVersion") },
            text = { Text("将下载安装包并覆盖安装，现有数据不受影响。安装时如系统提示，请允许「安装未知应用」。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            val bytes = repo.downloadApk()
                            ApkInstaller.install(bytes)
                            showMessage("下载完成，请在系统弹窗中确认安装")
                        }
                    }
                }) { Text("下载并安装") }
            },
            dismissButton = { TextButton(onClick = { updateDialog = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun SettingsSection(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 6.dp),
    )
    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
}
