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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lensen.one.data.MemberBrief
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.RetentionView
import com.lensen.one.ui.AdminName
import com.lensen.one.ui.BiometricUnlock
import com.lensen.one.ui.FieldError
import com.lensen.one.ui.OnePalette
import com.lensen.one.ui.PasswordField
import com.lensen.one.ui.PlainNextKeyboard
import com.lensen.one.ui.SearchKeyboard
import com.lensen.one.ui.dialogCall
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch

/**
 * 「我 → 权限管理」里的几个页面，只有管理员看得到。
 * 各自进页面时才取自己要的数据；改角色、指派审核人、改保留期都要先确认：改角色后对方要重新登录，保留期关系到会不会删账。
 * 用户管理与审核分配列出全员，可按用户名 / 昵称搜索（用户管理还能按用户 ID 搜）
 */

/**
 * 用户管理：一行一个人——头像、昵称（带名称备注，右边跟着用户 ID，点一下复制）、用户名 · 身份；管理员那一行右边写「全视图」，成员那一行的右边是「是否开启账目视图」开关
 * （新账号默认是报销视图，打开之后 TA 才能用账单相关的功能；管理员两种视图都有，不用设）。
 * 升降管理员、备注名称、删除收在每行末尾的「⋮」里，行上只留最常用的那一个开关
 */
