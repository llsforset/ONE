package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lensen.one.data.DEFAULT_BASE_URL
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.TokenStore
import com.lensen.one.ui.LoadingOverlay
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(repo: OneRepository, tokenStore: TokenStore, onLoggedIn: (MemberInfo) -> Unit) {
    var isRegister by remember { mutableStateOf(false) }
    var serverUrl by remember { mutableStateOf(DEFAULT_BASE_URL) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var joinMode by remember { mutableStateOf(false) }
    var tenantName by remember { mutableStateOf("") }
    var joinCode by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // 自动登录：本地有会话则直接尝试 me()
    LaunchedEffect(Unit) {
        val stored = tokenStore.read() ?: return@LaunchedEffect
        busy = true
        try {
            repo.setBaseUrl(stored.baseUrl)
            onLoggedIn(repo.me())
        } catch (_: Exception) {
        } finally {
            busy = false
        }
    }

    fun submit() {
        error = null
        scope.launch {
            safeCall(
                setBusy = { busy = it },
                showMessage = { error = it },
                onSessionExpired = { error = "登录已过期，请重新登录" },
            ) {
                val member = if (isRegister) {
                    repo.register(
                        baseUrl = serverUrl,
                        username = username.trim(),
                        password = password,
                        displayName = displayName.trim().ifBlank { username.trim() },
                        mode = if (joinMode) "JOIN" else "CREATE",
                        joinCode = joinCode.takeIf { joinMode },
                        tenantName = tenantName.takeIf { !joinMode },
                    )
                } else {
                    repo.login(serverUrl, username.trim(), password)
                }
                onLoggedIn(member)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("ONE 记账", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Text(
                "人物 × 渠道 × 金额，一笔一清",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 24.dp),
            )

            Column(modifier = Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text("服务地址") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("用户名") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                if (isRegister) {
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it },
                        label = { Text("你的昵称") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !joinMode,
                            onClick = { joinMode = false },
                            label = { Text("创建新租户") },
                        )
                        FilterChip(
                            selected = joinMode,
                            onClick = { joinMode = true },
                            label = { Text("加入现有租户") },
                        )
                    }
                    if (joinMode) {
                        OutlinedTextField(
                            value = joinCode,
                            onValueChange = { joinCode = it },
                            label = { Text("加入码（向管理员索取）") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                    } else {
                        OutlinedTextField(
                            value = tenantName,
                            onValueChange = { tenantName = it },
                            label = { Text("租户名称（如：家里 / 门店）") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                    }
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = { submit() },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    enabled = !busy && username.isNotBlank() && password.isNotBlank(),
                ) {
                    Text(if (isRegister) "注册" else "登录")
                }
                TextButton(
                    onClick = { isRegister = !isRegister; error = null },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(if (isRegister) "已有账号？去登录" else "没有账号？去注册")
                }
            }
        }
        LoadingOverlay(busy)
    }
}
