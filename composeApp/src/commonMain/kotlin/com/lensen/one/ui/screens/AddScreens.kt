package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lensen.one.data.MemberBrief
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.PersonSuggestion
import com.lensen.one.data.PresetView
import com.lensen.one.data.rememberMultiImagePicker
import com.lensen.one.ui.AmountKeyboard
import com.lensen.one.ui.BackHandler
import com.lensen.one.ui.DateField
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.DiscardConfirmDialog
import com.lensen.one.ui.DropdownField
import com.lensen.one.ui.FieldError
import com.lensen.one.ui.PayeeCombo
import com.lensen.one.ui.PersonCombo
import com.lensen.one.ui.TimeField
import com.lensen.one.ui.loadOr
import com.lensen.one.data.PayeeView

import com.lensen.one.ui.quietCall

import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

@Composable
fun FormHeader(title: String, onClose: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) {
            Icon(Icons.Outlined.Close, contentDescription = "关闭")
        }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** 分组标题；选填项在标题右边标注 */
@Composable
fun FieldLabel(text: String, optional: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
        if (optional) {
            Text("选填", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * 「单独设置还款提醒」：平时收着，就是一颗开关（关着 = 只到还款时间提醒一次）；
 * 打开后自己选提醒时间（调用方默认让它跟随还款时间），在选的时间额外提醒一次，到还款时间那次的照常。
 * 弹窗这类窄的地方用 stacked，日期和时间上下排。repayAt 给出当前的还款时间，用来判断两个时间是不是重合（重合只提醒一次）。
 */
@Composable
internal fun RepayReminderPicker(
    on: Boolean,
    date: LocalDate,
    hour: Int,
    minute: Int,
    onToggle: (Boolean) -> Unit,
    onDate: (LocalDate) -> Unit,
    onTime: (Int, Int) -> Unit,
    repayAt: () -> String?,
    stacked: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = on, onClick = { onToggle(!on) }, label = { Text("单独设置还款提醒") })
            // 宽的地方说明放在开关右边；窄的地方（弹窗）放下面，免得挤成两行
            if (!on && !stacked) RepayReminderHint("不打开就是到还款时间才提醒")
        }
        if (!on && stacked) RepayReminderHint("不打开就是到还款时间才提醒")
        if (on) {
            if (stacked) {
                DateField("提醒日期", date, onDate, Modifier.fillMaxWidth())
                TimeField(label = "提醒时间", hour = hour, minute = minute, onChange = onTime, modifier = Modifier.fillMaxWidth())
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateField("提醒日期", date, onDate, Modifier.weight(1f))
                    TimeField(label = "提醒时间", hour = hour, minute = minute, onChange = onTime, modifier = Modifier.weight(1f))
                }
            }
            // 和还款时间重合时只提醒一次；错开才是「这个时间一次 + 到还款时间再一次」
            val sameAsRepay = repayAt()?.let { DateUtil.at(date, hour, minute).take(16) == it.take(16) } == true
            RepayReminderHint(
                if (sameAsRepay) "和还款时间是同一时刻，只提醒这一次"
                else "这个时间提醒一次，到还款时间还会再提醒一次"
            )
        }
    }
}

@Composable
private fun RepayReminderHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 当前时刻的小时 / 分钟（服务端格式字符串 yyyy-MM-dd HH:mm:ss） */
private fun currentHour() = DateUtil.hourOf(DateUtil.nowDateTimeString()) ?: 12
private fun currentMinute() = DateUtil.minuteOf(DateUtil.nowDateTimeString()) ?: 0

/** 还款只到日期：几点几分没有意义，统一记在中午 12 点 */
private const val REPAY_HOUR = 12

/**
 * 还款日期 → 还款时间：默认当天 12:00；和转账同一天还款时取转账的时刻（服务端要求还款不早于转账）。
 * 到还款时间本来就会提醒一次，所以这个时刻也是默认的提醒时刻。
 */
internal fun repayAtOf(date: LocalDate, occurAt: String): String {
    val noon = DateUtil.at(date, REPAY_HOUR, 0)
    return if (noon < occurAt) occurAt else noon
}

/** 还款时间里的时和分（提醒的默认值跟着它走）：和 repayAtOf 同一套规则 */
internal fun repayTimeOf(date: LocalDate, occurAt: String): Pair<Int, Int> {
    val at = repayAtOf(date, occurAt)
    return (DateUtil.hourOf(at) ?: REPAY_HOUR) to (DateUtil.minuteOf(at) ?: 0)
}

