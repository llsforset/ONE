package com.lensen.one

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.unit.dp
import com.lensen.one.data.ApiClient
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.TokenStore
import com.lensen.one.ui.LoadingOverlay
import com.lensen.one.ui.OneTheme
import com.lensen.one.ui.screens.AddRecordScreen
import com.lensen.one.ui.screens.AdminScreen
import com.lensen.one.ui.screens.CalendarScreen
import com.lensen.one.ui.screens.ListsScreen
import com.lensen.one.ui.screens.LoginScreen
import kotlinx.coroutines.launch

@Composable
fun App() {
    OneTheme {
        val tokenStore = remember { TokenStore() }
        val repo = remember { OneRepository(ApiClient(tokenStore)) }
        var member by remember { mutableStateOf<MemberInfo?>(null) }
        var booting by remember { mutableStateOf(true) }

        LaunchedEffect(Unit) {
            val stored = tokenStore.read()
            if (stored == null) {
                booting = false
                return@LaunchedEffect
            }
            try {
                repo.setBaseUrl(stored.baseUrl)
                member = repo.me()
            } catch (_: Exception) {
                // 会话失效 → 停在登录页
            } finally {
                booting = false
            }
        }

        when {
            booting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            member == null -> LoginScreen(repo, tokenStore, onLoggedIn = { member = it })
            else -> MainScreen(repo, member!!, onLogout = {
                tokenStore.clear()
                member = null
            })
        }
    }
}

private enum class MainTab(val label: String, val icon: String) {
    CALENDAR("日历", "📅"),
    LISTS("列表", "🗂"),
    ADMIN("管理", "🛠"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(repo: OneRepository, member: MemberInfo, onLogout: () -> Unit) {
    val isAdmin = member.role == "ADMIN"
    val tabs = if (isAdmin) MainTab.entries.toList() else MainTab.entries.filter { it != MainTab.ADMIN }
    var tab by remember { mutableStateOf(tabs.first()) }
    var showAdd by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    fun showMessage(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("${member.tenantName} · ${member.displayName}${if (isAdmin) "（管理员）" else ""}") },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(),
                actions = {
                    TextButton(onClick = onLogout) { Text("退出") }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Text(t.icon) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }, modifier = Modifier.padding(bottom = 4.dp)) {
                Text("＋ 记一笔", modifier = Modifier.padding(horizontal = 8.dp))
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                MainTab.CALENDAR -> CalendarScreen(
                    repo = repo,
                    refreshTick = refreshTick,
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                )
                MainTab.LISTS -> ListsScreen(
                    repo = repo,
                    member = member,
                    refreshTick = refreshTick,
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                    onChanged = { refreshTick++ },
                )
                MainTab.ADMIN -> AdminScreen(
                    repo = repo,
                    member = member,
                    refreshTick = refreshTick,
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                    onChanged = { refreshTick++ },
                )
            }
            if (showAdd) {
                AddRecordScreen(
                    repo = repo,
                    member = member,
                    onCancel = { showAdd = false },
                    onDone = { msg ->
                        showAdd = false
                        refreshTick++
                        showMessage(msg)
                    },
                    setBusy = { busy = it },
                    showMessage = { showMessage(it) },
                    onSessionExpired = onLogout,
                )
            }
            LoadingOverlay(busy)
        }
    }
}
