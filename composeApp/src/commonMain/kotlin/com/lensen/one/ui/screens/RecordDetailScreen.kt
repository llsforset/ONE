package com.lensen.one.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lensen.one.data.MemberBrief
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.PersonSuggestion
import com.lensen.one.data.PresetView
import com.lensen.one.data.RecordView
import com.lensen.one.data.UpdateBillBody
import com.lensen.one.data.rememberImagePicker
import com.lensen.one.ui.AmountKeyboard
import com.lensen.one.ui.BackHandler
import com.lensen.one.ui.DateField
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.DiscardConfirmDialog
import com.lensen.one.ui.DropdownField
import com.lensen.one.ui.FieldError
import com.lensen.one.ui.OnePalette
import com.lensen.one.ui.PayeeCombo
import com.lensen.one.ui.PersonCombo
import com.lensen.one.ui.RepaymentBadge
import com.lensen.one.ui.SettlementBadge
import com.lensen.one.ui.StatusBadge
import com.lensen.one.ui.TagText
import com.lensen.one.ui.TypeBadge
import com.lensen.one.ui.formatMoney
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.occurrenceOf
import com.lensen.one.ui.repeatLabel
import com.lensen.one.data.PayeeView

import com.lensen.one.ui.quietCall

import com.lensen.one.ui.safeCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.roundToLong

/**
 * 从哪个条目点进来。一笔账在转账日、还款日各有一个条目，底下是同一条记录，
 * 两个条目各带一个互相独立的状态
 */
enum class BillEntry {
    /** 转账日条目：渠道、金额、转账时间、材料 + 结算状态（未结算 / 已结算） */
    TRANSFER,

    /** 还款日条目：还款日期、还款提醒 + 还款状态（未还款 / 已还款） */
    REPAY,
}

/**
 * 条目详情：日历「详情条目」、审核页、「我的提交」里的卡片点开进来。
 * - 账单：成员、以及还没生效（待审核/已驳回）的账单只读；管理员打开已审核的账单可以直接改。
 *   转账日条目和还款日条目相互独立：转账条目管渠道、金额、转账时间、材料和结算状态，
 *   还款条目管还款日期、还款提醒和还款状态；页面底部可以互相跳到另一个条目
 * - 待办：可以标记这一次完成 / 取消完成、编辑、删除
 * - 删除：创建者本人和管理员可以删（账单和待办），删之前确认
 */
