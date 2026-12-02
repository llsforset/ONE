package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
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

@Composable
private fun FormHeader(title: String, onClose: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) {
            Icon(androidx.compose.material.icons.Icons.Outlined.Close, contentDescription = "关闭")
        }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun DateQuickChips(onPick: (kotlinx.datetime.LocalDate) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf("今天" to 0L, "明天" to 1L, "后天" to 2L, "一周后" to 7L).forEach { (label, offset) ->
            FilterChip(
                selected = false,
                onClick = { onPick(DateUtil.today().plus(offset, DateTimeUnit.DAY)) },
                label = { Text(label) },
            )
        }
    }
}

/**
 * 记账：
 * - 普通成员：选渠道 + 金额 + 转账截图（必填），日期与人物由管理员审核时确定 → 提交审核
 * - 管理员：人物 + 渠道 + 日期 + 金额，直接生效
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
) {
    val isAdmin = member.role == "ADMIN"
    var persons by remember { mutableStateOf<List<PresetView>>(emptyList()) }
    var channels by remember { mutableStateOf<List<PresetView>>(emptyList()) }
    var personId by remember { mutableStateOf<Long?>(null) }
    var channelId by remember { mutableStateOf<Long?>(null) }
    var amountText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf(DateUtil.at(DateUtil.today()).take(10)) }
    var timeText by remember { mutableStateOf("09:00") }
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
            channels = repo.channels()
            if (channels.isNotEmpty()) channelId = channels.first().id
            if (isAdmin) {
                persons = repo.persons()
                if (persons.isNotEmpty()) personId = persons.first().id
            }
        } catch (_: Exception) {
            showMessage("加载失败")
        }
    }

    val amountValid = Regex("^\\d{1,10}(\\.\\d{1,2})?$").matches(amountText.trim()) &&
        (amountText.trim().toDoubleOrNull() ?: 0.0) > 0

    fun submit() {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                if (!amountValid) throw IllegalStateException("金额需为大于 0 的数字，最多两位小数")
                val cid = channelId ?: throw IllegalStateException("请选择渠道")
                if (isAdmin) {
                    val pid = personId ?: throw IllegalStateException("请选择人物")
                    if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(dateText.trim()))
                        throw IllegalStateException("日期格式应为 yyyy-MM-dd")
                    repo.createBill(pid, cid, amountText.trim(), "${dateText.trim()} ${timeText.trim()}:00", null)
                    onDone("已记账")
                } else {
                    val bytes = imageBytes ?: throw IllegalStateException("提交账单必须上传转账截图")
                    val upload = repo.uploadImage(bytes, imageName ?: "shot.png", imageMime ?: "image/png")
                    repo.createBill(null, cid, amountText.trim(), null, upload.path)
                    onDone("已提交审核，通过后会记入日历")
                }
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            FormHeader("记账", onClose)
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (isAdmin) {
                    DropdownField("这笔钱跟谁（人物）", persons, personId) { personId = it.id }
                }
                DropdownField("渠道（花呗 / 信用卡）", channels, channelId) { channelId = it.id }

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

                if (isAdmin) {
                    Text("发生日期", style = MaterialTheme.typography.labelLarge)
                    DateQuickChips { dateText = DateUtil.at(it).take(10) }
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
                            "提交后由管理员审核：日期与人物由管理员确定，通过后进入日历",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { pickImage() }) {
                            Text(if (imageBytes == null) "选择转账截图（必填）" else "重新选择截图")
                        }
                    }
                    imageBytes?.let {
                        Text("已选择：${imageName ?: "截图"}", style = MaterialTheme.typography.bodySmall)
                    }
                }

                Button(onClick = { submit() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text(if (isAdmin) "记账" else "提交审核")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * 记代办：名称 + 描述 + 计划日期 + 提醒时间（可独立设置，两个时间点服务器分别提醒）。
 * 仅自己可见，永久保存。
 */
@Composable
fun AddTodoScreen(
    repo: OneRepository,
    onClose: () -> Unit,
    onDone: (String) -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf(DateUtil.at(DateUtil.today()).take(10)) }
    var timeText by remember { mutableStateOf("09:00") }
    var endDateText by remember { mutableStateOf("") }
    var remindOn by remember { mutableStateOf(true) }
    var remindDateText by remember { mutableStateOf(DateUtil.at(DateUtil.today()).take(10)) }
    var remindTimeText by remember { mutableStateOf("09:00") }
    val scope = rememberCoroutineScope()

    fun submit() {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                if (title.isBlank()) throw IllegalStateException("请填写待办名称")
                if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(dateText.trim()))
                    throw IllegalStateException("计划日期格式应为 yyyy-MM-dd")
                if (remindOn) {
                    if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(remindDateText.trim()))
                        throw IllegalStateException("提醒日期格式应为 yyyy-MM-dd")
                }
                val occurAt = "${dateText.trim()} ${timeText.trim()}:00"
                val endAt = endDateText.trim().takeIf { it.isNotBlank() }
                if (endAt != null && endAt < dateText.trim())
                    throw IllegalStateException("结束日期不能早于计划日期")
                val remindAt = if (remindOn) "${remindDateText.trim()} ${remindTimeText.trim()}:00" else null
                repo.createTodo(title.trim(), description.trim().takeIf { it.isNotBlank() }, occurAt, endAt, remindAt)
                onDone("待办已保存，到点会提醒你")
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            FormHeader("记代办", onClose)
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "待办只有自己可见，永久保存，不受 3 个月清理影响",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("待办名称") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("待办描述（选填）") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("计划时间", style = MaterialTheme.typography.labelLarge)
                DateQuickChips { dateText = DateUtil.at(it).take(10) }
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
                OutlinedTextField(
                    value = endDateText,
                    onValueChange = { endDateText = it },
                    label = { Text("结束日期 yyyy-MM-dd（跨天选填，日历上连成一片）") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = remindOn, onClick = { remindOn = !remindOn }, label = { Text("单独设置提醒时间") })
                    Text(
                        if (remindOn) "到提醒时间和计划时间会分别提醒" else "仅在计划时间提醒",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (remindOn) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = remindDateText,
                            onValueChange = { remindDateText = it },
                            label = { Text("提醒日期") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = remindTimeText,
                            onValueChange = { remindTimeText = it },
                            label = { Text("提醒时间") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                    }
                }
                Button(onClick = { submit() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("保存待办")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
