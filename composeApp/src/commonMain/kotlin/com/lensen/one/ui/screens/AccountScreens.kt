package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lensen.one.data.OneRepository
import com.lensen.one.data.ProtectedIdView
import com.lensen.one.data.TokenStore
import com.lensen.one.ui.PlainNextKeyboard
import com.lensen.one.ui.dialogCall
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch

/**
 * 切换账号（多账号）：这台设备上登录过的账号都在这儿，点一个直接切过去，不用重新输密码。
 * 只有主动「退出登录」才会把账号从这里去掉。最下面是「添加账号」：不退出当前的，再登录一个
 */
@Composable
fun AccountsScreen(
    store: TokenStore,
    /** 现在用的是哪个账号（[com.lensen.one.data.SavedAccount.key]） */
    currentKey: String,
    onSwitch: (String) -> Unit,
    onAdd: () -> Unit,
    onClose: () -> Unit,
) {
    SettingPage("切换账号", onClose) {
        SettingHint(
            "这台设备上登录过的账号。点一个直接切过去，不用重新输密码；只有点了「退出登录」的账号才会从这里去掉。",
            Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
        )
        store.accounts().forEach { account ->
            val current = account.key == currentKey
            SavedAccountRow(
                account = account,
                trailing = if (current) ({ CurrentTag() }) else null,
                onClick = if (current) ({}) else ({ onSwitch(account.key) }),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        Button(
            onClick = onAdd,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text("添加账号")
        }
    }
}

@Composable
private fun CurrentTag() {
    Text("当前账号", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
}

/**
 * 「用户 ID 保护名单」——只有管理员有这个页面，普通用户在界面上完全看不到它。
 * 名单里的用户只能被名单里的其他用户主动发起会话；名单外的人来添加时，
 * 服务端的回答和「这个用户 ID 不存在」一模一样（已经建立的会话不受影响）
 */
@Composable
fun IdProtectionScreen(
    repo: OneRepository,
    onClose: () -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    /** null = 还没取回来 */
    var list by remember { mutableStateOf<List<ProtectedIdView>?>(null) }
    var input by remember { mutableStateOf("") }
    /** 添不进去的原因（格式不对、这个用户 ID 不存在…）：写在输入框下面，不用关什么弹窗也看得见 */
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        loadOr(onSessionExpired, showMessage, "id-protection") { list = repo.protectedIds() }
    }

    fun add() {
        val id = input.trim().uppercase()
        error = when {
            !Regex("^[A-Z0-9]{3,8}$").matches(id) -> "用户 ID 是 3 到 8 位字母或数字"
            list?.any { it.chatId == id } == true -> "这个用户 ID 已经在名单里"
            else -> null
        }
        if (error != null) return
        scope.launch {
            dialogCall(setBusy, onError = { error = it }, onSessionExpired) {
                repo.protectId(id)
                list = repo.protectedIds()
                input = ""
            }
        }
    }

    fun remove(item: ProtectedIdView) {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                repo.unprotectId(item.chatId)
                list = repo.protectedIds()
            }
        }
    }

    SettingPage("用户 ID 保护名单", onClose) {
        SettingsSection("名单")
        SettingHint(
            "名单里的用户，只能被名单里的其他用户主动发起会话。名单外的人来添加时，看到的和「该用户 ID 不存在」一模一样；" +
                "已经建立的会话不受影响。普通用户看不到这个功能。",
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        val items = list
        when {
            items == null -> SettingHint("加载中…", Modifier.padding(16.dp))
            items.isEmpty() -> SettingHint("名单里还没有人", Modifier.padding(16.dp))
            else -> items.forEach { item ->
                SettingLine(title = "${item.chatId} · ${item.displayName}", text = "@${item.username}") {
                    TextButton(onClick = { remove(item) }) { Text("移出") }
                }
            }
        }
        SettingsSection("添加")
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.uppercase().take(8); error = null },
                label = { Text("用户 ID", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                isError = error != null,
                singleLine = true,
                keyboardOptions = PlainNextKeyboard.copy(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                modifier = Modifier.weight(1f),
            )
            Button(onClick = { add() }, enabled = input.isNotBlank()) { Text("添加", maxLines = 1, softWrap = false) }
        }
        error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 16.dp, top = 4.dp),
            )
        }
    }
}
