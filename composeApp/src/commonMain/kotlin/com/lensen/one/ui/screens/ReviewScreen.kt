package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.PresetView
import com.lensen.one.data.RecordView
import com.lensen.one.ui.DateField
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.DropdownField
import com.lensen.one.ui.EmptyHint
import com.lensen.one.ui.RecordCard
import com.lensen.one.ui.TimeField
import com.lensen.one.ui.formatMoney
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/**
 * 审核：成员看自己的提交项；管理员分「待审核 / 已审核」。
 * 待审核可见性由审核分配决定；审核完成后所有管理员可见。
 * 审批时管理员敲定日期（可修正渠道、金额）；这笔账的归属就是提交人的账号，不需要再选。
 */
@Composable
fun ReviewScreen(
    repo: OneRepository,
    member: MemberInfo,
    refreshTick: Int,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onChanged: () -> Unit,
) {
    val isAdmin = member.role == "ADMIN"
    var adminTab by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<List<RecordView>>(emptyList()) }
    var reviewed by remember { mutableStateOf<List<RecordView>>(emptyList()) }
    var mine by remember { mutableStateOf<List<RecordView>>(emptyList()) }
    var channels by remember { mutableStateOf<List<PresetView>>(emptyList()) }
    var approveTarget by remember { mutableStateOf<RecordView?>(null) }
    var approveDate by remember { mutableStateOf(DateUtil.today()) }
    var approveHour by remember { mutableIntStateOf(9) }
    var approveMinute by remember { mutableIntStateOf(0) }
    var approveAmount by remember { mutableStateOf("") }
    var approveChannel by remember { mutableStateOf<Long?>(null) }
    var rejectTarget by remember { mutableStateOf<RecordView?>(null) }
    var rejectReason by remember { mutableStateOf("") }
    var settleTarget by remember { mutableStateOf<RecordView?>(null) }
    var settleTo by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(adminTab, refreshTick) {
        loadOr(onSessionExpired, showMessage, "review") {
            if (isAdmin) {
                if (adminTab == 0) {
                    pending = repo.recordsPending()
                    channels = repo.channels()
                } else {
                    reviewed = repo.recordsReviewed()
                }
            } else {
                mine = repo.recordsMine()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (!isAdmin) {
            Text(
                "账目审核",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
            )
        }
        if (isAdmin) {
            TabRow(selectedTabIndex = adminTab) {
                Tab(selected = adminTab == 0, onClick = { adminTab = 0 }, text = { Text("待审核") })
                Tab(selected = adminTab == 1, onClick = { adminTab = 1 }, text = { Text("已审核") })
            }
            val list = if (adminTab == 0) pending else reviewed
            if (list.isEmpty()) {
                EmptyHint(if (adminTab == 0) "没有待审核的提交" else "暂无已审核记录")
                return@Column
            }
            LazyColumn(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(list, key = { it.id }) { record ->
                    RecordCard(
                        record = record,
                        trailing = if (adminTab == 0) ({
                            Column(horizontalAlignment = Alignment.End) {
                                TextButton(onClick = {
                                    approveTarget = record
                                    approveDate = DateUtil.today()
                                    approveHour = 9
                                    approveMinute = 0
                                    approveAmount = formatMoney(record.amount)
                                    approveChannel = record.channelId
                                }) { Text("通过") }
                                TextButton(onClick = { rejectTarget = record; rejectReason = "" }) {
                                    Text("驳回", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }) else ({
                            TextButton(onClick = { settleTarget = record }) { Text("结算") }
                        }),
                    )
                }
            }
        } else {
            if (mine.isEmpty()) {
                EmptyHint("还没有提交过账单")
                return@Column
            }
            LazyColumn(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(mine, key = { it.id }) { RecordCard(it) }
            }
        }
    }

    approveTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { approveTarget = null },
            title = { Text("审批通过") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${target.personName} · ¥${formatMoney(target.amount)}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    DropdownField("渠道", channels.map { it.id to it.name }, approveChannel) { approveChannel = it }
                    DateField("发生日期", approveDate, { approveDate = it }, Modifier.fillMaxWidth())
                    TimeField(
                        label = "时间",
                        hour = approveHour,
                        minute = approveMinute,
                        onChange = { hour, minute ->
                            approveHour = hour
                            approveMinute = minute
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = approveAmount,
                        onValueChange = { approveAmount = it },
                        label = { Text("金额（可修正）") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            val cid = approveChannel ?: throw IllegalStateException("请选择渠道")
                            repo.approve(target.id, DateUtil.at(approveDate, approveHour, approveMinute), cid, approveAmount.trim().takeIf { it.isNotBlank() })
                            showMessage("已通过并录入 $approveDate")
                            approveTarget = null
                            onChanged()
                        }
                    }
                }) { Text("确认通过") }
            },
            dismissButton = { TextButton(onClick = { approveTarget = null }) { Text("取消") } },
        )
    }

    rejectTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { rejectTarget = null },
            title = { Text("驳回账单") },
            text = {
                OutlinedTextField(
                    value = rejectReason,
                    onValueChange = { rejectReason = it },
                    label = { Text("驳回原因（提交人可见）") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            if (rejectReason.isBlank()) throw IllegalStateException("请填写驳回原因")
                            repo.reject(target.id, rejectReason.trim())
                            showMessage("已驳回")
                            rejectTarget = null
                            onChanged()
                        }
                    }
                }) { Text("确认驳回") }
            },
            dismissButton = { TextButton(onClick = { rejectTarget = null }) { Text("取消") } },
        )
    }

    settleTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { settleTarget = null },
            title = { Text("结算状态") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${target.personName} · ¥${formatMoney(target.amount)} · ${target.occurAt?.take(10) ?: ""}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = settleTo,
                            onClick = { settleTo = true },
                            label = { Text("已结算") },
                        )
                        FilterChip(
                            selected = !settleTo,
                            onClick = { settleTo = false },
                            label = { Text("未结算") },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            repo.setSettlement(target.id, settleTo)
                            showMessage("已标记为" + if (settleTo) "已结算" else "未结算")
                            settleTarget = null
                            onChanged()
                        }
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { settleTarget = null }) { Text("取消") } },
        )
    }
}
