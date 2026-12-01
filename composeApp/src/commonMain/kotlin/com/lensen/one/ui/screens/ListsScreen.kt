package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.RecordView
import com.lensen.one.ui.EmptyHint
import com.lensen.one.ui.RecordCard
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch

/** 列表页：未来账单/待办 + 我的提交（含审批状态与驳回原因），管理员可在此删除自己的账目 */
@Composable
fun ListsScreen(
    repo: OneRepository,
    member: MemberInfo,
    refreshTick: Int,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onChanged: () -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    var future by remember { mutableStateOf<List<RecordView>>(emptyList()) }
    var mine by remember { mutableStateOf<List<RecordView>>(emptyList()) }
    var deleteTarget by remember { mutableStateOf<RecordView?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(tab, refreshTick) {
        try {
            if (tab == 0) future = repo.recordsFuture() else mine = repo.recordsMine()
        } catch (_: Exception) {
            showMessage("加载失败")
        }
    }

    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("未来账 / 待办") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("我的提交") })
        }
        val list = if (tab == 0) future else mine
        if (list.isEmpty()) {
            EmptyHint(if (tab == 0) "暂无未来账单或待办" else "还没有提交过记录")
            return@Column
        }
        LazyColumn(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(list, key = { it.id }) { record ->
                RecordCard(
                    record = record,
                    trailing = if (record.submittedByMemberId == member.id || member.role == "ADMIN") ({
                        TextButton(onClick = { deleteTarget = record }) { Text("删除") }
                    }) else null,
                )
            }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除这条记录？") },
            text = { Text("删除后不可恢复${if (target.imagePath != null) "，截图也会一并清除" else ""}。") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            repo.deleteRecord(target.id)
                            showMessage("已删除")
                            onChanged()
                        }
                    }
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } },
        )
    }
}
