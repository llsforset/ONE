package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import com.lensen.one.ui.PasswordField
import com.lensen.one.ui.PlainNextKeyboard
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

    // 登录页不在 Scaffold 里，得自己铺主题背景：不铺的话深色模式下透出窗口的浅色底，状态栏的白字也看不见
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            // 整块内容竖向居中；键盘弹出时在剩余空间里居中（窗口不再被系统上移，得自己让位），小屏放不下可以滚。
            // 滚动容器里 Arrangement.Center 不起作用，所以要给内容一个「至少一屏高」的下限。
            // 这一屏的高度必须在滚动容器**外面**量：放在里面量到的是无限大，下限等于没设，内容就贴顶了
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // 这里量到的是扣掉导航栏和键盘之后的可见高度
                val viewportHeight = maxHeight
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(min = viewportHeight).padding(24.dp),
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
                                keyboardOptions = PlainNextKeyboard,
                            )
                            PasswordField(
                                value = password,
                                onValueChange = { password = it },
                                label = "密码",
                                modifier = Modifier.fillMaxWidth(),
                                onDone = { if (!busy && username.isNotBlank() && password.isNotBlank()) submit() },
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
                                "账号由管理员统一创建。忘记密码或需要开通，请联系管理员",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp),
                            )
                        }
                    }
                }
            }
            LoadingOverlay(busy)
        }
    }
}
