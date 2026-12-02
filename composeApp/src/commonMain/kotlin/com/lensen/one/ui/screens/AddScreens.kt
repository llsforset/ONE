package com.lensen.one.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.unit.dp
import com.lensen.one.data.MemberBrief
import com.lensen.one.data.MemberInfo
import com.lensen.one.data.OneRepository
import com.lensen.one.data.PresetView
import com.lensen.one.data.rememberImagePicker
import com.lensen.one.ui.DateField
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.DropdownField
import com.lensen.one.ui.TimeField
import com.lensen.one.ui.loadOr
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

@Composable
private fun FormHeader(title: String, onClose: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) {
            Icon(Icons.Outlined.Close, contentDescription = "关闭")
        }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun DateQuickChips(onPick: (LocalDate) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf("今天" to 0, "明天" to 1, "后天" to 2, "一周后" to 7).forEach { (label, offset) ->
            FilterChip(
                selected = false,
                onClick = { onPick(DateUtil.today().plus(offset, DateTimeUnit.DAY)) },
                label = { Text(label) },
            )
        }
    }
}

/** 当前时刻的小时 / 分钟（服务端格式字符串 yyyy-MM-dd HH:mm:ss） */
private fun currentHour() = DateUtil.nowDateTimeString().substring(11, 13).toInt()
private fun currentMinute() = DateUtil.nowDateTimeString().substring(14, 16).toInt()

private fun formatSize(bytes: Int): String = when {
    bytes >= 1 shl 20 -> "${(bytes * 10 shr 20) / 10.0} MB"
    bytes >= 1 shl 10 -> "${bytes shr 10} KB"
    else -> "$bytes B"
}