@Composable
fun RecordDetailScreen(
    repo: OneRepository,
    member: MemberInfo,
    recordId: Long,
    entry: BillEntry = BillEntry.TRANSFER,
    /** 待办「哪一天的那一次」：重复待办从日历点进来时是某一次，不是整串的第一天 */
    occurrenceDate: String? = null,
    onClose: () -> Unit,
    onChanged: () -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onEditTodo: (RecordView) -> Unit = {},
    /** 去同一笔账的另一个条目（转账日 ⇄ 还款日） */
    onSwitchEntry: (BillEntry) -> Unit = {},
) {
    /** 服务端返回的原记录 */
    var base by remember { mutableStateOf<RecordView?>(null) }
    /** 实际展示的那一次（非重复待办 = base） */
    var record by remember { mutableStateOf<RecordView?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var loadTick by remember { mutableIntStateOf(0) }
    var showDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun applyBase(loaded: RecordView?) {
        base = loaded
        record = loaded?.let { r ->
            val date = occurrenceDate?.let { DateUtil.dateOf(it) }
            if (date != null) occurrenceOf(r, date) ?: r else r
        }
    }

    LaunchedEffect(recordId, loadTick) {
        loadFailed = false
        val loaded = loadOr(onSessionExpired, showMessage, "record-detail") { repo.record(recordId) }
        applyBase(loaded)
        loadFailed = loaded == null
    }

    val r = record
    val b = base
    val isAdmin = member.role == "ADMIN"
    // 创建者本人和管理员可以删
    val canDelete = b != null && (isAdmin || b.submittedByMemberId == member.id)
    val isRepeatingTodo = b?.type == "TODO" && b.repeat != "NONE"

    fun delete() {
        val target = b ?: return
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                repo.deleteRecord(target.id)
                showMessage(if (target.type == "TODO") "待办已删除" else "账单已删除")
                showDelete = false
                onChanged()
                onClose()
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            FormHeader(
                if (r?.type == "TODO") "待办详情" else "账目详情",
                onClose = onClose,
                trailing = if (canDelete) {
                    {
                        IconButton(onClick = { showDelete = true }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                } else null,
            )
            when {
                r == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (loadFailed) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("加载失败", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { loadTick++ }) { Text("重试") }
                        }
                    } else {
                        CircularProgressIndicator()
                    }
                }
                r.type == "TODO" -> TodoDetail(
                    record = r,
                    onToggleDone = {
                        val target = b ?: return@TodoDetail
                        val date = r.occurAt?.take(10) ?: return@TodoDetail
                        val done = !r.doneDates.contains(date)
                        scope.launch {
                            safeCall(setBusy, showMessage, onSessionExpired) {
                                val updated = repo.setTodoDone(target.id, date, done)
                                applyBase(target.copy(doneDates = updated.doneDates))
                                showMessage(if (done) "已完成" else "已改回未完成")
                                onChanged()
                            }
                        }
                    },
                    onEdit = { b?.let(onEditTodo) },
                )
                else -> BillDetail(
                    repo = repo,
                    record = r,
                    entry = entry,
                    editable = isAdmin && r.status == "APPROVED",
                    onClose = onClose,
                    // 保存成功就收回去，回到点开它的那个列表（保存成功的提示在外层照样看得见）
                    onSaved = { updated ->
                        base = updated
                        record = updated
                        onChanged()
                        onClose()
                    },
                    onSwitchEntry = onSwitchEntry,
                    setBusy = setBusy,
                    showMessage = showMessage,
                    onSessionExpired = onSessionExpired,
                )
            }
        }
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(if (isRepeatingTodo) "删除这个待办？" else "删除这条记录？") },
            text = {
                Text(
                    when {
                        isRepeatingTodo -> "这是重复待办，删除后以后每一次也会一起消失，无法恢复。"
                        b?.type == "TODO" -> "删除后无法恢复。"
                        else -> "账单和它的材料截图会一并删除，无法恢复。"
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = { delete() }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun DetailColumn(content: @Composable () -> Unit) {
    Column(
        // 键盘弹出时视口让到键盘上方，内容放不下可以滚
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

/** 标签 + 值 一行 */
@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(88.dp),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

// ------------------------------ 待办 ------------------------------

@Composable
private fun TodoDetail(record: RecordView, onToggleDone: () -> Unit, onEdit: () -> Unit) {
    val done = record.doneDates.contains(record.occurAt?.take(10))
    DetailColumn {
        Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TypeBadge(record.type)
                    if (record.repeat != "NONE") TagText("重复 · ${repeatLabel(record.repeat)}", OnePalette.colors.todo)
                    if (done) TagText("已完成", OnePalette.colors.billSettled) else if (record.isFuture) TagText("未开始", OnePalette.colors.todo)
                }
                Text(
                    record.title ?: "待办",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                )
                record.remark?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        DetailRow("开始时间", record.occurAt?.take(16) ?: "")
        record.endAt?.let { DetailRow("结束时间", it.take(16)) }
        record.remindAt?.let { DetailRow("提醒时间", it.take(16)) }
        if (record.repeat != "NONE") DetailRow("重复", repeatLabel(record.repeat))
        record.note?.let { DetailRow("备注", it) }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onToggleDone, modifier = Modifier.weight(1f).height(48.dp)) {
                Text(if (done) "取消完成" else "标记完成")
            }
            OutlinedButton(onClick = onEdit, modifier = Modifier.weight(1f).height(48.dp)) { Text("编辑") }
        }
    }
}

// ------------------------------ 账单 ------------------------------

/**
 * 账单详情按条目分两个视图，各管各的：
 * - 转账日条目：渠道、金额、收款方、转账时间、材料 + 结算状态（未结算 / 已结算）
 * - 还款日条目：还款日期、还款提醒 + 还款状态（未还款 / 已还款）
 * 材料截图两个条目都能看（换材料在转账日条目），全屏看的时候可以存到相册。
 * 成员、以及还没生效（待审核/已驳回）的账单只能看；管理员打开已审核的账单可以直接改。
 */
@Composable
private fun BillDetail(
    repo: OneRepository,
    record: RecordView,
    entry: BillEntry,
    editable: Boolean,
    onClose: () -> Unit,
    onSaved: (RecordView) -> Unit,
    onSwitchEntry: (BillEntry) -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    if (entry == BillEntry.REPAY) {
        if (editable) {
            RepayEditForm(repo, record, onClose, onSaved, onSwitchEntry, setBusy, showMessage, onSessionExpired)
        } else {
            RepayReadOnly(repo, record, onSwitchEntry)
        }
    } else {
        if (editable) {
            TransferEditForm(repo, record, onClose, onSaved, onSwitchEntry, setBusy, showMessage, onSessionExpired)
        } else {
            TransferReadOnly(repo, record, onSwitchEntry)
        }
    }
}

/** 头部卡片：这笔账是谁的、多少钱、什么渠道；右上角是这个条目自己的状态 */
@Composable
private fun BillHead(
    record: RecordView,
    showSettlement: Boolean = false,
    settlement: String? = null,
    showRepayment: Boolean = false,
    repayment: String? = null,
    showStatus: Boolean = true,
) {
    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TypeBadge(record.type)
                if (record.channelName.isNotBlank() && record.channelName != "-") {
                    TagText(record.channelName, MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.weight(1f))
                if (showSettlement) SettlementBadge(settlement ?: record.settlement)
                if (showRepayment) RepaymentBadge(repayment ?: record.repayment)
                if (showStatus) StatusBadge(record.status)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    record.personName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                Text("¥${formatMoney(record.amount)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** 去同一笔账的另一个条目 */
@Composable
private fun EntrySwitch(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(label)
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp))
    }
}

/** 转账日条目（只读）：成员、以及待审核/已驳回的账单 */
@Composable
private fun TransferReadOnly(
    repo: OneRepository,
    record: RecordView,
    onSwitchEntry: (BillEntry) -> Unit,
) {
    DetailColumn {
        BillHead(record, showSettlement = true)
        DetailRow("转账日期", record.occurAt?.take(10) ?: "待审核确定")
        DetailRow("收款方", record.payee ?: "无")
        DetailRow("提交人", record.submittedByName)
        record.createdAt?.let { DetailRow("提交时间", it.take(16)) }
        record.approvedByName?.let { DetailRow("审核人", it) }
        record.rejectReason?.let {
            Text("驳回原因：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        record.imagePath?.let {
            FieldLabel("材料")
            RecordImage(repo, record.id, it)
        }
        // 成员端拿不到还款时间，也就没有还款日条目
        if (record.repayAt != null) EntrySwitch("查看还款日条目") { onSwitchEntry(BillEntry.REPAY) }
    }
}

/** 还款日条目（只读）：待审核/已驳回的账单，内容只有还款日期、还款提醒、还款状态 */
@Composable
private fun RepayReadOnly(repo: OneRepository, record: RecordView, onSwitchEntry: (BillEntry) -> Unit) {
    DetailColumn {
        BillHead(record, showRepayment = true)
        DetailRow("还款日期", record.repayAt?.take(10) ?: "待审核确定")
        record.repayRemindAt?.let { DetailRow("还款提醒", it.take(16)) }
        DetailRow("转账日期", record.occurAt?.take(10) ?: "")
        DetailRow("收款方", record.payee ?: "无")
        record.rejectReason?.let {
            Text("驳回原因：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        // 材料截图在还款日条目上也能看
        record.imagePath?.let {
            FieldLabel("材料")
            RecordImage(repo, record.id, it)
        }
        EntrySwitch("查看转账日条目") { onSwitchEntry(BillEntry.TRANSFER) }
    }
}

/** 转账日条目的修改表单状态：从账单当前值初始化 */
private class TransferForm(record: RecordView) {
    private val occur = record.occurAt ?: DateUtil.nowDateTimeString()
    var channelId by mutableStateOf(record.channelId)
    var amount by mutableStateOf(formatMoney(record.amount))
    var occurDate by mutableStateOf(LocalDate.parse(occur.take(10)))

    /** 账目只到日期：时刻不让人改，保存时原样带着 */
    val occurTime = occur.substring(11)
    /** 关联人：文本框里的名字 + 选中的账号（null = 没选账号，按手写姓名算）。从账单当前值开始 */
    var personText by mutableStateOf(record.personName.takeUnless { it == "-" } ?: "")
    var personMemberId by mutableStateOf(record.personMemberId)
    var personExpanded by mutableStateOf(false)
    /** 收款方：手输，选填；从账单当前值开始（没填过就是空） */
    var payeeText by mutableStateOf(record.payee ?: "")
    var payeeExpanded by mutableStateOf(false)

    /** 要发给服务端的「改关联人」：选了别的账号，或者（没选账号时）手写的名字和原来不一样；都没发生就是两个 null */
    fun personChange(record: RecordView): Pair<Long?, String?> =
        personMemberId?.takeIf { it != record.personMemberId } to
            personText.trim().takeIf { personMemberId == null && it.isNotEmpty() && it != record.personName }
    /** 结算状态属于转账日条目 */
    var settled by mutableStateOf(record.settlement == "SETTLED")
    /** 新选的材料：选了就上传。newBytes 是本机那份（显示小图用），newUpload 是上传后的路径 */
    var newBytes by mutableStateOf<ByteArray?>(null)
    var newMime by mutableStateOf<String?>(null)
    var newName by mutableStateOf<String?>(null)
    var newUpload by mutableStateOf<String?>(null)
    var uploadState by mutableStateOf(UploadState.NONE)
    /** 把原来的材料撤掉了 */
    var removed by mutableStateOf(false)

    /** 和账单当前值比有没有变（决定关闭时要不要问「放弃改动」） */
    fun differsFrom(record: RecordView, amountValid: Boolean): Boolean {
        // 金额合法、而且按分比和原来一样，才算没改；填得不合法也算有改动，关闭时照常提醒
        val amountChanged = !amountValid ||
            (amount.trim().toDoubleOrNull()?.let { (it * 100).roundToLong() } ?: -1L) != (record.amount * 100).roundToLong()
        // 服务端的时间都是 yyyy-MM-dd HH:mm:ss，两边用同一种格式比
        val occurChanged = DateUtil.at(occurDate).take(10) + " " + occurTime != record.occurAt
        val (member, name) = personChange(record)
        return channelId != record.channelId || amountChanged || occurChanged ||
            settled != (record.settlement == "SETTLED") || newBytes != null || removed ||
            payeeText.trim() != (record.payee ?: "") || member != null || name != null
    }
}

/**
 * 转账日条目（管理员）：直接就是修改表单——关联人、渠道、金额、收款方、转账日期、材料、结算状态，改完点「保存」。
 * 还款日期、还款提醒、还款状态属于还款日条目，不在这里。校验是行内的；材料是选了就上传。
 * 改关联人改的是「这个人物名下的所有账单」（同一个人的账一起走），名下不止一笔时先弹窗说清楚。
 */
@Composable
private fun TransferEditForm(
    repo: OneRepository,
    record: RecordView,
    onClose: () -> Unit,
    onSaved: (RecordView) -> Unit,
    onSwitchEntry: (BillEntry) -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    var form by remember(record.id) { mutableStateOf(TransferForm(record)) }
    var channels by remember { mutableStateOf<List<PresetView>>(emptyList()) }
    var accounts by remember { mutableStateOf<List<MemberBrief>>(emptyList()) }
    /** 这个团队里已经有名字的关联人，给下拉预选用 */
    var persons by remember { mutableStateOf<List<PersonSuggestion>>(emptyList()) }
    /** 收款方名单（最近用过的在前） */
    var payees by remember { mutableStateOf<List<PayeeView>>(emptyList()) }
    var submitted by remember { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    /** 改了关联人、而且这个人物名下不止一笔：保存前先确认（会一起改） */
    var showPersonConfirm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val pickImage = rememberImagePicker { bytes, mime, name ->
        form.newBytes = bytes
        form.newMime = mime
        form.newName = name
        form.newUpload = null
        form.uploadState = UploadState.UPLOADING
        form.removed = false
        scope.launch {
            // 不盖全屏的转圈：材料位自己的小图上有进度
            safeCall(setBusy = {}, showMessage, onSessionExpired) {
                form.newUpload = repo.uploadImage(bytes, name ?: "shot.png", mime ?: "image/png").path
            }
            form.uploadState = if (form.newUpload == null) UploadState.FAILED else UploadState.DONE
        }
    }

    LaunchedEffect(record.id) {
        loadOr(onSessionExpired, showMessage, "bill-detail") {
            channels = repo.channels()
            accounts = repo.members()
            persons = repo.persons()
            payees = repo.payees()
        }
    }

    val amountText = form.amount.trim()
    val amountValid = Regex("^\\d{1,10}(\\.\\d{1,2})?$").matches(amountText) && (amountText.toDoubleOrNull() ?: 0.0) > 0
    val occurAt = DateUtil.at(form.occurDate).take(10) + " " + form.occurTime
    val dirty = form.differsFrom(record, amountValid)
    val (personMember, personTyped) = form.personChange(record)
    val personChanged = personMember != null || personTyped != null
    // 改完之后这个人叫什么（确认弹窗里用）
    val newPersonName = if (personMember != null) accounts.firstOrNull { it.id == personMember }?.displayName ?: "所选账号" else personTyped ?: record.personName

    // 各字段的错误，顺序和表单从上到下一致
    val personError = if (form.personMemberId == null && form.personText.isBlank()) "请选择或填写关联人" else null
    val channelError = if (form.channelId == null) "请选择渠道" else null
    val amountError = if (!amountValid) "请填写大于 0 的金额，最多两位小数" else null
    val errors = listOfNotNull(personError, channelError, amountError)

    // 返回键：有未保存的改动先问，没有就直接关（交给外层关闭页面）
    BackHandler(enabled = dirty) { showDiscard = true }

    fun performSave() {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                val cid = form.channelId!!
                // 材料选了就已经传好了
                val uploaded = form.newUpload
                // 收款方：空串 = 清掉；和原来一样就不传
                val payee = form.payeeText.trim().takeIf { it != (record.payee ?: "") }
                val settlement = if (form.settled) "SETTLED" else "UNSETTLED"
                // 只传这个条目管得到、而且真的改了的字段
                val body = UpdateBillBody(
                    channelId = cid.takeIf { it != record.channelId },
                    amount = amountText.takeIf { form.amount.trim() != formatMoney(record.amount) },
                    occurAt = occurAt.takeIf { it != record.occurAt },
                    settlement = settlement.takeIf { it != record.settlement },
                    // 另一个状态原样带上：服务端据此区分新旧版 App，只传结算的话会按老语义把还款一起改了
                    repayment = record.repayment,
                    imagePath = uploaded,
                    removeImage = (form.removed && uploaded == null).takeIf { it },
                    // 改关联人：服务端会把这个人物名下的所有账单一起改
                    relatedMemberId = personMember,
                    personName = personTyped,
                    payee = payee,
                )
                val changed = listOf(
                    body.channelId, body.amount, body.occurAt, body.settlement, body.imagePath, body.relatedMemberId, body.personName, body.payee,
                ).any { it != null } || body.removeImage == true
                if (!changed) {
                    showMessage("没有改动")
                    return@safeCall
                }
                val updated = repo.updateBill(record.id, body)
                showMessage(if (personChanged && record.personRecordCount > 1) "已保存，${record.personRecordCount} 笔账单的关联人一起改了" else "已保存")
                onSaved(updated)
            }
        }
    }

    fun save() {
        submitted = true
        if (errors.isNotEmpty()) {
            showMessage(if (errors.size == 1) errors.first() else "有 ${errors.size} 处还没填对，已标红")
            return
        }
        // 材料没传完 / 传失败了都不让保存：界面上明明有张图，存下来却没有就说不清了
        if (form.uploadState == UploadState.UPLOADING) {
            showMessage("材料还在上传，稍等一下再保存")
            return
        }
        if (form.uploadState == UploadState.FAILED) {
            showMessage("材料上传失败，换一张或者撤掉它再保存")
            return
        }
        // 这个关联人名下不止一笔：它们会一起改，先说清楚
        if (personChanged && record.personRecordCount > 1) {
            showPersonConfirm = true
            return
        }
        performSave()
    }

    val picked = form.newBytes
    val hasMaterial = record.imagePath != null && !form.removed

    DetailColumn {
        // 这笔账现在是谁的、多少钱（关联人在下面改）
        BillHead(
            record,
            showSettlement = true,
            settlement = if (form.settled) "SETTLED" else "UNSETTLED",
        )

        // 关联人可以改：选别的账号，或者手写姓名。改的是这个人物名下的所有账单，不止这一笔
        PersonCombo(
            accounts = accounts,
            persons = persons,
            text = form.personText,
            selectedId = form.personMemberId,
            expanded = form.personExpanded,
            error = if (submitted) personError else null,
            onTextChange = {
                form.personText = it
                form.personMemberId = null
                form.personExpanded = true
            },
            onExpandedChange = { form.personExpanded = it },
            onSelect = {
                form.personText = it.displayName
                form.personMemberId = it.id
                form.personExpanded = false
            },
            onPickName = {
                form.personText = it
                form.personMemberId = null
                form.personExpanded = false
            },
            onDelete = { person ->
                scope.quietCall(showMessage, onSessionExpired) {
                    repo.removePersonSuggestion(person.id)
                    persons = persons.filterNot { it.id == person.id }
                }
            },
        )
        if (personChanged && record.personRecordCount > 1) {
            Text(
                "「${record.personName}」名下共 ${record.personRecordCount} 笔账单，保存后会一起改成「$newPersonName」",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        DropdownField(
            "渠道", channels.map { it.id to it.name }, form.channelId,
            onSelect = { form.channelId = it },
            error = if (submitted) channelError else null,
        )

        OutlinedTextField(
            value = form.amount,
            onValueChange = { form.amount = it },
            label = { Text("金额（元，最多两位小数）") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = AmountKeyboard,
            isError = (submitted || amountText.isNotEmpty()) && !amountValid,
            supportingText = {
                if ((submitted || amountText.isNotEmpty()) && !amountValid) Text(amountError ?: "")
            },
        )

        // 账目只到日期：不选几点几分
        DateField("转账日期", form.occurDate, { form.occurDate = it }, Modifier.fillMaxWidth())

        // 收款方：手输，选填。名单是输入过的，最近用过的在前；行尾的 × 把它从名单里删掉
        PayeeCombo(
            payees = payees,
            text = form.payeeText,
            expanded = form.payeeExpanded,
            onTextChange = {
                form.payeeText = it
                form.payeeExpanded = true
            },
            onExpandedChange = { form.payeeExpanded = it },
            onPick = {
                form.payeeText = it
                form.payeeExpanded = false
            },
            onDelete = { payee ->
                scope.quietCall(showMessage, onSessionExpired) {
                    repo.deletePayee(payee.id)
                    payees = payees.filterNot { it.id == payee.id }
                }
            },
        )
        Text("结算状态", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = form.settled, onClick = { form.settled = true }, label = { Text("已结算") })
            FilterChip(selected = !form.settled, onClick = { form.settled = false }, label = { Text("未结算") })
        }

        FieldLabel("材料", optional = true)
        if (picked != null) {
            // 新选的材料：选了就上传，传成功了材料位上是小图；撤掉就回到原来的材料
            MaterialPicker(
                bytes = picked,
                path = form.newUpload,
                state = form.uploadState,
                onPick = { pickImage() },
                onRemove = {
                    form.newBytes = null
                    form.newUpload = null
                    form.uploadState = UploadState.NONE
                },
            )
        } else {
            if (hasMaterial) RecordImage(repo, record.id, record.imagePath)
            else Text("无", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { pickImage() }) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (hasMaterial) "更换材料" else "选择材料")
                }
                if (hasMaterial) {
                    TextButton(onClick = { form.removed = true }) { Text("移除", color = MaterialTheme.colorScheme.error) }
                }
            }
        }

        Button(onClick = { save() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Text("保存")
        }
        EntrySwitch("查看还款日条目") { onSwitchEntry(BillEntry.REPAY) }
        Spacer(Modifier.height(24.dp))
    }

    DiscardConfirmDialog(show = showDiscard, onStay = { showDiscard = false }, onDiscard = onClose, what = "这次修改")

    if (showPersonConfirm) {
        AlertDialog(
            onDismissRequest = { showPersonConfirm = false },
            title = { Text("关联人一起改？") },
            text = {
                Text("「${record.personName}」名下共有 ${record.personRecordCount} 笔账单，关联人都会一起改成「$newPersonName」。")
            },
            confirmButton = {
                TextButton(onClick = {
                    showPersonConfirm = false
                    performSave()
                }) { Text("一起改") }
            },
            dismissButton = { TextButton(onClick = { showPersonConfirm = false }) { Text("取消") } },
        )
    }
}

/** 还款日条目的修改表单状态：从账单当前值初始化 */
private class RepayForm(record: RecordView) {
    var repayDate by mutableStateOf(record.repayAt?.let { LocalDate.parse(it.take(10)) })
    // 还款提醒：没单独设过 = 关（只到还款时间提醒一次）；打开后默认跟随还款时间（这时和关着一样只提醒一次），改过时间才另外多提醒一次
    var remindOn by mutableStateOf(record.repayRemindAt != null)
    var remindCustomized by mutableStateOf(false)
    var remindDate by mutableStateOf(
        record.repayRemindAt?.let { LocalDate.parse(it.take(10)) } ?: repayDate ?: DateUtil.today(),
    )
    var remindHour by mutableIntStateOf(record.repayRemindAt?.substring(11, 13)?.toInt() ?: 12)
    var remindMinute by mutableIntStateOf(record.repayRemindAt?.substring(14, 16)?.toInt() ?: 0)
    /** 还款状态属于还款日条目 */
    var repaid by mutableStateOf(record.repayment == "REPAID")

    /** 和账单当前值比有没有变；remindPicked = 当前选的提醒时间（没打开提醒就是 null） */
    fun differsFrom(record: RecordView, remindPicked: String?): Boolean {
        val repayChanged = repayDate?.toString() != record.repayAt?.take(10)
        val remindChanged = remindOn && remindPicked != record.repayRemindAt
        val remindToggled = remindOn != (record.repayRemindAt != null)
        return repayChanged || remindChanged || remindToggled || repaid != (record.repayment == "REPAID")
    }
}

/**
 * 还款日条目（管理员）：还款日期、还款提醒、还款状态，改完点「保存」。
 * 渠道、金额、转账时间、材料、结算状态属于转账日条目，不在这里。
 */
@Composable
private fun RepayEditForm(
    repo: OneRepository,
    record: RecordView,
    onClose: () -> Unit,
    onSaved: (RecordView) -> Unit,
    onSwitchEntry: (BillEntry) -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    var form by remember(record.id) { mutableStateOf(RepayForm(record)) }
    var submitted by remember { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val occurAt = record.occurAt ?: DateUtil.nowDateTimeString()

    val repayPicked = form.repayDate
    val repayError = when {
        repayPicked == null -> "请选择还款日期"
        repayPicked.toString() < occurAt.take(10) -> "还款日期不能早于转账日期"
        else -> null
    }
    val remindPicked = if (form.remindOn) DateUtil.at(form.remindDate, form.remindHour, form.remindMinute) else null
    val remindError = if (remindPicked != null && remindPicked <= DateUtil.nowDateTimeString()) "提醒时间需晚于当前时间" else null
    val dirty = form.differsFrom(record, remindPicked)
    val errors = listOfNotNull(repayError, remindError)

    /** 提醒时间回到「跟随还款时间」 */
    fun syncRemind() {
        val day = form.repayDate ?: DateUtil.today()
        val (h, m) = repayTimeOf(day, occurAt)
        form.remindDate = day
        form.remindHour = h
        form.remindMinute = m
    }

    // 返回键：有未保存的改动先问，没有就直接关（交给外层关闭页面）
    BackHandler(enabled = dirty) { showDiscard = true }

    fun save() {
        submitted = true
        if (errors.isNotEmpty()) {
            showMessage(if (errors.size == 1) errors.first() else "有 ${errors.size} 处还没填对，已标红")
            return
        }
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                // 还款只到日期：日期没动就原样保留已存的时刻（早期数据的还款时刻可能不是中午），
                // 改了日期（或新的转账时间晚于它）才回到默认的中午 / 转账时刻
                val repayAt = repayPicked?.let { date ->
                    val kept = record.repayAt
                    if (kept != null && kept.take(10) == date.toString() && kept >= occurAt) kept else repayAtOf(date, occurAt)
                } ?: occurAt
                val status = if (form.repaid) "REPAID" else "UNPAID"
                // 只传这个条目管得到、而且真的改了的字段
                val body = UpdateBillBody(
                    repayAt = repayAt.takeIf { it != record.repayAt },
                    repayRemindAt = remindPicked?.takeIf { it != record.repayRemindAt },
                    clearRepayRemind = (!form.remindOn && record.repayRemindAt != null).takeIf { it },
                    repayment = status.takeIf { it != record.repayment },
                    // 另一个状态原样带上：服务端据此区分新旧版 App
                    settlement = record.settlement,
                )
                val changed = body.repayAt != null || body.repayRemindAt != null || body.clearRepayRemind == true ||
                    body.repayment != null
                if (!changed) {
                    showMessage("没有改动")
                    return@safeCall
                }
                val updated = repo.updateBill(record.id, body)
                showMessage("已保存")
                onSaved(updated)
            }
        }
    }

    DetailColumn {
        // 这笔账是谁的、多少钱：只读，改这些要去转账日条目
        BillHead(
            record,
            showRepayment = true,
            repayment = if (form.repaid) "REPAID" else "UNPAID",
        )

        DateField(
            "还款日期", form.repayDate,
            onChange = { date ->
                form.repayDate = date
                // 提醒没单独改过就跟着还款日期走
                if (form.remindOn && !form.remindCustomized) syncRemind()
            },
            modifier = Modifier.fillMaxWidth(),
            error = if (submitted) repayError else null,
        )

        // 到还款时间本来会提醒一次；想另外加一次提醒（提前或推后）在这里单独设
        RepayReminderPicker(
            on = form.remindOn,
            date = form.remindDate,
            hour = form.remindHour,
            minute = form.remindMinute,
            onToggle = { turnOn ->
                form.remindOn = turnOn
                form.remindCustomized = false
                if (turnOn) syncRemind()
            },
            onDate = {
                form.remindDate = it
                form.remindCustomized = true
            },
            onTime = { hour, minute ->
                form.remindHour = hour
                form.remindMinute = minute
                form.remindCustomized = true
            },
            repayAt = { form.repayDate?.let { repayAtOf(it, occurAt) } },
        )
        FieldError(if (submitted) remindError else null)

        Text("还款状态", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = form.repaid, onClick = { form.repaid = true }, label = { Text("已还款") })
            FilterChip(selected = !form.repaid, onClick = { form.repaid = false }, label = { Text("未还款") })
        }

        // 收款方记在转账日条目上，这里只是给人看一眼；材料截图在还款日条目上也能看（换材料要去转账日条目）
        DetailRow("收款方", record.payee ?: "无")
        record.imagePath?.let {
            FieldLabel("材料")
            RecordImage(repo, record.id, it)
        }

        Button(onClick = { save() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Text("保存")
        }
        EntrySwitch("查看转账日条目") { onSwitchEntry(BillEntry.TRANSFER) }
        Spacer(Modifier.height(24.dp))
    }

    DiscardConfirmDialog(show = showDiscard, onStay = { showDiscard = false }, onDiscard = onClose, what = "这次修改")
}

// ------------------------------ 材料 ------------------------------

/** 已上传的材料：按账目取图，材料换了（路径变了）重新取 */
@Composable
private fun RecordImage(repo: OneRepository, recordId: Long, imagePath: String?) {
    var bitmap by remember(imagePath) { mutableStateOf<ImageBitmap?>(null) }
    /** 原始字节留着：全屏看的时候「保存到相册」用它 */
    var bytes by remember(imagePath) { mutableStateOf<ByteArray?>(null) }
    var failed by remember(imagePath) { mutableStateOf(false) }
    LaunchedEffect(recordId, imagePath) {
        failed = false
        try {
            val loaded = repo.fetchRecordImage(recordId)
            bitmap = decodeImage(loaded)
            failed = bitmap == null
            bytes = loaded.takeIf { bitmap != null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
        }
    }
    ImageSlot(bitmap, failed, bytes, bytes?.let { savedImageName(recordId, it) } ?: "")
}

/** 材料缩略图：点开全屏看 */
@Composable
private fun ImageSlot(bitmap: ImageBitmap?, failed: Boolean, bytes: ByteArray?, fileName: String) {
    var viewing by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp, max = 400.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        when {
            bitmap != null -> {
                // 竖图（手机截图）限高留边，其余按原比例铺满宽度
                val tall = bitmap.width.toFloat() / bitmap.height < 0.8f
                Image(
                    bitmap = bitmap,
                    contentDescription = "材料",
                    contentScale = ContentScale.Fit,
                    modifier = (if (tall) Modifier.fillMaxWidth().height(400.dp) else Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height))
                        .clickable { viewing = true },
                )
            }
            failed -> Text("材料加载失败", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> CircularProgressIndicator(modifier = Modifier.size(24.dp))
        }
    }
    val shown = bitmap
    // 全屏看：底部有「保存到相册」
    if (viewing && shown != null) {
        FullScreenImage(shown, bytes, fileName, onDismiss = { viewing = false })
    }
}
