package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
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
 * 审批时管理员确认转账时间并填写还款时间（可修正渠道、金额）；这笔账的归属就是提交人的账号，不需要再选。
 * 点卡片打开条目详情：结算状态等修改在账目详情里做，不在这一页。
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
    onOpenRecord: (Long) -> Unit,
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
    var repayDate by remember { mutableStateOf<LocalDate?>(null) }
    var repayHour by remember { mutableIntStateOf(12) }
    var repayMinute by remember { mutableIntStateOf(0) }
    // 还款提醒：默认不单独设（到还款时间再提醒）
    var repayRemindOn by remember { mutableStateOf(false) }
    // 提醒时间默认跟随还款时间，单独改过之后才固定
    var repayRemindCustomized by remember { mutableStateOf(false) }
    var repayRemindDate by remember { mutableStateOf(DateUtil.today()) }
    var repayRemindHour by remember { mutableIntStateOf(12) }
    var repayRemindMinute by remember { mutableIntStateOf(0) }
    var approveAmount by remember { mutableStateOf("") }
    var approveChannel by remember { mutableStateOf<Long?>(null) }
    var rejectTarget by remember { mutableStateOf<RecordView?>(null) }
    var rejectReason by remember { mutableStateOf("") }
    var rejectError by remember { mutableStateOf(false) }
    // 审批弹窗内的校验提示
    var approveError by remember { mutableStateOf<String?>(null) }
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
                                    // 转账时间默认沿用提交人填写的值；还款时间由管理员填写
                                    val now = DateUtil.nowDateTimeString()
                                    approveDate = record.occurAt
                                        ?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
                                        ?: DateUtil.today()
                                    approveHour = record.occurAt?.substring(11, 13)?.toIntOrNull() ?: now.substring(11, 13).toInt()
                                    approveMinute = record.occurAt?.substring(14, 16)?.toIntOrNull() ?: now.substring(14, 16).toInt()
                                    approveAmount = formatMoney(record.amount)
                                    approveChannel = record.channelId
                                    repayDate = null
                                    repayHour = 12
                                    repayMinute = 0
                                    repayRemindOn = false
                                    repayRemindCustomized = false
                                    approveError = null
                                }) { Text("通过") }
                                TextButton(onClick = { rejectTarget = record; rejectReason = ""; rejectError = false }) {
                                    Text("驳回", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }) else null,
                        onClick = { onOpenRecord(record.id) },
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
                items(mine, key = { it.id }) { RecordCard(it, onClick = { onOpenRecord(it.id) }) }
            }
        }
    }

    approveTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { approveTarget = null },
            title = { Text("审批通过") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "${target.personName} · ¥${formatMoney(target.amount)}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    // 校验提示直接显示在弹窗里（底部提示条会被弹窗盖住）
                    approveError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    DropdownField("渠道", channels.map { it.id to it.name }, approveChannel) {
                        approveChannel = it
                        approveError = null
                    }
                    Text("转账时间", style = MaterialTheme.typography.labelLarge)
                    DateField("日期", approveDate, { approveDate = it; approveError = null }, Modifier.fillMaxWidth())
                    TimeField(
                        label = "时间",
                        hour = approveHour,
                        minute = approveMinute,
                        onChange = { hour, minute ->
                            approveHour = hour
                            approveMinute = minute
                            approveError = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("还款时间", style = MaterialTheme.typography.labelLarge)
                    DateField(
                        "日期", repayDate, { date ->
                            repayDate = date
                            approveError = null
                            if (repayRemindOn && !repayRemindCustomized) repayRemindDate = date
                        },
                        Modifier.fillMaxWidth(), placeholder = "请选择",
                    )
                    TimeField(
                        label = "时间",
                        hour = repayHour,
                        minute = repayMinute,
                        onChange = { hour, minute ->
                            repayHour = hour
                            repayMinute = minute
                            approveError = null
                            if (repayRemindOn && !repayRemindCustomized) {
                                repayRemindHour = hour
                                repayRemindMinute = minute
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // 这个提醒时间是提醒「该还款了」，跟转账无关
                    RepayReminderPicker(
                        on = repayRemindOn,
                        date = repayRemindDate,
                        hour = repayRemindHour,
                        minute = repayRemindMinute,
                        onToggle = { turnOn ->
                            repayRemindOn = turnOn
                            repayRemindCustomized = false
                            approveError = null
                            // 打开时默认跟随还款时间
                            if (turnOn) {
                                repayRemindDate = repayDate ?: DateUtil.today()
                                repayRemindHour = repayHour
                                repayRemindMinute = repayMinute
                            }
                        },
                        onDate = {
                            repayRemindDate = it
                            repayRemindCustomized = true
                            approveError = null
                        },
                        onTime = { hour, minute ->
                            repayRemindHour = hour
                            repayRemindMinute = minute
                            repayRemindCustomized = true
                            approveError = null
                        },
                    )
                    OutlinedTextField(
                        value = approveAmount,
                        onValueChange = { approveAmount = it; approveError = null },
                        label = { Text("金额（可修正）") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val amountText = approveAmount.trim()
                    val occurAt = DateUtil.at(approveDate, approveHour, approveMinute)
                    val picked = repayDate?.let { DateUtil.at(it, repayHour, repayMinute) }
                    val remindPicked = if (repayRemindOn) DateUtil.at(repayRemindDate, repayRemindHour, repayRemindMinute) else null
                    approveError = when {
                        approveChannel == null -> "请选择渠道"
                        amountText.isNotEmpty() && !Regex("^\\d{1,10}(\\.\\d{1,2})?$").matches(amountText) ->
                            "金额需为大于 0 的数字，最多两位小数"
                        picked == null -> "请选择还款时间"
                        picked < occurAt -> "还款时间不能早于转账时间"
                        remindPicked != null && remindPicked <= DateUtil.nowDateTimeString() -> "提醒时间需晚于当前时间"
                        else -> null
                    }
                    val cid = approveChannel
                    val repayAt = picked
                    if (approveError == null && cid != null && repayAt != null) {
                        scope.launch {
                            safeCall(setBusy, showMessage, onSessionExpired) {
                                repo.approve(target.id, occurAt, repayAt, cid, amountText.takeIf { it.isNotEmpty() }, remindPicked)
                                showMessage("已通过并录入")
                                approveTarget = null
                                onChanged()
                            }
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
                    onValueChange = { rejectReason = it; rejectError = false },
                    label = { Text("驳回原因（提交人可见）") },
                    modifier = Modifier.fillMaxWidth(),
                    isError = rejectError,
                    supportingText = { if (rejectError) Text("请填写驳回原因") },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (rejectReason.isBlank()) {
                        rejectError = true
                        return@TextButton
                    }
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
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
}
