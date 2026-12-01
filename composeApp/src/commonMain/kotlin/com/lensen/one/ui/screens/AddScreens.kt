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
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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

/** 共享的关闭行 */
@Composable
private fun FormHeader(title: String, onClose: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) { Text("✕") }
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
 * - 普通成员：只填金额 + 转账截图（必填），日期/人物/渠道由管理员审批时确定
 * - 管理员：直接生效，需填日期并选定人物与渠道（花呗/信用卡）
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
        if (!isAdmin) return@LaunchedEffect
        try {
            persons = repo.persons()
            channels = repo.channels()
            if (persons.isNotEmpty()) personId = persons.first().id
            if (channels.isNotEmpty()) channelId = channels.first().id
        } catch (_: Exception) {
            showMessage("预设加载失败")
        }
    }

    val amountValid = Regex("^\\d{1,10}(\\.\\d{1,2})?$").matches(amountText.trim()) &&
        (amountText.trim().toDoubleOrNull() ?: 0.0) > 0

    fun submit() {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                if (!amountValid) throw IllegalStateException("金额需为大于 0 的数字，最多两位小数")
                if (isAdmin) {
                    val pid = personId ?: throw IllegalStateException("请选择人物")
                    val cid = channelId ?: throw IllegalStateException("请选择渠道")
                    if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(dateText.trim()))
                        throw IllegalStateException("日期格式应为 yyyy-MM-dd")
                    repo.createBill(pid, cid, amountText.trim(), "${dateText.trim()} ${timeText.trim()}:00", null)
                    onDone("已记账")
                } else {
                    val bytes = imageBytes ?: throw IllegalStateException("提交账单必须上传转账截图")
                    val upload = repo.uploadImage(bytes, imageName ?: "shot.png", imageMime ?: "image/png")
                    repo.createBill(null, null, amountText.trim(), null, upload.path)
                    onDone("已提交，等待管理员审核")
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
                    DropdownField("渠道", channels, channelId) { channelId = it.id }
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
                            "提交后由管理员审核：通过时确定日期与渠道，之后可在日历查看",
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

                Button(onClick = { submit() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text(if (isAdmin) "记账" else "提交审核")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/** 记代办：日期 + 事项描述，仅自己可见，永久保存 */
@Composable
fun AddTodoScreen(
    repo: OneRepository,
    onClose: () -> Unit,
    onDone: (String) -> Unit,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    var dateText by remember { mutableStateOf(DateUtil.at(DateUtil.today()).take(10)) }
    var timeText by remember { mutableStateOf("09:00") }
    var content by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun submit() {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                if (content.isBlank()) throw IllegalStateException("请填写待办事项")
                if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(dateText.trim()))
                    throw IllegalStateException("日期格式应为 yyyy-MM-dd")
                repo.createTodo("${dateText.trim()} ${timeText.trim()}:00", content.trim())
                onDone("待办已保存")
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
                        "待办只有自己可见，不受 3 个月清理影响",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("待办事项") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("计划日期（可在日历查看，到点提醒）", style = MaterialTheme.typography.labelLarge)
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
                Button(onClick = { submit() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("保存待办")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
