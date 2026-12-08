package com.lensen.one.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lensen.one.data.MemberBrief
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.RetentionView
import com.lensen.one.ui.FieldError
import com.lensen.one.ui.PasswordField
import com.lensen.one.ui.PlainNextKeyboard
import com.lensen.one.ui.SearchKeyboard
import com.lensen.one.ui.dialogCall
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch

/**
 * 「我 → 权限管理」里的三个页面，只有管理员看得到。
 * 各自进页面时才取自己要的数据；改角色、指派审核人、改保留期都要先确认：改角色后对方要重新登录，保留期关系到会不会删账。
 * 用户管理与审核分配列出全员，可按用户名 / 昵称搜索
 */

/** 用户管理：新增用户、搜索、升降管理员、按人开关简洁视图 */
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
) {
    var members by remember { mutableStateOf<List<MemberBrief>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }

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

    // 改简洁视图：同样先说清楚后果，等确认
    var viewTarget by remember { mutableStateOf<MemberBrief?>(null) }
    var viewError by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()

    LaunchedEffect(reload) {
        loadOr({ onLogout() }, showMessage, "users") { members = repo.members() }
    }

    /** 关键词为空时即全员 */
    val keyword = query.trim()
    val users = members.filter {
        it.username.contains(keyword, ignoreCase = true) || it.displayName.contains(keyword, ignoreCase = true)
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            item { FormHeader("用户管理", onClose) }
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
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
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("搜索成员（用户名 / 昵称）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = SearchKeyboard,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (users.isEmpty()) "没有匹配的成员" else "共 ${users.size} 人",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(users, key = { it.id }) { m ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${m.displayName}（${m.username}）", style = MaterialTheme.typography.bodyMedium)
                        // 第二行：身份在左，简洁视图的开关靠右（放在名字旁边会把名字挤得折行）
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (m.role == "ADMIN") "管理员" else "成员",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (m.role == "ADMIN") MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.weight(1f))
                            // 简洁视图按人开关：拨一下先说清楚后果，等确认
                            Text(
                                "简洁视图",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Switch(
                                checked = m.simpleView,
                                onCheckedChange = { viewError = null; viewTarget = m },
                                modifier = Modifier.semantics { contentDescription = "简洁视图" },
                            )
                        }
                    }
                    TextButton(onClick = { roleError = null; roleTarget = m }) {
                        Text(if (m.role == "ADMIN") "降为成员" else "升为管理员")
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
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

    // 改简洁视图：先说清楚后果
    viewTarget?.let { m ->
        val enable = !m.simpleView
        val self = m.id == me.id
        AlertDialog(
            onDismissRequest = { viewTarget = null },
            title = { Text(if (enable) "给 ${m.displayName} 开简洁视图？" else "给 ${m.displayName} 关简洁视图？") },
            text = {
                Column {
                    Text(
                        when {
                            // 自己给自己开：改完当前登录立刻失效，回到登录页
                            enable && self -> "开了之后你这边只剩聊天、待办和设置：记账、审核相关的都看不到，也不能再提交账单。改完后需要重新登录。"
                            enable -> "开了之后 TA 只能用聊天、待办和设置：记账、审核相关的都看不到，也不能再提交账单。TA 需要重新登录后才会生效。"
                            self -> "关掉之后记账、审核相关的功能恢复。改完后需要重新登录。"
                            else -> "关掉之后 TA 重新登录，记账、审核相关的功能就恢复了。"
                        },
                    )
                    // 比如「成员不存在」
                    FieldError(viewError)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        dialogCall(setBusy, onError = { viewError = it }, onSessionExpired) {
                            repo.setSimpleView(m.id, enable)
                            viewTarget = null
                            if (self) {
                                showMessage("简洁视图已变更，请重新登录")
                                onLogout()
                            } else {
                                showMessage(if (enable) "已开简洁视图，TA 需要重新登录" else "已关简洁视图，TA 需要重新登录")
                                reload++
                            }
                        }
                    }
                }) {
                    Text(if (enable) "开启" else "关闭", color = MaterialTheme.colorScheme.primary)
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
        loadOr({ onLogout() }, showMessage, "assignments") {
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
                        label = { Text("搜索成员") },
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

/** 账目保留期：超过保留期、而且结算和还款都完成的账单会被自动清理 */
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
        loadOr({ onLogout() }, showMessage, "retention") { retention = repo.retention() }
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
            SettingHint("超过保留期的账单会被自动清理。结算和还款都完成的账单才会被清理，只要有一个没完成就不受影响。")
        }
    }

    // 会删账的开关（只删结算和还款都完成的旧账），改之前确认，并说明会影响几笔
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
}
