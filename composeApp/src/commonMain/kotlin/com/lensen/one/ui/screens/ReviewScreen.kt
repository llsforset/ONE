package com.lensen.one.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.PresetView
import com.lensen.one.data.RecordView
import com.lensen.one.data.isExpense
import com.lensen.one.ui.AmountKeyboard
import com.lensen.one.ui.DateField
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.DropdownField
import com.lensen.one.ui.FieldError
import com.lensen.one.ui.EmptyHint
import com.lensen.one.ui.RecordCard
import com.lensen.one.ui.SubmitBar
import com.lensen.one.ui.dialogCall
import com.lensen.one.ui.formatMoney
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.safeCall
import com.lensen.one.ui.OnePalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/** 金额格式：整数位最多 10 位，小数最多 2 位 */
private val AmountPattern = Regex("^\\d{1,10}(\\.\\d{1,2})?$")

/**
 * 审核：分「待审核 / 已审核」两个页签，管理员和成员都一样，只是成员看到的全是自己的单子
 * （页签也叫「审核」，不叫「我的提交」：成员在这里看自己提的走到哪一步了）。
 * 待审核可见性由审核分配决定；审核完成后所有管理员可见。
 * 审批时管理员确认转账日期并填还款日期（可修正渠道、金额；还款提醒平时收着，需要时再单独设）；
 * 这笔账的归属就是提交人的账号，不需要再选。报销单通过不用填这些，单独确认一下。
 * 点卡片打开条目详情（转账日条目）。已审核列表里一张卡是一整笔账：结算状态、还款状态都显示，
 * 卡片上可以直接「标记已结」「标记已还」，两个状态互相独立（成员没有这些按钮）。
 * 账单和报销单放在一起显示，不跟着日历的视图走（两种视图只管日历上显示什么、总览看什么）：
 * 有账目视图的人两种都看得到；只有报销视图的人看不了账单、也提不了，自然只有报销单
 * （服务端就是按这个给的，这里不用再筛）。提交的入口是底部操作条（费用报销 / 记一笔，和日历页是同一条，
 * 见 SubmitBar）：没有账目视图的只有「费用报销」。空状态里只放文字提示，不放按钮——按钮就在底下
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
    /** 底部操作条的「记一笔」（有账目视图的才有这个按钮） */
    onAddBill: () -> Unit = {},
    /**
     * 回报底栏「审核」页签的红点（没数字就不出）。管理员是没看过的待审核有几条（见 [pendingSeenId]）；
     * 成员没有要审的东西，是自己被驳回的有几条
     */
    onBadge: (Int) -> Unit = {},
    /** 底部操作条的「费用报销」 */
    onAddExpense: () -> Unit = {},
    /**
     * 管理员上一次打开待审核这一页时看到的最大的一条的 id：比它新的待审核才是没看过的。只对管理员有用
     */
    pendingSeenId: Long = 0L,
    /**
     * 管理员正看着待审核这一页（取完数）：把这一页上的待审核交出去，外面记下「看到这儿了」，红点清掉。
     * 看的是已审核那一页时不调——那时新来的还没看到
     */
    onPendingShown: (List<RecordView>) -> Unit = {},
) {
    val isAdmin = member.role == "ADMIN"
    /** 能不能用账目视图：管理员都能；成员要管理员给 TA 打开过。决定底部操作条里有没有「记一笔」 */
    val hasBillView = isAdmin || !member.simpleView
    /** 0 = 待审核，1 = 已审核 */
    var tab by remember { mutableIntStateOf(0) }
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

    /** 报销单通过不需要填渠道和还款日，单独确认 */
    var expenseApprove by remember { mutableStateOf<RecordView?>(null) }
    // 驳回弹窗
    var rejectTarget by remember { mutableStateOf<RecordView?>(null) }
    var rejectReason by remember { mutableStateOf("") }
    var rejectError by remember { mutableStateOf(false) }
    var rejectRequestError by remember { mutableStateOf<String?>(null) }

    /** 按当前页签取数，并把底栏红点要的数字回报上去 */
    suspend fun load() {
        if (isAdmin) {
            pending = repo.recordsPending()
            reviewed = repo.recordsReviewed()
            if (tab == 0) channels = repo.channels()
            // 底栏的红点只数没看过的待审核：正看着待审核这一页，这一页上的都算看过了，交给外面记下来、红点清掉；
            // 看的是已审核那一页时，新来的还没看到，照常数
            if (tab == 0) onPendingShown(pending) else onBadge(pending.count { it.id > pendingSeenId })
        } else {
            mine = repo.recordsMine()
            // 成员没有要审的东西：红点只提示被驳回的（要改了重提）。在审的和待结算的数写在页签标题上
            onBadge(mine.count { it.status == "REJECTED" })
        }
    }

    LaunchedEffect(tab, refreshTick) {
        loadOr(onSessionExpired, showMessage, "review") { load() }
    }

    /** 已审核的账单：卡片上直接切换结算状态（转账日条目），还款状态不受影响 */
    fun toggleSettled(record: RecordView) {
        val target = record.settlement != "SETTLED"
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                val updated = repo.setSettled(record, target)
                reviewed = reviewed.map { if (it.id == updated.id) updated else it }
                val back = if (record.type == "EXPENSE") "已改回待结算" else "已改回未结算"
                showMessage(if (target) "已标记结清" else back)
                onChanged()
            }
        }
    }

    // 成员自己的单子也按两个页签分开：待审核的，和已经有结果的（通过 / 驳回）
    val minePending = mine.filter { it.status == "PENDING" }
    val mineReviewed = mine.filter { it.status == "APPROVED" || it.status == "REJECTED" }
    val pendingCount = if (isAdmin) pending.size else minePending.size
    // 「已审核」页签上的数字：通过了、还没结算的报销单
    val unsettledExpenseCount = (if (isAdmin) reviewed else mineReviewed)
        .count { it.type == "EXPENSE" && it.status == "APPROVED" && it.settlement != "SETTLED" }
    Column(Modifier.fillMaxSize()) {
        Text(
            "审核",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
        )
        TabRow(selectedTabIndex = tab) {
            Tab(
                selected = tab == 0,
                onClick = { tab = 0 },
                // 数量和标题的字不是一个颜色：待审核有几条是红字；已审核上没结算的报销单是一个紫色的圈
                text = { TabTitleCount("待审核", count = pendingCount.takeIf { it > 0 }) },
            )
            Tab(
                selected = tab == 1,
                onClick = { tab = 1 },
                text = { TabTitleCount("已审核", circle = unsettledExpenseCount) },
            )
        }

        val list = when {
            isAdmin && tab == 0 -> pending
            isAdmin -> reviewed
            tab == 0 -> minePending
            else -> mineReviewed
        }
        val emptyText = when {
            tab == 1 -> "暂无已审核记录"
            isAdmin -> "没有待审核的提交"
            // 成员：一条都没提过的时候说清楚提交了会发生什么，有结果了的就只是说这一页没有
            mine.isEmpty() ->
                if (hasBillView) "还没有提交过账单或报销。点下方「记一笔」「费用报销」提交，由管理员审核：账单通过后记入日历，报销通过后进入待结算"
                else "还没有提交过报销。点下方「费用报销」提交，管理员审核通过后进入待结算"
            hasBillView -> "没有待审核的单子"
            else -> "没有待审核的报销"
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
            modifier = Modifier.weight(1f),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (list.isEmpty()) {
                    // 只提示，不放按钮：底下的操作条上就有「费用报销」「记一笔」
                    item { EmptyHint(emptyText) }
                }
                items(list, key = { it.id }) { record ->
                    if (!isAdmin) {
                        // 成员自己的单子：在哪个页签就说明是什么状态，不用再挂徽章；被驳回的挂红标
                        RecordCard(record, showStatus = record.status == "REJECTED", onClick = { onOpenRecord(record.id) })
                    } else if (tab == 0) {
                        RecordCard(
                            record = record,
                            // 这一页都是待审核，徽章就不重复了
                            showStatus = false,
                            // 报销单上带上是谁提的
                            showSubmitter = true,
                            trailing = {
                                // 「通过 / 驳回」并排放在一行：竖着摞两个按钮会把整张卡片拉长一截。
                                // 文字按钮两头留白本来就多，并排以后右边这一栏太宽、挤左边的内容，所以留白收窄一点
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    TextButton(
                                        onClick = {
                                            if (record.type == "EXPENSE") {
                                                expenseApprove = record
                                                return@TextButton
                                            }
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
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                    ) { Text("通过") }
                                    TextButton(
                                        onClick = {
                                            rejectTarget = record; rejectReason = ""; rejectError = false; rejectRequestError = null
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                    ) {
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
                            showSubmitter = true,
                            onClick = { onOpenRecord(record.id) },
                            onToggle = if (approved) {
                                { toggleSettled(record) }
                            } else null,
                        )
                    }
                }
            }
        }

        // 底部操作条：和日历页是同一条（见 SubmitBar）
        SubmitBar(
            hasBillView = hasBillView,
            onExpense = onAddExpense,
            onBill = onAddBill,
        )
    }

    expenseApprove?.let { target ->
        AlertDialog(
            onDismissRequest = { expenseApprove = null },
            title = { Text("通过报销单") },
            text = { Text("「${target.title ?: target.personName}」¥${formatMoney(target.amount)}，通过后进入待结算。") },
            confirmButton = {
                TextButton(onClick = {
                    val id = target.id
                    expenseApprove = null
                    scope.launch {
                        safeCall(setBusy, showMessage, onSessionExpired) {
                            repo.approveExpense(id)
                            load()
                            showMessage("已通过，待结算")
                            onChanged()
                        }
                    }
                }) { Text("通过") }
            },
            dismissButton = { TextButton(onClick = { expenseApprove = null }) { Text("取消") } },
        )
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
                    // 账目只到日期：时刻沿用提交时的，不在表单里露出来
                    DateField("转账日期", approveDate, { approveDate = it }, Modifier.fillMaxWidth())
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
            // 报销单不是账单，标题跟着单子的种类走
            title = { Text(if (target.isExpense) "驳回报销单" else "驳回账单") },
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

/**
 * 页签标题和它后面的数量。数量和标题的字不是一个颜色：
 * - [count]：待审核有几条，红字；没有就不写
 * - [circle]：已审核里还没结算的报销单有几条，一个紫色的圈（未结算在各处用的都是这个紫）；没有就不画
 */
@Composable
private fun TabTitleCount(title: String, count: Int? = null, circle: Int = 0) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title)
        if (count != null) {
            Spacer(Modifier.width(6.dp))
            Text("$count", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
        }
        if (circle > 0) {
            Spacer(Modifier.width(6.dp))
            val purple = OnePalette.colors.billUnsettled
            Box(
                Modifier
                    .sizeIn(minWidth = 20.dp)
                    .height(20.dp)
                    .background(purple, CircleShape)
                    .padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (circle > 99) "99+" else "$circle",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    // 这个紫浅色下深、深色下浅（见 Theme.kt 的 billUnsettled）：底子亮了就得配深色的字才看得清
                    color = if (purple.luminance() > 0.22f) Color(0xFF1C1B1F) else Color.White,
                )
            }
        }
    }
}