/**
 * 账目：
 * - 提交审核（所有人）：渠道 + 金额 + 转账截图（必填）；这笔账自动归属提交人的账号，日期由管理员审核时确定
 * - 直接添加（仅管理员）：在「提交审核」下方，需指定关联账号与发生日期，无需审核直接生效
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
    var channels by remember { mutableStateOf<List<PresetView>>(emptyList()) }
    var accounts by remember { mutableStateOf<List<MemberBrief>>(emptyList()) }
    var channelId by remember { mutableStateOf<Long?>(null) }
    var amountText by remember { mutableStateOf("") }
    var imageBytes by remember { mutableStateOf<ByteArray?>(null) }
    var imageName by remember { mutableStateOf<String?>(null) }
    var imageMime by remember { mutableStateOf<String?>(null) }
    var relatedMemberId by remember { mutableStateOf<Long?>(null) }
    var occurDate by remember { mutableStateOf(DateUtil.today()) }
    var occurHour by remember { mutableIntStateOf(currentHour()) }
    var occurMinute by remember { mutableIntStateOf(currentMinute()) }
    val scope = rememberCoroutineScope()

    val pickImage = rememberImagePicker { bytes, mime, name ->
        imageBytes = bytes
        imageMime = mime
        imageName = name
    }

    LaunchedEffect(Unit) {
        loadOr(onSessionExpired, showMessage, "bill-form") {
            channels = repo.channels()
            if (isAdmin) accounts = repo.members()
        }
    }

    val amount = amountText.trim()
    val amountValid = Regex("^\\d{1,10}(\\.\\d{1,2})?$").matches(amount) && (amount.toDoubleOrNull() ?: 0.0) > 0

    /** direct=false 提交审核；direct=true（管理员）直接添加 */
    fun submit(direct: Boolean) {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                if (!amountValid) throw IllegalStateException("金额需为大于 0 的数字，最多两位小数")
                val cid = channelId ?: throw IllegalStateException("请选择渠道")
                val bytes = imageBytes ?: throw IllegalStateException("请上传转账截图")
                val upload = repo.uploadImage(bytes, imageName ?: "shot.png", imageMime ?: "image/png")
                if (direct) {
                    val related = relatedMemberId ?: throw IllegalStateException("请选择关联账号")
                    repo.addBillDirect(related, cid, amount, DateUtil.at(occurDate, occurHour, occurMinute), upload.path)
                    onDone("已添加")
                } else {
                    repo.submitBill(cid, amount, upload.path)
                    onDone("已提交审核，通过后记入日历")
                }
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            FormHeader("账目审核", onClose)
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DropdownField("渠道", channels.map { it.id to it.name }, channelId) { channelId = it }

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

                Text("转账截图", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickImage() }) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (imageBytes == null) "选择截图" else "重新选择")
                    }
                    Text(
                        text = imageBytes?.let { "已选择 · ${formatSize(it.size)}" } ?: "必填",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }

                Button(onClick = { submit(direct = false) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("提交审核")
                }

                if (isAdmin) {
                    Spacer(Modifier.height(4.dp))
                    HorizontalDivider()
                    Text("直接添加", style = MaterialTheme.typography.labelLarge)
                    DropdownField(
                        label = "关联账号",
                        options = accounts.map { it.id to "${it.displayName}（${it.username}）" },
                        selectedId = relatedMemberId,
                        onSelect = { relatedMemberId = it },
                    )
                    Text("发生日期", style = MaterialTheme.typography.labelLarge)
                    DateQuickChips { occurDate = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DateField("日期", occurDate, { occurDate = it }, Modifier.weight(1f))
                        TimeField(
                            label = "时间",
                            hour = occurHour,
                            minute = occurMinute,
                            onChange = { hour, minute ->
                                occurHour = hour
                                occurMinute = minute
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    OutlinedButton(onClick = { submit(direct = true) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                        Text("直接添加")
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * 记代办：名称 + 描述 + 开始日期 + 结束日期（选填，跨天时日历上连成一片）+ 提醒时间。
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
    var startDate by remember { mutableStateOf(DateUtil.today()) }
    var startHour by remember { mutableIntStateOf(9) }
    var startMinute by remember { mutableIntStateOf(0) }
    var endDate by remember { mutableStateOf<LocalDate?>(null) }
    var endHour by remember { mutableIntStateOf(18) }
    var endMinute by remember { mutableIntStateOf(0) }
    var remindOn by remember { mutableStateOf(true) }
    var remindDate by remember { mutableStateOf(DateUtil.today()) }
    var remindHour by remember { mutableIntStateOf(9) }
    var remindMinute by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    fun submit() {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                if (title.isBlank()) throw IllegalStateException("请填写待办名称")
                val occurAt = DateUtil.at(startDate, startHour, startMinute)
                val endAt = endDate?.let { DateUtil.at(it, endHour, endMinute) }
                if (endAt != null && endAt <= occurAt) throw IllegalStateException("结束时间需晚于开始时间")
                val remindAt = if (remindOn) DateUtil.at(remindDate, remindHour, remindMinute) else null
                repo.createTodo(title.trim(), description.trim().takeIf { it.isNotBlank() }, occurAt, endAt, remindAt)
                onDone("待办已保存，到点会提醒你")
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            FormHeader("记代办", onClose)
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(16.dp),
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

                Text("开始日期", style = MaterialTheme.typography.labelLarge)
                DateQuickChips { startDate = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateField("日期", startDate, { startDate = it }, Modifier.weight(1f))
                    TimeField(
                        label = "时间",
                        hour = startHour,
                        minute = startMinute,
                        onChange = { hour, minute ->
                            startHour = hour
                            startMinute = minute
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                Text("结束日期", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("次日" to 1, "三天后" to 3, "一周后" to 7).forEach { (label, offset) ->
                        FilterChip(
                            selected = false,
                            onClick = { endDate = startDate.plus(offset, DateTimeUnit.DAY) },
                            label = { Text(label) },
                        )
                    }
                    if (endDate != null) {
                        FilterChip(selected = true, onClick = { endDate = null }, label = { Text("清除") })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateField("日期", endDate, { endDate = it }, Modifier.weight(1f), placeholder = "选填")
                    TimeField(
                        label = "时间",
                        hour = endHour,
                        minute = endMinute,
                        onChange = { hour, minute ->
                            endHour = hour
                            endMinute = minute
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = remindOn, onClick = { remindOn = !remindOn }, label = { Text("单独设置提醒时间") })
                    Text(
                        if (remindOn) "到提醒时间和开始时间会分别提醒" else "仅在开始时间提醒",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (remindOn) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DateField("提醒日期", remindDate, { remindDate = it }, Modifier.weight(1f))
                        TimeField(
                            label = "提醒时间",
                            hour = remindHour,
                            minute = remindMinute,
                            onChange = { hour, minute ->
                                remindHour = hour
                                remindMinute = minute
                            },
                            modifier = Modifier.weight(1f),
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