@Composable
fun UsersScreen(
    repo: OneRepository,
    /** 当前登录的人：自己改自己的角色时，改完当前登录就失效 */
    me: MemberInfo,
    onClose: () -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onLogout: () -> Unit,
    /** 本机开了指纹解锁才能删用户 */
    canUseFingerprint: Boolean = false,
) {
    var members by remember { mutableStateOf<List<MemberBrief>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    /** 「⋮」菜单开在哪一行上（一次只开一行） */
    var menuFor by remember { mutableStateOf<Long?>(null) }

    // 新增用户
    var showAddUser by remember { mutableStateOf(false) }
    var newUsername by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var newDisplayName by remember { mutableStateOf("") }
    var newRole by remember { mutableStateOf("MEMBER") }
    var addUserSubmitted by remember { mutableStateOf(false) }
    // 弹窗里服务端拒绝的原因（比如「用户名已存在」）：弹窗盖住了底部提示条，只能显示在弹窗里
    var addUserError by remember { mutableStateOf<String?>(null) }

    // 改角色：先说清楚后果，等确认
    var roleTarget by remember { mutableStateOf<MemberBrief?>(null) }
    var roleError by remember { mutableStateOf<String?>(null) }

    // 改视图：同样先说清楚后果，等确认
    var viewTarget by remember { mutableStateOf<MemberBrief?>(null) }
    var viewError by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<MemberBrief?>(null) }
    var realNameTarget by remember { mutableStateOf<MemberBrief?>(null) }
    var realNameText by remember { mutableStateOf("") }
    var bioTrigger by remember { mutableStateOf<Int?>(null) }
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }

    val scope = rememberCoroutineScope()

    BiometricUnlock(
        trigger = bioTrigger,
        title = "确认删除用户",
        onSuccess = {
            val id = pendingDeleteId
            bioTrigger = null
            pendingDeleteId = null
            if (id == null) return@BiometricUnlock
            scope.launch {
                safeCall(setBusy, showMessage, onSessionExpired) {
                    repo.deleteMember(id)
                    reload++
                    showMessage("已删除")
                }
            }
        },
        onFail = {
            bioTrigger = null
            pendingDeleteId = null
            showMessage(it)
        },
    )

    LaunchedEffect(reload) {
        loadOr(onSessionExpired, showMessage, "users") { members = repo.members() }
    }

    /** 关键词为空时即全员；用户名、昵称、用户 ID 都能搜 */
    val keyword = query.trim()
    val users = members.filter {
        it.username.contains(keyword, ignoreCase = true) || it.displayName.contains(keyword, ignoreCase = true) ||
            it.chatId?.contains(keyword, ignoreCase = true) == true
    }

    val clipboard = LocalClipboardManager.current
    fun copyId(id: String) {
        clipboard.setText(AnnotatedString(id))
        showMessage("用户 ID 已复制")
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            item { FormHeader("用户管理", onClose) }
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text("搜索用户名 / 昵称 / ID", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            keyboardOptions = SearchKeyboard,
                        )
                        FilledTonalButton(onClick = {
                            newUsername = ""; newPassword = ""; newDisplayName = ""; newRole = "MEMBER"
                            addUserSubmitted = false
                            addUserError = null
                            showAddUser = true
                        }) {
                            Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("新增用户", maxLines = 1, softWrap = false)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (users.isEmpty()) "没有匹配的用户" else "共 ${users.size} 人",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                }
            }
            item {
                // 一张卡片，一个人一行（和「我」页的卡片一个样子）
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = OnePalette.colors.settingCard,
                    modifier = Modifier.padding(horizontal = 16.dp),
                ) {
                    Column {
                        users.forEachIndexed { index, m ->
                            if (index > 0) HorizontalDivider(Modifier.padding(start = 68.dp))
                            UserRow(
                                m = m,
                                self = m.id == me.id,
                                menuOpen = menuFor == m.id,
                                onMenu = { open -> menuFor = if (open) m.id else null },
                                onViewChange = { viewError = null; viewTarget = m },
                                onRole = { roleError = null; roleTarget = m },
                                onRealName = {
                                    realNameTarget = m
                                    realNameText = m.realName.orEmpty()
                                },
                                onDelete = { deleteTarget = m },
                                onCopyId = ::copyId,
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    deleteTarget?.let { m ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除 ${m.displayName}？") },
            text = {
                Text(
                    if (canUseFingerprint) "删除后这个账号不能再登录。接下来要用指纹确认。"
                    else "还没开启指纹解锁，不能删除用户。请先在「我 → 应用锁」里打开指纹。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    if (!canUseFingerprint) {
                        showMessage("还没开启指纹解锁，不能删除用户")
                    } else {
                        pendingDeleteId = m.id
                        bioTrigger = (bioTrigger ?: 0) + 1
                    }
                }) { Text(if (canUseFingerprint) "指纹确认" else "知道了") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } },
        )
    }

    realNameTarget?.let { m ->
        AlertDialog(
            onDismissRequest = { realNameTarget = null },
            title = { Text("备注名称 · ${m.displayName}") },
            text = {
                OutlinedTextField(
                    value = realNameText,
                    onValueChange = { realNameText = it.take(64) },
                    label = { Text("名称（比如真名），留空则清除", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val id = m.id
                    val name = realNameText
                    realNameTarget = null
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            repo.setRealName(id, name)
                            reload++
                            showMessage(if (name.isBlank()) "已清除名称" else "已备注名称")
                        }
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { realNameTarget = null }) { Text("取消") } },
        )
    }

    // 改角色：先说清楚后果
    roleTarget?.let { m ->
        val promote = m.role != "ADMIN"
        val self = m.id == me.id
        AlertDialog(
            onDismissRequest = { roleTarget = null },
            title = { Text(if (promote) "把 ${m.displayName} 升为管理员？" else "把 ${m.displayName} 降为成员？") },
            text = {
                Column {
                    Text(
                        when {
                            // 自己降自己：改完当前登录立刻失效，回到登录页
                            self && !promote -> "降为成员后你看不到审核和管理功能，名下的账目不受影响。改完后需要重新登录。"
                            self -> "升为管理员后你能审核账单、看到全租户的账目、管理用户和保留期。改完后需要重新登录。"
                            promote -> "升为管理员后，TA 能审核账单、看到全租户的账目、管理用户和保留期。TA 需要重新登录后才会看到这些功能。"
                            else -> "降为成员后，TA 看不到审核和管理功能，名下的账目不受影响。TA 需要重新登录后才会生效。"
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

    // 改视图：先说清楚后果。行上的开关叫「是否开启账目视图」（接口字段 simpleView 的意思正好反过来）
    viewTarget?.let { m ->
        val open = m.simpleView
        AlertDialog(
            onDismissRequest = { viewTarget = null },
            title = { Text(if (open) "给 ${m.displayName} 打开账目视图？" else "给 ${m.displayName} 关掉账目视图？") },
            text = {
                Column {
                    Text(
                        if (open) {
                            "打开后 TA 可以在账目视图和报销视图之间切换：账目视图里能提交账单、看到和自己相关的账目，" +
                                "全部账目只有管理员看得到。TA 的 App 正开着的话马上就换过去，不用重新登录。"
                        } else {
                            "关掉后 TA 只有报销视图：日历上只有报销，不能提交账单，也看不到账目。" +
                                "TA 的 App 正开着的话马上就换过去，不用重新登录。"
                        },
                    )
                    // 比如「管理员两种视图都有，不用设置」
                    FieldError(viewError)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        dialogCall(setBusy, onError = { viewError = it }, onSessionExpired) {
                            repo.setBillView(m.id, open)
                            viewTarget = null
                            showMessage(if (open) "已打开账目视图" else "已关掉账目视图")
                            reload++
                        }
                    }
                }) {
                    Text(if (open) "打开" else "关掉", color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = { TextButton(onClick = { viewTarget = null }) { Text("取消") } },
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
                Column(Modifier.verticalScroll(rememberScrollState())) {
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
                        label = { Text("用户名", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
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
                        label = { Text("昵称", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        isError = addUserSubmitted && nameError != null,
                        supportingText = { if (addUserSubmitted && nameError != null) Text(nameError) },
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = newRole == "MEMBER", onClick = { newRole = "MEMBER" }, label = { Text("成员") })
                        FilterChip(selected = newRole == "ADMIN", onClick = { newRole = "ADMIN" }, label = { Text("管理员") })
                    }
                    Spacer(Modifier.height(4.dp))
                    // 新账号默认是报销视图；要用账单相关功能的，创建之后在列表里给 TA 打开「账目视图」
                    SettingHint("新用户默认是报销视图（只能提报销）。要用账单相关功能的，创建后在列表里给 TA 打开「账目视图」")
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
}

/** 用户管理里的一行：头像 · 昵称（带名称备注，右边跟着用户 ID，点一下复制）· 用户名与身份 ｜ 视图开关 · 「⋮」 */
@Composable
private fun UserRow(
    m: MemberBrief,
    self: Boolean,
    menuOpen: Boolean,
    onMenu: (Boolean) -> Unit,
    onViewChange: () -> Unit,
    onRole: () -> Unit,
    onRealName: () -> Unit,
    onDelete: () -> Unit,
    onCopyId: (String) -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                m.displayName.take(1),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // 名字太长时名字自己省略，把位置让给右边的 ID
                AdminName(
                    m.displayName,
                    m.realName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // 用户 ID 跟在名字右边，点一下就复制（服务端没带回 ID 的老版本没有它）
                m.chatId?.let { id ->
                    Text(
                        id,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        letterSpacing = 1.sp,
                        modifier = Modifier.clickable { onCopyId(id) },
                    )
                }
            }
            Text(
                listOf(m.username, if (m.role == "ADMIN") "管理员" else "成员", if (self) "我" else null)
                    .filterNotNull().joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        // 视图：管理员两种都有，不用设；成员默认是报销视图，开关 = 账目视图有没有打开。拨一下先说清楚后果，等确认
        if (m.role == "ADMIN") {
            Text("全视图", style = MaterialTheme.typography.labelSmall, color = muted)
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("是否开启账目视图", style = MaterialTheme.typography.labelSmall, color = muted)
                Switch(
                    checked = !m.simpleView,
                    onCheckedChange = { onViewChange() },
                    modifier = Modifier.semantics { contentDescription = "是否开启账目视图" },
                )
            }
        }
        Box {
            IconButton(onClick = { onMenu(true) }) {
                Icon(Icons.Outlined.MoreVert, contentDescription = "更多操作")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { onMenu(false) }) {
                DropdownMenuItem(
                    text = { Text(if (m.role == "ADMIN") "降为成员" else "升为管理员") },
                    leadingIcon = { Icon(Icons.Outlined.SwapHoriz, contentDescription = null) },
                    onClick = {
                        onMenu(false)
                        onRole()
                    },
                )
                DropdownMenuItem(
                    text = { Text(if (m.realName.isNullOrBlank()) "备注名称" else "改名称") },
                    leadingIcon = { Icon(Icons.Outlined.Badge, contentDescription = null) },
                    onClick = {
                        onMenu(false)
                        onRealName()
                    },
                )
                if (!self) {
                    DropdownMenuItem(
                        text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        },
                        onClick = {
                            onMenu(false)
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

/** 审核分配：给每个成员指派一位管理员审核 TA 的账单；不指派则所有管理员都能审 */
@Composable
fun AssignmentsScreen(
    repo: OneRepository,
    onClose: () -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onLogout: () -> Unit,
) {
    var members by remember { mutableStateOf<List<MemberBrief>>(emptyList()) }
    var assignments by remember { mutableStateOf<Map<Long, Long>>(emptyMap()) }
    var query by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }

    var assignTarget by remember { mutableStateOf<MemberBrief?>(null) }
    var assignPick by remember { mutableStateOf<Long?>(null) }
    var assignError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(reload) {
        loadOr(onSessionExpired, showMessage, "assignments") {
            members = repo.members()
            assignments = repo.assignments().filter { it.adminId != null }.associate { it.memberId to it.adminId!! }
        }
    }

    val keyword = query.trim()
    val admins = members.filter { it.role == "ADMIN" }
    val rows = members.filter { it.role == "MEMBER" }.filter {
        it.username.contains(keyword, ignoreCase = true) || it.displayName.contains(keyword, ignoreCase = true)
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            item { FormHeader("审核分配", onClose) }
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    SettingHint("指派后，成员新提交的账单只由这位管理员审核；不指派则所有管理员都能审。点一行修改。")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("搜索成员", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = SearchKeyboard,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (rows.isEmpty()) {
                        SettingHint("没有匹配的成员")
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
            items(rows, key = { it.id }) { m ->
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
                        .padding(horizontal = 16.dp, vertical = 10.dp),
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
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    // 从管理员里选一个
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
}

/** 账目保留期：除了未结清和待审核的未完成态，超过保留期的已完结记录（已结清账单、已结清报销单、已驳回记录）会被自动清理 */
@Composable
fun RetentionScreen(
    repo: OneRepository,
    onClose: () -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onLogout: () -> Unit,
) {
    var retention by remember { mutableStateOf<RetentionView?>(null) }
    // 等确认的那一档
    var retentionTarget by remember { mutableStateOf<Int?>(null) }
    var retentionAffected by remember { mutableIntStateOf(0) }
    var retentionError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        loadOr(onSessionExpired, showMessage, "retention") { retention = repo.retention() }
    }

    SettingPage("账目保留期", onClose) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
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
            Spacer(Modifier.height(10.dp))
            SettingHint("超过保留期且已完结的记录会被自动清理（已结算且已还款的账单、已结算的报销单、已驳回的记录）。未结清或待审核的记录不会被清理。")
        }
    }

    // 会删记录的开关（只删超期已完结记录），锁屏期间不挂载，避免异步返回的弹窗叠在锁屏 Dialog 之上
    val isLocked by com.lensen.one.ui.LockEvents.locked.collectAsState()
    if (!isLocked) retentionTarget?.let { months ->
        val current = retention?.months ?: months
        val shrinking = current > months
        AlertDialog(
            onDismissRequest = { retentionTarget = null },
            title = { Text("保留期改为 $months 个月？") },
            text = {
                Column {
                    Text(
                        when {
                            !shrinking -> "保留期变长，不会额外清理记录。以后超过 $months 个月且已完结的记录（已结清账单、已结清报销单、已驳回记录）会被自动清理。"
                            retentionAffected > 0 -> "按现在的数据，超过 $months 个月且已完结的记录有 ${retentionAffected} 笔，确认后会在自动清理时删除，无法恢复。未结清或待审核的记录不会被清理。"
                            else -> "按现在的数据，目前没有超过 $months 个月且已完结的记录，不会有记录被清理。未结清或待审核的记录不会被清理。"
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
}
