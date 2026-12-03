package com.lensen.one.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.PresetView
import com.lensen.one.data.RecordView
import com.lensen.one.data.UpdateBillBody
import com.lensen.one.data.rememberImagePicker
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.DropdownField
import com.lensen.one.ui.OnePalette
import com.lensen.one.ui.SettlementBadge
import com.lensen.one.ui.StatusBadge
import com.lensen.one.ui.TagText
import com.lensen.one.ui.TypeBadge
import com.lensen.one.ui.formatMoney
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.roundToLong

/** 从哪个条目点进来：转账日条目 / 还款日条目 / 转账与还款同一天的合并条目（审核页进来看全部） */
enum class BillEntry { TRANSFER, REPAY, BOTH }

/**
 * 条目详情：日历「详情条目」、审核页、「我的提交」里的卡片点开进来。
 * - 账单：成员、以及还没生效（待审核/已驳回）的账单只读；管理员打开已审核的账单可以直接改。
 *   转账日条目和还款日条目各管各的：转账条目只有渠道、金额、转账时间、材料，不显示也改不了结算状态；
 *   还款条目只有还款时间、还款提醒、结算状态。结算状态只在这里改
 * - 待办：只读
 */
@Composable
fun RecordDetailScreen(
    repo: OneRepository,
    member: MemberInfo,
    recordId: Long,
    entry: BillEntry = BillEntry.BOTH,
    onClose: () -> Unit,
    onChanged: () -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    var record by remember { mutableStateOf<RecordView?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var loadTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(recordId, loadTick) {
        loadFailed = false
        record = loadOr(onSessionExpired, showMessage, "record-detail") { repo.record(recordId) }
        loadFailed = record == null
    }

    val r = record
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            FormHeader(if (r?.type == "TODO") "待办详情" else "账目详情", onClose)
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
                r.type == "TODO" -> TodoDetail(r)
                else -> BillDetail(
                    repo = repo,
                    record = r,
                    entry = entry,
                    editable = member.role == "ADMIN" && r.status == "APPROVED",
                    onSaved = {
                        record = it
                        onChanged()
                    },
                    setBusy = setBusy,
                    showMessage = showMessage,
                    onSessionExpired = onSessionExpired,
                )
            }
        }
    }
}

