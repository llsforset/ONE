package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.lensen.one.data.rememberImagePicker
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.DropdownField
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus

/**
 * 记一笔：类型（账单/待办）→ 人物/渠道下拉 → 金额 →（管理员或待办需选日期）→ 截图凭证。
 * 普通成员提交账单免填日期（管理员审批时敲定），截图必填。
 */
@Composable
fun AddRecordScreen(
    repo: OneRepository,
    member: MemberInfo,
    onCancel: () -> Unit,
    onDone: (String) -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    val isAdmin = member.role == "ADMIN"
    var type by remember { mutableStateOf("BILL") }
    var direction by remember { mutableStateOf("OUT") }
    var persons by remember { mutableStateOf<List<PresetView>>(emptyList()) }
    var channels by remember { mutableStateOf<List<PresetView>>(emptyList()) }
    var personId by remember { mutableStateOf<Long?>(null) }
    var channelId by remember { mutableStateOf<Long?>(null) }
    var amountText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf(DateUtil.at(DateUtil.today()).take(10)) }
    var timeText by remember { mutableStateOf("09:00") }
    var remark by remember { mutableStateOf("") }
    var imageBytes by remember { mutableStateOf<ByteArray?>(null) }
    var imageName by remember { mutableStateOf<String?>(null) }
    var imageMime by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val pickImage = rememberImagePicker { bytes, mime, name ->
        imageBytes = bytes
        imageMime = mime
        imageName = name
    }

    LaunchedEffect(Unit) {
        try {
            persons = repo.persons()
            channels = repo.channels()
            if (persons.isNotEmpty()) personId = persons.first().id
            if (channels.isNotEmpty()) channelId = channels.first().id
        } catch (_: Exception) {
            showMessage("预设加载失败")
        }
    }

    val needDate = type == "TODO" || (type == "BILL" && isAdmin)
    val amountValid = Regex("^\\d{1,10}(\\.\\d{1,2})?$").matches(amountText.trim()) &&
        (amountText.trim().toDoubleOrNull() ?: 0.0) > 0

    fun submit() {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                val pid = personId ?: throw IllegalStateException("请选择人物")
                val cid = channelId ?: throw IllegalStateException("请选择渠道")
                if (!amountValid) throw IllegalStateException("金额需为大于 0 的数字，最多两位小数")
                if (needDate && (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(dateText.trim()) ||
                        !Regex("^\\d{2}:\\d{2}$").matches(timeText.trim()))
                ) throw IllegalStateException("日期格式应为 yyyy-MM-dd，时间格式 HH:mm")
                val isMemberBill = type == "BILL" && !isAdmin
                if (isMemberBill && imageBytes == null) throw IllegalStateException("提交账单必须附转账截图")

                var imagePath: String? = null
                imageBytes?.let { bytes ->
                    val upload = repo.uploadImage(bytes, imageName ?: "shot.png", imageMime ?: "image/png")
                    imagePath = upload.path
                }
                val occurAt = if (needDate) "${dateText.trim()} ${timeText.trim()}:00" else null
                repo.createRecord(
                    type = type,
                    personId = pid,
                    channelId = cid,
                    direction = direction,
                    amount = amountText.trim(),
                    occurAt = occurAt,
                    remindAt = null,
                    imagePath = imagePath,
                    remark = remark,
                )
                onDone(if (isMemberBill) "已提交，等待管理员审批" else "已保存")
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onCancel) { Text("✕") }
                Text("记一笔", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }

            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = type == "BILL",
                        onClick = { type = "BILL" },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    ) { Text("转账账单") }
                    SegmentedButton(
                        selected = type == "TODO",
                        onClick = { type = "TODO" },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    ) { Text("待办（永久保存）") }
                }

                DropdownField("这笔钱跟谁（人物）", persons, personId) { personId = it.id }
                DropdownField("渠道", channels, channelId) { channelId = it.id }

                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = direction == "OUT",
                        onClick = { direction = "OUT" },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    ) { Text("支出") }
                    SegmentedButton(
                        selected = direction == "IN",
                        onClick = { direction = "IN" },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    ) { Text("收入") }
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("金额（元，最多两位小数）") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = amountText.isNotBlank() && !amountValid,
                    supportingText = {
                        if (amountText.isNotBlank() && !amountValid) Text("例如：30000 或 30000.50")
                    },
                )

                if (needDate) {
                    Text(
                        if (type == "TODO") "计划日期（待办会进日历并可提醒）" else "发生日期",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf("今天" to 0, "明天" to 1, "后天" to 2, "一周后" to 7).forEach { (label, offset) ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    dateText = DateUtil.at(DateUtil.today().plus(offset.toLong(), DateTimeUnit.DAY)).take(10)
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = dateText,
                            onValueChange = { dateText = it },
                            label = { Text("日期 yyyy-MM-dd") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = timeText,
                            onValueChange = { timeText = it },
                            label = { Text("时间 HH:mm") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                    }
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "普通成员提交的账单由管理员审批时确定日期，通过后进入日历",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                // 截图凭证
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickImage() }) {
                        Text(if (imageBytes == null) "📎 选择转账截图" else "🔄 重新选择截图")
                    }
                    if (isMemberBill(type, isAdmin)) {
                        Text("必填", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                    }
                }
                imageBytes?.let {
                    Text("已选择：${imageName ?: "截图"}", style = MaterialTheme.typography.bodySmall)
                }

                OutlinedTextField(
                    value = remark,
                    onValueChange = { remark = it },
                    label = { Text("备注（选填）") },
                    modifier = Modifier.fillMaxWidth().height(88.dp),
                )

                Button(
                    onClick = { submit() },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Text(if (isMemberBill(type, isAdmin)) "提交审批" else "保存")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

private fun isMemberBill(type: String, isAdmin: Boolean): Boolean = type == "BILL" && !isAdmin
