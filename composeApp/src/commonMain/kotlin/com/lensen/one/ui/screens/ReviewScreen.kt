package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import com.lensen.one.ui.AmountKeyboard
import com.lensen.one.ui.DateField
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.DropdownField
import com.lensen.one.ui.FieldError
import com.lensen.one.ui.EmptyHint
import com.lensen.one.ui.RecordCard
import com.lensen.one.ui.TimeField
import com.lensen.one.ui.dialogCall
import com.lensen.one.ui.formatMoney
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/** 金额格式：整数位最多 10 位，小数最多 2 位 */
private val AmountPattern = Regex("^\\d{1,10}(\\.\\d{1,2})?$")

/**
 * 审核：管理员分「待审核 / 已审核」，底部页签叫「审核」；成员看自己的提交，页签叫「我的提交」。
 * 待审核可见性由审核分配决定；审核完成后所有管理员可见。
 * 审批时管理员确认转账时间并填还款日期（可修正渠道、金额；还款提醒平时收着，需要时再单独设）；
 * 这笔账的归属就是提交人的账号，不需要再选。
 * 点卡片打开条目详情（转账日条目）。已审核列表里一张卡是一整笔账：结算状态、还款状态都显示，
 * 卡片上可以直接「标记已结」「标记已还」，两个状态互相独立。
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    /** 成员页空状态的「去提交」 */
    onAddBill: () -> Unit = {},
    /** 回报底部页签的角标：管理员 = 待审核笔数，成员 = 被驳回的提交数 */
    onBadge: (Int) -> Unit = {},
) {
    val isAdmin = member.role == "ADMIN"
    var adminTab by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<List<RecordView>>(emptyList()) }
    var reviewed by remember { mutableStateOf<List<RecordView>>(emptyList()) }
    var mine by remember { mutableStateOf<List<RecordView>>(emptyList()) }
    var channels by remember { mutableStateOf<List<PresetView>>(emptyList()) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // 审批弹窗的内容
    var approveTarget by remember { mutableStateOf<RecordView?>(null) }
    var approveSubmitted by remember { mutableStateOf(false) }
    // 服务端拒绝的原因：弹窗盖住了底部提示条，只能显示在弹窗里
    var approveRequestError by remember { mutableStateOf<String?>(null) }
    var approveChannel by remember { mutableStateOf<Long?>(null) }
    var approveDate by remember { mutableStateOf(DateUtil.today()) }
    var approveHour by remember { mutableIntStateOf(9) }
    var approveMinute by remember { mutableIntStateOf(0) }
    var repayDate by remember { mutableStateOf<LocalDate?>(null) }
    // 还款提醒：默认关着（到还款时间提醒一次）；打开后默认跟随还款时间（这时和关着一样只提醒一次），改过时间才另外多提醒一次
    var repayRemindOn by remember { mutableStateOf(false) }
    var repayRemindCustomized by remember { mutableStateOf(false) }
    var repayRemindDate by remember { mutableStateOf(DateUtil.today()) }
    var repayRemindHour by remember { mutableIntStateOf(12) }
    var repayRemindMinute by remember { mutableIntStateOf(0) }
    var approveAmount by remember { mutableStateOf("") }

    // 驳回弹窗
    var rejectTarget by remember { mutableStateOf<RecordView?>(null) }
    var rejectReason by remember { mutableStateOf("") }
    var rejectError by remember { mutableStateOf(false) }
    var rejectRequestError by remember { mutableStateOf<String?>(null) }

    /** 按当前页签取数，并把「有事待处理」的数字回报给底栏角标 */
    suspend fun load() {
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
        onBadge(if (isAdmin) pending.size else mine.count { it.status == "REJECTED" })
    }

    LaunchedEffect(adminTab, refreshTick) {
        loadOr(onSessionExpired, showMessage, "review") { load() }
    }

    /** 已审核的账单：卡片上直接切换结算状态（转账日条目），还款状态不受影响 */
    fun toggleSettled(record: RecordView) {
        val target = record.settlement != "SETTLED"
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                val updated = repo.setSettled(record, target)
                reviewed = reviewed.map { if (it.id == updated.id) updated else it }
                showMessage(if (target) "已标记结清" else "已改回未结算")
                onChanged()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            if (isAdmin) "审核" else "我的提交",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
        )
        if (isAdmin) {
            TabRow(selectedTabIndex = adminTab) {
                Tab(selected = adminTab == 0, onClick = { adminTab = 0 }, text = { Text("待审核${if (pending.isEmpty()) "" else " ${pending.size}"}") })
                Tab(selected = adminTab == 1, onClick = { adminTab = 1 }, text = { Text("已审核") })
            }
        }

        val list = when {
            !isAdmin -> mine
            adminTab == 0 -> pending
            else -> reviewed
        }
        val emptyText = when {
            !isAdmin -> "还没有提交过账单。提交后管理员审核通过，就会记入日历"
            adminTab == 0 -> "没有待审核的提交"
            else -> "暂无已审核记录"
        }

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    try {
                        load()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        showMessage("刷新失败，请检查网络")
                    } finally {
                        refreshing = false
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (list.isEmpty()) {
                    item {
                        if (!isAdmin) EmptyHint(emptyText, "去提交", onAddBill) else EmptyHint(emptyText)
                    }
                }
                items(list, key = { it.id }) { record ->
                    if (!isAdmin) {
                        // 成员的提交：带着审批状态（待审核 / 已审核 / 已驳回）
                        RecordCard(record, onClick = { onOpenRecord(record.id) })
                    } else if (adminTab == 0) {
                        RecordCard(
                            record = record,
                            // 这一页都是待审核，徽章就不重复了
                            showStatus = false,
                            trailing = {
                                Column(horizontalAlignment = Alignment.End) {
                                    TextButton(onClick = {
                                        approveTarget = record
                                        // 转账时间默认沿用提交人填写的值；还款日期由管理员填写
                                        val now = DateUtil.nowDateTimeString()
                                        approveDate = record.occurAt
                                            ?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
                                            ?: DateUtil.today()
                                        approveHour = record.occurAt?.substring(11, 13)?.toIntOrNull() ?: now.substring(11, 13).toInt()
                                        approveMinute = record.occurAt?.substring(14, 16)?.toIntOrNull() ?: now.substring(14, 16).toInt()
                                        repayDate = null
                                        repayRemindOn = false
                                        repayRemindCustomized = false
                                        approveAmount = formatMoney(record.amount)
                                        approveChannel = record.channelId
                                        approveSubmitted = false
                                        approveRequestError = null
                                    }) { Text("通过") }
                                    TextButton(onClick = {
                                        rejectTarget = record; rejectReason = ""; rejectError = false; rejectRequestError = null
                                    }) {
                                        Text("驳回", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            },
                            onClick = { onOpenRecord(record.id) },
                        )
                    } else {
                        // 已审核列表里通过的那些不用再挂「已审核」，驳回的保留红色徽章。
                        // 这里是提交上来的账单 = 转账日条目，只带结算；还款状态在日历的还款日条目里改
                        val approved = record.status == "APPROVED"
                        RecordCard(
                            record = record,
                            showStatus = !approved,
                            onClick = { onOpenRecord(record.id) },
                            onToggle = if (approved) {
                                { toggleSettled(record) }
                            } else null,
                        )
                    }
                }
            }
        }
    }

    approveTarget?.let { target ->
        val amountText = approveAmount.trim()
        val amountValid = AmountPattern.matches(amountText) && (amountText.toDoubleOrNull() ?: 0.0) > 0

        // 各字段的错误，顺序和弹窗从上到下一致
        val channelError = if (approveChannel == null) "请选择渠道" else null
        val repayPicked = repayDate
        val repayError = when {
            repayPicked == null -> "请选择还款日期"
            repayPicked < approveDate -> "还款日期不能早于转账日期"
            else -> null
        }
        val amountError = if (!amountValid) "请填写大于 0 的金额，最多两位小数" else null
        val remindPicked = if (repayRemindOn) DateUtil.at(repayRemindDate, repayRemindHour, repayRemindMinute) else null
        val remindError = if (remindPicked != null && remindPicked <= DateUtil.nowDateTimeString()) "提醒时间需晚于当前时间" else null
        val errors = listOfNotNull(channelError, repayError, remindError, amountError)

        /** 提醒时间回到「跟随还款时间」 */
        fun syncRemind() {
            val day = repayDate ?: DateUtil.today()
            val (h, m) = repayTimeOf(day, DateUtil.at(approveDate, approveHour, approveMinute))
            repayRemindDate = day
            repayRemindHour = h
            repayRemindMinute = m
        }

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
                    // 弹窗盖住了底部提示条：有没填对的地方直接在这里说明，并逐个标红
                    if (approveSubmitted && errors.isNotEmpty()) {
                        Text(
                            if (errors.size == 1) errors.first() else "有 ${errors.size} 处还没填对，已标红",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    // 服务端拒绝的原因也显示在这里
                    approveRequestError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    DropdownField(
                        "渠道", channels.map { it.id to it.name }, approveChannel,
                        onSelect = { approveChannel = it },
                        error = if (approveSubmitted) channelError else null,
                    )
                    Text("转账时间", style = MaterialTheme.typography.labelLarge)
                    // 弹窗比页面窄，日期和时间上下排，不然日期会被截断
                    DateField("日期", approveDate, { approveDate = it }, Modifier.fillMaxWidth())
                    TimeField(
                        label = "时间", hour = approveHour, minute = approveMinute,
                        onChange = { hour, minute -> approveHour = hour; approveMinute = minute },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // 还款只到日期：几点几分没有意义，默认记在中午 12 点（到还款时间提醒管理员）
                    DateField(
                        "还款日期", repayDate, { date ->
                            repayDate = date
                            // 提醒没单独改过就跟着还款日期走
                            if (repayRemindOn && !repayRemindCustomized) syncRemind()
                        },
                        Modifier.fillMaxWidth(),
                        error = if (approveSubmitted) repayError else null,
                    )
                    // 还款提醒平时收着（到还款时间会提醒一次），想另外加一次提醒时打开；弹窗窄，日期和时间上下排
                    RepayReminderPicker(
                        on = repayRemindOn,
                        date = repayRemindDate,
                        hour = repayRemindHour,
                        minute = repayRemindMinute,
                        onToggle = { turnOn ->
                            repayRemindOn = turnOn
                            repayRemindCustomized = false
                            if (turnOn) syncRemind()
                        },
                        onDate = {
                            repayRemindDate = it
                            repayRemindCustomized = true
                        },
                        onTime = { hour, minute ->
                            repayRemindHour = hour
                            repayRemindMinute = minute
                            repayRemindCustomized = true
                        },
                        repayAt = { repayDate?.let { repayAtOf(it, DateUtil.at(approveDate, approveHour, approveMinute)) } },
                        stacked = true,
                    )
                    FieldError(if (approveSubmitted) remindError else null)
                    OutlinedTextField(
                        value = approveAmount,
                        onValueChange = { approveAmount = it },
                        label = { Text("金额（元，可修正）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = AmountKeyboard,
                        isError = approveSubmitted && !amountValid,
                        supportingText = { if (approveSubmitted && !amountValid) Text(amountError ?: "") },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    approveSubmitted = true
                    if (errors.isNotEmpty()) return@TextButton
                    val occurAt = DateUtil.at(approveDate, approveHour, approveMinute)
                    val repayAt = repayAtOf(repayPicked!!, occurAt)
                    scope.launch {
                        dialogCall(setBusy, onError = { approveRequestError = it }, onSessionExpired) {
                            repo.approve(target.id, occurAt, repayAt, approveChannel!!, amountText, remindPicked)
                            showMessage("已通过并录入")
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
                Column {
                    OutlinedTextField(
                        value = rejectReason,
                        onValueChange = { rejectReason = it; rejectError = false; rejectRequestError = null },
                        label = { Text("驳回原因（提交人可见）") },
                        modifier = Modifier.fillMaxWidth(),
                        isError = rejectError,
                        supportingText = { if (rejectError) Text("请填写驳回原因") },
                    )
                    FieldError(rejectRequestError)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (rejectReason.isBlank()) {
                        rejectError = true
                        return@TextButton
                    }
                    scope.launch {
                        dialogCall(setBusy, onError = { rejectRequestError = it }, onSessionExpired) {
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