@Composable
private fun DetailColumn(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(16.dp),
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

// ------------------------------ 待办（只读） ------------------------------

@Composable
private fun TodoDetail(record: RecordView) {
    DetailColumn {
        Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TypeBadge(record.type)
                    if (record.isFuture) TagText("进行中/未来", OnePalette.colors.todo)
                }
                Text(record.title ?: "待办", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                record.remark?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        DetailRow("开始时间", record.occurAt?.take(16) ?: "")
        record.endAt?.let { DetailRow("结束时间", it.take(16)) }
        record.remindAt?.let { DetailRow("提醒时间", it.take(16)) }
        record.note?.let { DetailRow("备注", it) }
    }
}

// ------------------------------ 账单 ------------------------------

@Composable
private fun BillDetail(
    repo: OneRepository,
    record: RecordView,
    entry: BillEntry,
    editable: Boolean,
    onSaved: (RecordView) -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    var form by remember(record.id) { mutableStateOf(BillForm(record)) }
    if (editable) {
        BillEditForm(
            repo = repo,
            record = record,
            entry = entry,
            form = form,
            onSaved = { updated ->
                form = BillForm(updated)
                onSaved(updated)
            },
            setBusy = setBusy,
            showMessage = showMessage,
            onSessionExpired = onSessionExpired,
        )
    } else {
        BillReadOnly(repo, record, entry)
    }
}

/** 只读的账目详情（成员、待审核/已驳回的账单）：转账条目不带还款与结算信息 */
@Composable
private fun BillReadOnly(repo: OneRepository, record: RecordView, entry: BillEntry) {
    val showRepay = entry != BillEntry.TRANSFER
    DetailColumn {
        Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TypeBadge(record.type)
                    if (record.channelName.isNotBlank() && record.channelName != "-") {
                        TagText(record.channelName, MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.weight(1f))
                    if (showRepay) SettlementBadge(record.settlement)
                    StatusBadge(record.status)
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
        DetailRow("转账时间", record.occurAt?.take(16) ?: "待审核确定")
        if (showRepay) record.repayAt?.let { DetailRow("还款时间", it.take(16)) }
        if (showRepay) record.repayRemindAt?.let { DetailRow("还款提醒", it.take(16)) }
        DetailRow("提交人", record.submittedByName)
        record.createdAt?.let { DetailRow("提交时间", it.take(16)) }
        record.approvedByName?.let { DetailRow("审核人", it) }
        record.rejectReason?.let {
            Text("驳回原因：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (record.imagePath != null) {
            FieldLabel("材料")
            RecordImage(repo, record.id, record.imagePath)
        }
    }
}

/** 修改表单的状态：从账单当前值初始化 */
private class BillForm(record: RecordView) {
    private val occur = record.occurAt ?: DateUtil.nowDateTimeString()
    var channelId by mutableStateOf(record.channelId)
    var amount by mutableStateOf(formatMoney(record.amount))
    var occurDate by mutableStateOf(LocalDate.parse(occur.take(10)))
    var occurHour by mutableIntStateOf(occur.substring(11, 13).toInt())
    var occurMinute by mutableIntStateOf(occur.substring(14, 16).toInt())
    var repayDate by mutableStateOf(record.repayAt?.let { LocalDate.parse(it.take(10)) })
    var repayHour by mutableIntStateOf(record.repayAt?.substring(11, 13)?.toInt() ?: 12)
    var repayMinute by mutableIntStateOf(record.repayAt?.substring(14, 16)?.toInt() ?: 0)
    // 还款提醒：没单独设过 = 关（到还款时间再提醒）；打开后默认跟随还款时间，单独改过之后才固定
    var remindOn by mutableStateOf(record.repayRemindAt != null)
    var remindCustomized by mutableStateOf(record.repayRemindAt != null)
    var remindDate by mutableStateOf(
        record.repayRemindAt?.let { LocalDate.parse(it.take(10)) } ?: repayDate ?: occurDate,
    )
    var remindHour by mutableIntStateOf(record.repayRemindAt?.substring(11, 13)?.toInt() ?: repayHour)
    var remindMinute by mutableIntStateOf(record.repayRemindAt?.substring(14, 16)?.toInt() ?: repayMinute)
    var settled by mutableStateOf(record.settlement == "SETTLED")
    /** 已上传材料的路径；新选的图片先放内存，保存时才上传 */
    var imagePath by mutableStateOf(record.imagePath)
    var newBytes by mutableStateOf<ByteArray?>(null)
    var newMime by mutableStateOf<String?>(null)
    var newName by mutableStateOf<String?>(null)
    var removed by mutableStateOf(false)
}

/**
 * 账目详情（管理员）：直接就是修改表单，改完点「保存」。
 * 转账条目只管渠道、金额、转账时间、材料；还款条目只管还款时间、还款提醒、结算状态；合并条目两组都有。
 */
@Composable
private fun BillEditForm(
    repo: OneRepository,
    record: RecordView,
    entry: BillEntry,
    form: BillForm,
    onSaved: (RecordView) -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    val showTransfer = entry != BillEntry.REPAY
    val showRepay = entry != BillEntry.TRANSFER
    var channels by remember { mutableStateOf<List<PresetView>>(emptyList()) }
    val scope = rememberCoroutineScope()

    val pickImage = rememberImagePicker { bytes, mime, name ->
        form.newBytes = bytes
        form.newMime = mime
        form.newName = name
        form.removed = false
    }

    LaunchedEffect(record.id) {
        loadOr(onSessionExpired, showMessage, "bill-detail") { channels = repo.channels() }
    }

    val amountText = form.amount.trim()
    val amountValid = Regex("^\\d{1,10}(\\.\\d{1,2})?$").matches(amountText) && (amountText.toDoubleOrNull() ?: 0.0) > 0

    fun save() {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                val cid = form.channelId ?: throw IllegalStateException("请选择渠道")
                if (!amountValid) throw IllegalStateException("金额需为大于 0 的数字，最多两位小数")
                val occurAt = DateUtil.at(form.occurDate, form.occurHour, form.occurMinute)
                val repayAt = DateUtil.at(
                    form.repayDate ?: throw IllegalStateException("请选择还款时间"),
                    form.repayHour,
                    form.repayMinute,
                )
                if (repayAt < occurAt) throw IllegalStateException("还款时间不能早于转账时间")
                val remindPicked = if (form.remindOn) DateUtil.at(form.remindDate, form.remindHour, form.remindMinute) else null
                if (remindPicked != null && remindPicked <= DateUtil.nowDateTimeString()) {
                    throw IllegalStateException("提醒时间需晚于当前时间")
                }

                val uploaded = if (showTransfer) {
                    form.newBytes?.let { repo.uploadImage(it, form.newName ?: "shot.png", form.newMime ?: "image/png").path }
                } else null
                val sameAmount =
                    (amountText.toDoubleOrNull()?.let { (it * 100).roundToLong() } ?: -1L) == (record.amount * 100).roundToLong()
                val settlement = if (form.settled) "SETTLED" else "UNSETTLED"
                // 只传这个条目管得到、而且真的改了的字段
                val body = UpdateBillBody(
                    channelId = cid.takeIf { showTransfer && it != record.channelId },
                    amount = amountText.takeIf { showTransfer && !sameAmount },
                    occurAt = occurAt.takeIf { showTransfer && it != record.occurAt?.take(16) },
                    repayAt = repayAt.takeIf { showRepay && it != record.repayAt?.take(16) },
                    repayRemindAt = remindPicked?.takeIf { showRepay && it.take(16) != record.repayRemindAt?.take(16) },
                    clearRepayRemind = (showRepay && remindPicked == null && record.repayRemindAt != null).takeIf { it },
                    settlement = settlement.takeIf { showRepay && it != record.settlement },
                    imagePath = uploaded,
                    removeImage = (showTransfer && form.removed && uploaded == null).takeIf { it },
                )
                val changed = listOf(
                    body.channelId, body.amount, body.occurAt, body.repayAt,
                    body.repayRemindAt, body.settlement, body.imagePath,
                ).any { it != null } || body.removeImage == true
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

    val picked = form.newBytes
    val hasMaterial = picked != null || (form.imagePath != null && !form.removed)

    DetailColumn {
        // 这笔账是谁的：归属不能改
        Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TypeBadge(record.type)
                    // 还款条目里渠道只是认账用，不能在这里改
                    if (!showTransfer && record.channelName.isNotBlank() && record.channelName != "-") {
                        TagText(record.channelName, MaterialTheme.colorScheme.primary)
                    }
                    StatusBadge(record.status)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        record.personName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    if (!showTransfer) {
                        Text("¥${formatMoney(record.amount)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                }
                val audit = buildString {
                    append("提交人 ${record.submittedByName}")
                    record.approvedByName?.let { append(" · 审核人 $it") }
                }
                Text(audit, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (showTransfer) {
            DropdownField("渠道", channels.map { it.id to it.name }, form.channelId) { form.channelId = it }

            OutlinedTextField(
                value = form.amount,
                onValueChange = { form.amount = it },
                label = { Text("金额（元，最多两位小数）") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                isError = amountText.isNotEmpty() && !amountValid,
                supportingText = {
                    if (amountText.isNotEmpty() && !amountValid) Text("例如：30000 或 30000.50")
                },
            )

            Text("转账时间", style = MaterialTheme.typography.labelLarge)
            DateTimeRow(
                date = form.occurDate,
                hour = form.occurHour,
                minute = form.occurMinute,
                onDate = { form.occurDate = it },
                onTime = { hour, minute ->
                    form.occurHour = hour
                    form.occurMinute = minute
                },
            )
        }

        if (showRepay) {
            Text("还款时间", style = MaterialTheme.typography.labelLarge)
            DateTimeRow(
                date = form.repayDate,
                hour = form.repayHour,
                minute = form.repayMinute,
                onDate = { date ->
                    form.repayDate = date
                    if (form.remindOn && !form.remindCustomized) form.remindDate = date
                },
                onTime = { hour, minute ->
                    form.repayHour = hour
                    form.repayMinute = minute
                    if (form.remindOn && !form.remindCustomized) {
                        form.remindHour = hour
                        form.remindMinute = minute
                    }
                },
            )

            // 提醒的是「该还款了」，与转账无关
            RepayReminderPicker(
                on = form.remindOn,
                date = form.remindDate,
                hour = form.remindHour,
                minute = form.remindMinute,
                onToggle = { turnOn ->
                    form.remindOn = turnOn
                    form.remindCustomized = false
                    // 打开时默认跟随还款时间
                    if (turnOn) {
                        form.remindDate = form.repayDate ?: DateUtil.today()
                        form.remindHour = form.repayHour
                        form.remindMinute = form.repayMinute
                    }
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
            )

            Text("结算状态", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = form.settled, onClick = { form.settled = true }, label = { Text("已结算") })
                FilterChip(selected = !form.settled, onClick = { form.settled = false }, label = { Text("未结算") })
            }
        }

        if (showTransfer) {
            FieldLabel("材料", optional = true)
            when {
                picked != null -> PickedImage(picked)
                hasMaterial -> RecordImage(repo, record.id, record.imagePath)
                else -> Text("无", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { pickImage() }) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (hasMaterial) "更换材料" else "选择材料")
                }
                if (hasMaterial) {
                    TextButton(onClick = {
                        form.newBytes = null
                        form.removed = true
                    }) { Text("移除", color = MaterialTheme.colorScheme.error) }
                }
            }
        }

        Button(onClick = { save() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Text("保存")
        }
        Spacer(Modifier.height(24.dp))
    }
}

// ------------------------------ 材料 ------------------------------

/** 服务端返回的图片字节 → ImageBitmap，解码放在后台线程 */
private suspend fun decodeImage(bytes: ByteArray): ImageBitmap =
    withContext(Dispatchers.Default) { bytes.decodeToImageBitmap() }

/** 已上传的材料：按账目取图，材料换了（路径变了）重新取 */
@Composable
private fun RecordImage(repo: OneRepository, recordId: Long, imagePath: String?) {
    var bitmap by remember(imagePath) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(imagePath) { mutableStateOf(false) }
    LaunchedEffect(recordId, imagePath) {
        failed = false
        bitmap = try {
            decodeImage(repo.fetchRecordImage(recordId))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
            null
        }
    }
    ImageSlot(bitmap, failed)
}

/** 新选的图片：本地字节直接解码预览 */
@Composable
private fun PickedImage(bytes: ByteArray) {
    var bitmap by remember(bytes) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(bytes) { mutableStateOf(false) }
    LaunchedEffect(bytes) {
        bitmap = try {
            decodeImage(bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
            null
        }
    }
    ImageSlot(bitmap, failed)
}

/** 材料缩略图：点开全屏看 */
@Composable
private fun ImageSlot(bitmap: ImageBitmap?, failed: Boolean) {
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
    if (viewing && shown != null) {
        Dialog(onDismissRequest = { viewing = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black).clickable { viewing = false },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = shown,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
