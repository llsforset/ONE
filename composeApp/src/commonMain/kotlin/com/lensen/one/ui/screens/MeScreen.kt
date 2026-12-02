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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lensen.one.data.ApkInstaller
import com.lensen.one.data.AppMeta
import com.lensen.one.data.MemberBrief
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.ui.EmptyHint
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch

/** 我：个人信息（含聊天 ID）、编辑资料、修改密码、设置入口、退出登录 */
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

    Column(Modifier.fillMaxSize()) {
        // 头部：线条头像 + 昵称 + 用户名 + 聊天 ID
        Row(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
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
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(member.displayName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(member.username, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                member.chatId?.let {
                    Text(
                        "ID：$it",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
        AlertDialog(
            onDismissRequest = { editName = false },
            title = { Text("编辑资料") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("昵称") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            if (newName.isBlank()) throw IllegalStateException("昵称不能为空")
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
        AlertDialog(
            onDismissRequest = { editPass = false },
            title = { Text("修改密码") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = oldPass,
                        onValueChange = { oldPass = it },
                        label = { Text("原密码") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = newPass,
                        onValueChange = { newPass = it },
                        label = { Text("新密码（8-64 位）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            if (newPass.length < 8) throw IllegalStateException("新密码至少 8 位")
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
 * 设置页：管理员可见 用户管理 / 审核分配 / 人物管理 / 保留期 / 版本更新。
 * 用户管理与审核分配默认不展示全员，通过搜索或「查看全员」查看。
 */
@Composable
fun SettingsScreen(
    repo: OneRepository,
    member: MemberInfo,
    darkMode: Boolean,
    onClose: () -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onLogout: () -> Unit,
    onChanged: () -> Unit,
    onThemeChanged: (Boolean) -> Unit = {},
) {
    val isAdmin = member.role == "ADMIN"
    var members by remember { mutableStateOf<List<MemberBrief>>(emptyList()) }
    var assignments by remember { mutableStateOf<Map<Long, Long>>(emptyMap()) }
    var persons by remember { mutableStateOf<List<com.lensen.one.data.PresetView>>(emptyList()) }
    var retention by remember { mutableIntStateOf(3) }
    var showAddUser by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    // 搜索制：默认不展示全员
    var userQuery by remember { mutableStateOf("") }
    var showAllUsers by remember { mutableStateOf(false) }
    var assignQuery by remember { mutableStateOf("") }
    var showAllAssign by remember { mutableStateOf(false) }

    var newUsername by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var newDisplayName by remember { mutableStateOf("") }
    var newRole by remember { mutableStateOf("MEMBER") }

    var newPersonName by remember { mutableStateOf("") }
    var newPersonShared by remember { mutableStateOf(true) }
    var selectedMemberIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    var checkingUpdate by remember { mutableStateOf(false) }
    var updateDialog by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(reload) {
        if (!isAdmin) return@LaunchedEffect
        loadOr({ onLogout() }, showMessage, "settings") {
            members = repo.members()
            assignments = repo.assignments().filter { it.adminId != null }.associate { it.memberId to it.adminId!! }
            persons = repo.persons()
            retention = repo.retentionMonths()
        }
    }

    fun filtered(query: String, showAll: Boolean): List<MemberBrief> {
        if (!showAll && query.isBlank()) return emptyList()
        return members.filter {
            it.username.contains(query.trim(), ignoreCase = true) ||
                it.displayName.contains(query.trim(), ignoreCase = true)
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onClose) { Text("✕") }
                    Text("设置", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
            }

        item { SettingsSection("通用") }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("深色模式", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = darkMode, onCheckedChange = { onThemeChanged(it) })
            }
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        }

        if (isAdmin) {
            item { SettingsSection("用户管理（新增 / 角色调整）") }
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Button(onClick = { showAddUser = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("新增用户（可设为管理员）")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = userQuery,
                        onValueChange = { userQuery = it },
                        label = { Text("搜索成员（用户名 / 昵称）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = showAllUsers, onClick = { showAllUsers = !showAllUsers }, label = { Text("查看全员") })
                        val hits = filtered(userQuery, showAllUsers)
                        Text(
                            "共 ${hits.size} 人",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.CenterVertically),
                        )
                    }
                    val hits = filtered(userQuery, showAllUsers)
                    if (hits.isEmpty()) {
                        Text(
                            "输入关键词搜索，或点击「查看全员」",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                    hits.forEach { m ->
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
                            TextButton(onClick = {
                                scope.launch {
                                    safeCall(setBusy, showMessage, onSessionExpired) {
                                        repo.changeRole(m.id, if (m.role == "ADMIN") "MEMBER" else "ADMIN")
                                        showMessage("角色已调整")
                                        reload++
                                    }
                                }
                            }) {
                                Text(if (m.role == "ADMIN") "降为成员" else "升为管理员")
                            }
                        }
                    }
                }
            }

            item { SettingsSection("审核分配（该成员的提交由谁审核）") }
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    OutlinedTextField(
                        value = assignQuery,
                        onValueChange = { assignQuery = it },
                        label = { Text("搜索成员") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = showAllAssign, onClick = { showAllAssign = !showAllAssign }, label = { Text("查看全员") })
                    }
                    val assignable = members.filter { it.role == "MEMBER" }
                        .filter {
                            (assignQuery.isBlank() && showAllAssign) ||
                                it.username.contains(assignQuery.trim(), ignoreCase = true) ||
                                it.displayName.contains(assignQuery.trim(), ignoreCase = true)
                        }
                    if (assignable.isEmpty()) {
                        Text(
                            "输入关键词搜索成员，或点击「查看全员」",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                    assignable.forEach { m ->
                        val adminId = assignments[m.id]
                        val adminName = members.firstOrNull { it.id == adminId }?.displayName
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(m.displayName, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                val admins = members.filter { it.role == "ADMIN" }
                                val next = when (adminId) {
                                    null -> admins.firstOrNull()?.id
                                    else -> {
                                        val idx = admins.indexOfFirst { it.id == adminId }
                                        admins.getOrNull(idx + 1)?.id
                                    }
                                }
                                scope.launch {
                                    safeCall(setBusy, showMessage, onSessionExpired) {
                                        repo.assignReviewer(m.id, next)
                                        showMessage(if (next == null) "已取消指派（所有管理员可审）" else "已指派")
                                        reload++
                                    }
                                }
                            }) {
                                Text(adminName ?: "未指派")
                            }
                        }
                    }
                }
            }

            item { SettingsSection("人物预设（下拉数据源与可见性）") }
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    OutlinedTextField(
                        value = newPersonName,
                        onValueChange = { newPersonName = it },
                        label = { Text("新增人物姓名") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = newPersonShared, onCheckedChange = { newPersonShared = it })
                        Text(
                            if (newPersonShared) "全租户共享" else "仅指定成员可见",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (!newPersonShared) {
                        members.forEach { m ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = m.id in selectedMemberIds,
                                    onCheckedChange = { checked ->
                                        selectedMemberIds = if (checked) selectedMemberIds + m.id
                                        else selectedMemberIds - m.id
                                    },
                                )
                                Text(m.displayName)
                            }
                        }
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                safeCall(setBusy, showMessage, onSessionExpired) {
                                    if (newPersonName.isBlank()) throw IllegalStateException("请输入姓名")
                                    repo.addPerson(newPersonName.trim(), newPersonShared, selectedMemberIds.toList())
                                    newPersonName = ""
                                    selectedMemberIds = emptySet()
                                    newPersonShared = true
                                    showMessage("人物已添加")
                                    reload++
                                }
                            }
                        },
                        enabled = newPersonName.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("添加人物") }
                    Spacer(Modifier.height(8.dp))
                    persons.forEach { p ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                scope.launch {
                                    safeCall(setBusy, showMessage, onSessionExpired) {
                                        repo.deletePerson(p.id)
                                        showMessage("已删除")
                                        reload++
                                    }
                                }
                            }) { Text("删除") }
                        }
                    }
                }
            }

            item { SettingsSection("账目保留期（待办不受影响）") }
            item {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 3, 6, 12).forEach { months ->
                        FilterChip(
                            selected = retention == months,
                            onClick = {
                                scope.launch {
                                    safeCall(setBusy, showMessage, onSessionExpired) {
                                        repo.setRetentionMonths(months)
                                        retention = months
                                        showMessage("保留期已设为 $months 个月")
                                    }
                                }
                            },
                            label = { Text("$months 个月") },
                        )
                    }
                }
            }
        }

        item { SettingsSection("版本更新（下载覆盖安装，数据不变）") }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("当前版本 v${AppMeta.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = {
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

    if (showAddUser) {
        AlertDialog(
            onDismissRequest = { showAddUser = false },
            title = { Text("新增用户") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newUsername, onValueChange = { newUsername = it },
                        label = { Text("用户名") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = newPassword, onValueChange = { newPassword = it },
                        label = { Text("初始密码（8 位以上）") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = newDisplayName, onValueChange = { newDisplayName = it },
                        label = { Text("昵称") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = newRole == "MEMBER", onClick = { newRole = "MEMBER" }, label = { Text("成员") })
                        FilterChip(selected = newRole == "ADMIN", onClick = { newRole = "ADMIN" }, label = { Text("管理员") })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            if (newUsername.isBlank() || newPassword.length < 8 || newDisplayName.isBlank())
                                throw IllegalStateException("请完整填写：用户名 / 至少 8 位密码 / 昵称")
                            val created = repo.createUser(newUsername.trim(), newPassword, newDisplayName.trim(), newRole)
                            showMessage("已创建 ${created.displayName}")
                            showAddUser = false
                            newUsername = ""; newPassword = ""; newDisplayName = ""; newRole = "MEMBER"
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
