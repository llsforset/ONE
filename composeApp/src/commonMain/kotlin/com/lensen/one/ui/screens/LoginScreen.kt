package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.TokenStore
import com.lensen.one.ui.LoadingOverlay
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch

/** 登录：账号由管理员统一创建；登录一次长期有效 */
@Composable
fun LoginScreen(repo: OneRepository, tokenStore: TokenStore, onLoggedIn: (MemberInfo) -> Unit) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // 自动登录：本地有会话直接进入（微信式长期在线）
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
                onLoggedIn(repo.login(username.trim(), password))
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("ONE", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Text(
                "ALL IN ONE",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 32.dp),
            )

            Column(modifier = Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = { submit() },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    enabled = !busy && username.isNotBlank() && password.isNotBlank(),
                ) {
                    Text("登录")
                }
                Text(
                    "账号由管理员统一创建，如需开通请联系管理员",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp),
                )
            }
        }
        LoadingOverlay(busy)
    }
}
