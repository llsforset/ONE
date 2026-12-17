package com.lensen.one.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.SavedAccount
import com.lensen.one.ui.LoadingOverlay
import com.lensen.one.ui.OnePalette
import com.lensen.one.ui.PasswordField
import com.lensen.one.ui.PlainNextKeyboard
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch

/**
 * 登录：账号由管理员统一创建；登录一次长期有效。
 * 这台设备上登录过的别的账号列在最上面（多账号），点一个直接切过去，不用再输密码——
 * 只有主动「退出登录」才会把它从这里去掉。
 * adding = 从设置里「添加账号」进来的：当前账号照常用着，这里再登录一个新的；左上角可以取消
 */
@Composable
fun LoginScreen(
    repo: OneRepository,
    /** 可以直接切过去的账号（最近用的在前，不含当前的） */
    accounts: List<SavedAccount>,
    onLoggedIn: (MemberInfo) -> Unit,
    onSwitch: (SavedAccount) -> Unit,
    /** 顶上的一句提示（比如刚才那个账号的登录过期了） */
    notice: String? = null,
    /** 用户名先填好是谁（登录过期后重新登录，只要再输密码） */
    prefillUsername: String? = null,
    adding: Boolean = false,
    /** 取消（只有添加账号时有）：回到当前账号 */
    onCancel: (() -> Unit)? = null,
) {
    var username by remember { mutableStateOf(prefillUsername.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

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
                            if (adding) "添加账号" else "ALL IN ONE",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp, bottom = 24.dp),
                        )

                        Column(modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            // 登录过的账号：点一个直接切过去
                            if (accounts.isNotEmpty()) {
                                Text(
                                    "登录过的账号",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                accounts.forEach { account ->
                                    SavedAccountRow(
                                        account = account,
                                        onClick = {
                                            error = null
                                            onSwitch(account)
                                        },
                                    )
                                }
                                Spacer(Modifier.height(12.dp))
                            }
                            notice?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 2.dp),
                                )
                            }
                            if (accounts.isNotEmpty()) {
                                Text(
                                    "登录别的账号",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            OutlinedTextField(
                                value = username,
                                onValueChange = { username = it },
                                label = { Text("用户名", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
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
                                Text(if (adding) "登录并添加" else "登录")
                            }
                            Text(
                                "账号由管理员统一创建。忘记密码或需要开通，请联系管理员",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
            // 返回按钮放在滚动容器之后，避免被全屏 BoxWithConstraints 挡住点击事件
            if (onCancel != null) {
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.align(Alignment.TopStart).statusBarsPadding(),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                }
            }
            LoadingOverlay(busy)
        }
    }
}

/** 登录过的一个账号：头像圈里是名字的第一个字，右边昵称和「用户名 · 团队」。点一下切过去；右边默认是箭头，可以换成别的（比如「当前账号」） */
@Composable
internal fun SavedAccountRow(
    account: SavedAccount,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = OnePalette.colors.settingCard,
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    account.title.take(1),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    account.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull("@${account.username}", account.member?.tenantName).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(4.dp))
            trailing?.invoke() ?: Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = "切换到这个账号",
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