/** 表单底部那一列：键盘弹出时视口让到键盘上方，内容放不下可以滚 */
@Composable
private fun FormBody(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

/**
 * 记一笔，按角色分成两个视图：
 * - 普通用户（提交账单）：渠道 + 金额 + 收款方（选填）+ 转账日期（默认今天）+ 材料（选填）→ 提交审核；
 *   这笔账自动归属提交人的账号，还款日期由管理员审批时填写
 * - 管理员（记一笔）：关联人（选已有账号或直接手写）+ 渠道 + 金额 + 收款方（选填）+ 转账日期 + 还款日期
 *   （+ 选填的还款提醒，平时收着）+ 材料（选填）→ 直接保存
 * 账目只到天：转账、还款都不选几点几分（服务端存的是带时刻的时间，时刻在内部取一个合理的值，表单里不露出来）。
 * 先在日历上点了格子再进来，转账日期默认就是那一天
 * 校验是行内的：一次把所有没填对的字段标红，顺序和表单从上到下一致。
 * 材料可以有多张，选了就上传（见 MaterialGrid），保存时交给服务端的是上传后的路径。
 */
@Composable
fun AddBillScreen(
    repo: OneRepository,
    member: MemberInfo,
    onClose: () -> Unit,
    onDone: (String) -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    /** 转账日期的默认值：先在日历上点了格子再进来，就是那一天的；没传就是今天 */
    initialDate: LocalDate? = null,
) {
    val isAdmin = member.role == "ADMIN"
    var channels by remember { mutableStateOf<List<PresetView>>(emptyList()) }
    var accounts by remember { mutableStateOf<List<MemberBrief>>(emptyList()) }
    /** 这个团队里已经有名字的关联人，给下拉预选用 */
    var persons by remember { mutableStateOf<List<PersonSuggestion>>(emptyList()) }
    var channelId by remember { mutableStateOf<Long?>(null) }
    var amountText by remember { mutableStateOf("") }
    /** 材料：可以有多张，选了就马上上传（见 MaterialUploader） */
    val uploader = rememberMaterialUploader(repo, showMessage, onSessionExpired)
    val pickImages = rememberMultiImagePicker(maxItems = MAX_MATERIALS) { picks ->
        uploader.add(picks, already = 0)
    }
    /** 收款方：手输，选填；名单是这个团队输入过的，最近用过的在前 */
    var payeeText by remember { mutableStateOf("") }
    var payeeExpanded by remember { mutableStateOf(false) }
    var payees by remember { mutableStateOf<List<PayeeView>>(emptyList()) }
    // 转账日期默认今天（或日历上选中的那一天）。服务端要的是带时刻的时间，而账目只到天：
    // 时刻取打开表单时的钟点（不取固定的中午：早上记今天的账就成了「未来时间」，到点提醒会被触发）。表单里不露出来
    val defaultDate = remember(initialDate) { initialDate ?: DateUtil.today() }
    val initHour = remember { currentHour() }
    val initMinute = remember { currentMinute() }
    var occurDate by remember { mutableStateOf(defaultDate) }
    // 管理员专用：关联人 + 还款日期
    var personText by remember { mutableStateOf("") }
    var relatedMemberId by remember { mutableStateOf<Long?>(null) }
    var personExpanded by remember { mutableStateOf(false) }
    var repayDate by remember { mutableStateOf<LocalDate?>(null) }
    // 还款提醒：默认关着（到还款时间提醒一次）；打开后默认跟随还款时间（这时和关着一样只提醒一次），改过时间才另外多提醒一次
    var remindOn by remember { mutableStateOf(false) }
    var remindCustomized by remember { mutableStateOf(false) }
    var remindDate by remember { mutableStateOf(DateUtil.today()) }
    var remindHour by remember { mutableIntStateOf(12) }
    var remindMinute by remember { mutableIntStateOf(0) }
    // 点过提交之后才把所有没填对的字段一起标红
    var submitted by remember { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        loadOr(onSessionExpired, showMessage, "bill-form") {
            channels = repo.channels()
            if (isAdmin) accounts = repo.members()
            if (isAdmin) persons = repo.persons()
            payees = repo.payees()
        }
    }

    val amount = amountText.trim()
    val amountValid = Regex("^\\d{1,10}(\\.\\d{1,2})?$").matches(amount) && (amount.toDoubleOrNull() ?: 0.0) > 0
    val occurAt = DateUtil.at(occurDate, initHour, initMinute)

    // 各字段的错误，顺序和表单从上到下一致
    val personError = if (isAdmin && relatedMemberId == null && personText.isBlank()) "请选择或填写关联人" else null
    val channelError = if (channelId == null) "请选择渠道" else null
    val amountError = if (!amountValid) "请填写大于 0 的金额，最多两位小数" else null
    val repayPicked = repayDate
    val repayError = when {
        !isAdmin -> null
        repayPicked == null -> "请选择还款日期"
        repayPicked < occurDate -> "还款日期不能早于转账日期"
        else -> null
    }
    val remindPicked = if (isAdmin && remindOn) DateUtil.at(remindDate, remindHour, remindMinute) else null
    val remindError = if (remindPicked != null && remindPicked <= DateUtil.nowDateTimeString()) "提醒时间需晚于当前时间" else null
    val errors = listOfNotNull(if (isAdmin) personError else null, channelError, amountError, repayError, remindError)

    val dirty = personText.isNotEmpty() || relatedMemberId != null || channelId != null || amountText.isNotEmpty() ||
        uploader.items.isNotEmpty() || payeeText.isNotBlank() || occurDate != defaultDate || repayDate != null || remindOn

    /** 提醒时间回到「跟随还款时间」 */
    fun syncRemind() {
        val day = repayDate ?: DateUtil.today()
        val (h, m) = repayTimeOf(day, occurAt)
        remindDate = day
        remindHour = h
        remindMinute = m
    }

    fun requestClose() {
        if (dirty) showDiscard = true else onClose()
    }
    // 返回键：有内容先问，没内容直接关
    BackHandler { requestClose() }

    var submitting by remember { mutableStateOf(false) }

    fun submit() {
        if (submitting) return
        submitted = true
        if (errors.isNotEmpty()) {
            showMessage(if (errors.size == 1) errors.first() else "有 ${errors.size} 处还没填对，已标红")
            return
        }
        // 材料没传完 / 传失败了都不让保存：界面上明明有图，存下来却没有就说不清了
        uploader.blockedReason?.let {
            showMessage(it)
            return
        }
        scope.launch {
            submitting = true
            try {
                safeCall(setBusy, showMessage, onSessionExpired) {
                    val cid = channelId!!
                    // 材料选了就已经传好了
                    val images = uploader.uploaded
                    val payee = payeeText.trim().takeIf { it.isNotEmpty() }
                    if (isAdmin) {
                        repo.addBillDirect(
                            relatedMemberId, personText.trim(), cid, amount, occurAt,
                            repayAtOf(repayDate!!, occurAt), images, repayRemindAt = remindPicked, payee = payee,
                        )
                        onDone("已记一笔")
                    } else {
                        repo.submitBill(cid, amount, occurAt, images, payee)
                        onDone("已提交审核，通过后记入日历")
                    }
                }
            } finally {
                submitting = false
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            FormHeader(if (isAdmin) "记一笔" else "提交账单", onClose = { requestClose() })
            FormBody {
                if (isAdmin) {
                    PersonCombo(
                        accounts = accounts,
                        persons = persons,
                        text = personText,
                        selectedId = relatedMemberId,
                        expanded = personExpanded,
                        error = if (submitted) personError else null,
                        onTextChange = {
                            personText = it
                            relatedMemberId = null
                            personExpanded = true
                        },
                        onExpandedChange = { personExpanded = it },
                        onSelect = {
                            personText = it.displayName
                            relatedMemberId = it.id
                            personExpanded = false
                        },
                        onPickName = {
                            personText = it
                            relatedMemberId = null
                            personExpanded = false
                        },
                        onDelete = { person ->
                            scope.quietCall(showMessage, onSessionExpired) {
                                repo.removePersonSuggestion(person.id)
                                persons = persons.filterNot { it.id == person.id }
                            }
                        },
                    )
                }

                DropdownField(
                    "渠道", channels.map { it.id to it.name }, channelId,
                    onSelect = { channelId = it },
                    error = if (submitted) channelError else null,
                )

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("金额（元，最多两位小数）", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = AmountKeyboard,
                    isError = (submitted || amountText.isNotBlank()) && !amountValid,
                    supportingText = {
                        if ((submitted || amountText.isNotBlank()) && !amountValid) Text(amountError ?: "")
                    },
                )

                // 收款方：手输，选填。名单是输入过的，最近用过的在前；管理员能把某一笔从名单里删掉
                PayeeCombo(
                    payees = payees,
                    text = payeeText,
                    expanded = payeeExpanded,
                    onTextChange = {
                        payeeText = it
                        payeeExpanded = true
                    },
                    onExpandedChange = { payeeExpanded = it },
                    onPick = {
                        payeeText = it
                        payeeExpanded = false
                    },
                    onDelete = if (isAdmin) ({ payee ->
                        scope.quietCall(showMessage, onSessionExpired) {
                            repo.deletePayee(payee.id)
                            payees = payees.filterNot { it.id == payee.id }
                        }
                    }) else null,
                )

                // 账目只到日期：不选几点几分，也不放「今天 / 昨天」这类快捷项
                DateField(
                    "转账日期", occurDate, { occurDate = it },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (isAdmin) {
                    // 还款只到日期：几点几分没有意义，默认记在中午 12 点
                    DateField(
                        "还款日期", repayDate,
                        onChange = { date ->
                            repayDate = date
                            // 提醒没单独改过就跟着还款日期走
                            if (remindOn && !remindCustomized) syncRemind()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        error = if (submitted) repayError else null,
                    )
                    // 还款提醒平时收着（到还款时间会提醒一次），想另外加一次提醒时打开
                    RepayReminderPicker(
                        on = remindOn,
                        date = remindDate,
                        hour = remindHour,
                        minute = remindMinute,
                        onToggle = { turnOn ->
                            remindOn = turnOn
                            remindCustomized = false
                            if (turnOn) syncRemind()
                        },
                        onDate = {
                            remindDate = it
                            remindCustomized = true
                        },
                        onTime = { hour, minute ->
                            remindHour = hour
                            remindMinute = minute
                            remindCustomized = true
                        },
                        repayAt = { repayDate?.let { repayAtOf(it, occurAt) } },
                    )
                    FieldError(if (submitted) remindError else null)
                }

                FieldLabel("材料", optional = true)
                // 选了就上传：可以一次选多张，传成功了材料位上各有各的小图（可以点开看、可以撤掉）
                MaterialGrid(
                    repo = repo,
                    existing = emptyList(),
                    uploader = uploader,
                    onAdd = { pickImages() },
                    onRemoveExisting = {},
                )

                Button(onClick = { submit() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text(if (isAdmin) "保存" else "提交审核")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    DiscardConfirmDialog(show = showDiscard, onStay = { showDiscard = false }, onDiscard = onClose, what = "这笔账")
}

/** 报销单：报销事由、金额、日期，材料可以多张。提交后等管理员审核，通过后待结算 */
@Composable
fun AddExpenseScreen(
    repo: OneRepository,
    onClose: () -> Unit,
    onDone: (String) -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    /** 日历上选中的那一天：先点格子再报销，日期默认就是它 */
    initialDate: LocalDate? = null,
) {
    var title by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    val defaultDate = remember(initialDate) { initialDate ?: DateUtil.today() }
    var date by remember { mutableStateOf(defaultDate) }
    var submitted by remember { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    val uploader = rememberMaterialUploader(repo, showMessage, onSessionExpired)
    val pickImages = rememberMultiImagePicker(maxItems = MAX_MATERIALS) { picks ->
        uploader.add(picks, already = 0)
    }
    val scope = rememberCoroutineScope()
    val initHour = remember { currentHour() }
    val initMinute = remember { currentMinute() }
    val amount = amountText.trim()
    val amountValid = Regex("^\\d{1,8}(\\.\\d{1,2})?$").matches(amount) && (amount.toDoubleOrNull() ?: 0.0) > 0
    val titleError = if (title.isBlank()) "请填写报销事由" else null
    val amountError = if (!amountValid) "请填写大于 0 的金额（上限 99999999.99，最多两位小数）" else null
    val dirty = title.isNotBlank() || amountText.isNotEmpty() || uploader.items.isNotEmpty() || date != defaultDate

    fun requestClose() {
        if (dirty) showDiscard = true else onClose()
    }
    BackHandler { requestClose() }

    var submitting by remember { mutableStateOf(false) }

    fun submit() {
        if (submitting) return
        submitted = true
        val errors = listOfNotNull(titleError, amountError)
        if (errors.isNotEmpty()) {
            showMessage(if (errors.size == 1) errors.first() else "有 ${errors.size} 处还没填对")
            return
        }
        uploader.blockedReason?.let { showMessage(it); return }
        scope.launch {
            submitting = true
            try {
                safeCall(setBusy, showMessage, onSessionExpired) {
                    repo.submitExpense(title.trim(), amount, DateUtil.at(date, initHour, initMinute), uploader.uploaded)
                    onDone("报销单已提交，等待审核")
                }
            } finally {
                submitting = false
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            FormHeader("费用报销", onClose = { requestClose() })
            FormBody {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(64) },
                    label = { Text("报销事由", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    placeholder = { Text("比如打车、餐费、办公用品", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = submitted && titleError != null,
                    supportingText = { if (submitted && titleError != null) Text(titleError) },
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("金额（元，最多两位小数）", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = AmountKeyboard,
                    isError = (submitted || amountText.isNotBlank()) && !amountValid,
                    supportingText = {
                        if ((submitted || amountText.isNotBlank()) && !amountValid) Text(amountError ?: "")
                    },
                )
                DateField("日期", date, { date = it }, Modifier.fillMaxWidth())
                FieldLabel("材料", optional = true)
                MaterialGrid(
                    repo = repo,
                    existing = emptyList(),
                    uploader = uploader,
                    onAdd = { pickImages() },
                    onRemoveExisting = {},
                )
                Button(onClick = { submit() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("提交审核")
                }
                // 提交之后的去向说清楚，免得以为提交了就完事
                Text(
                    "提交后由管理员审核，通过后进入待结算",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }
    DiscardConfirmDialog(show = showDiscard, onStay = { showDiscard = false }, onDiscard = onClose, what = "这张报销单")
}
