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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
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
fun FormHeader(title: String, onClose: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) {
            Icon(Icons.Outlined.Close, contentDescription = "关闭")
        }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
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

/** 日期快捷项（相对今天），点选后写入日期 */
@Composable
private fun DateQuickChips(
    options: List<Pair<String, Int>> = listOf("今天" to 0, "明天" to 1, "后天" to 2, "一周后" to 7),
    onPick: (LocalDate) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        options.forEach { (label, offset) ->
            FilterChip(
                selected = false,
                onClick = { onPick(DateUtil.today().plus(offset, DateTimeUnit.DAY)) },
                label = { Text(label) },
            )
        }
    }
}

/** 账单的转账时间通常就是最近几天 */
private val BillDateChips = listOf("今天" to 0, "昨天" to -1, "前天" to -2)

/** 日期 + 时间两个选择框并排 */
@Composable
fun DateTimeRow(
    date: LocalDate?,
    hour: Int,
    minute: Int,
    onDate: (LocalDate) -> Unit,
    onTime: (Int, Int) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DateField("日期", date, onDate, Modifier.weight(1f))
        TimeField(label = "时间", hour = hour, minute = minute, onChange = onTime, modifier = Modifier.weight(1f))
    }
}

/** 「单独设置还款提醒」：默认关闭 = 到还款时间再提醒；打开后自己选提醒时间（调用方默认让它跟随还款时间） */
@Composable
internal fun RepayReminderPicker(
    on: Boolean,
    date: LocalDate,
    hour: Int,
    minute: Int,
    onToggle: (Boolean) -> Unit,
    onDate: (LocalDate) -> Unit,
    onTime: (Int, Int) -> Unit,
) {
    FilterChip(selected = on, onClick = { onToggle(!on) }, label = { Text("单独设置还款提醒") })
    if (on) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DateField("提醒日期", date, onDate, Modifier.weight(1f))
            TimeField(label = "提醒时间", hour = hour, minute = minute, onChange = onTime, modifier = Modifier.weight(1f))
        }
    }
}

/** 打开了「单独设置还款提醒」时提醒时间必须是未来时间，否则抛业务提示 */
internal fun resolveRepayRemindAt(on: Boolean, date: LocalDate, hour: Int, minute: Int): String? {
    if (!on) return null
    val picked = DateUtil.at(date, hour, minute)
    if (picked <= DateUtil.nowDateTimeString()) throw IllegalStateException("提醒时间需晚于当前时间")
    return picked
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
 * 账目，按角色分成两个视图：
 * - 普通用户：渠道 + 金额 + 转账日期（默认当前时刻）+ 材料（选填）→ 提交审核；
 *   这笔账自动归属提交人的账号，还款时间由管理员审批时填写
 * - 管理员：关联人（选已有账号或直接手写）+ 渠道 + 金额 + 转账时间 + 还款时间 + 材料（选填）→ 直接添加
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
    // 转账时间：默认当前时刻
    var occurDate by remember { mutableStateOf(DateUtil.today()) }
    var occurHour by remember { mutableIntStateOf(currentHour()) }
    var occurMinute by remember { mutableIntStateOf(currentMinute()) }
    // 管理员专用：关联人 + 还款时间
    var personText by remember { mutableStateOf("") }
    var relatedMemberId by remember { mutableStateOf<Long?>(null) }
    var personExpanded by remember { mutableStateOf(false) }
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

    fun submit() {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                if (!amountValid) throw IllegalStateException("金额需为大于 0 的数字，最多两位小数")
                val cid = channelId ?: throw IllegalStateException("请选择渠道")
                val occurAt = DateUtil.at(occurDate, occurHour, occurMinute)
                // 截图选填
                val imagePath = imageBytes?.let {
                    repo.uploadImage(it, imageName ?: "shot.png", imageMime ?: "image/png").path
                }
                if (isAdmin) {
                    val name = personText.trim()
                    if (relatedMemberId == null && name.isEmpty()) throw IllegalStateException("请选择或填写关联人")
                    val repayAt = DateUtil.at(
                        repayDate ?: throw IllegalStateException("请选择还款时间"),
                        repayHour,
                        repayMinute,
                    )
                    if (repayAt < occurAt) throw IllegalStateException("还款时间不能早于转账时间")
                    val repayRemindAt = resolveRepayRemindAt(repayRemindOn, repayRemindDate, repayRemindHour, repayRemindMinute)
                    repo.addBillDirect(relatedMemberId, name, cid, amount, occurAt, repayAt, imagePath, repayRemindAt)
                    onDone("已添加")
                } else {
                    repo.submitBill(cid, amount, occurAt, imagePath)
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
                if (isAdmin) {
                    PersonCombo(
                        accounts = accounts,
                        text = personText,
                        selectedId = relatedMemberId,
                        expanded = personExpanded,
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
                    )
                }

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

                Text(if (isAdmin) "转账时间" else "转账日期", style = MaterialTheme.typography.labelLarge)
                DateQuickChips(BillDateChips) { occurDate = it }
                DateTimeRow(
                    date = occurDate,
                    hour = occurHour,
                    minute = occurMinute,
                    onDate = { occurDate = it },
                    onTime = { hour, minute ->
                        occurHour = hour
                        occurMinute = minute
                    },
                )

                if (isAdmin) {
                    Text("还款时间", style = MaterialTheme.typography.labelLarge)
                    DateTimeRow(
                        date = repayDate,
                        hour = repayHour,
                        minute = repayMinute,
                        onDate = { date ->
                            repayDate = date
                            if (repayRemindOn && !repayRemindCustomized) repayRemindDate = date
                        },
                        onTime = { hour, minute ->
                            repayHour = hour
                            repayMinute = minute
                            if (repayRemindOn && !repayRemindCustomized) {
                                repayRemindHour = hour
                                repayRemindMinute = minute
                            }
                        },
                    )
                    RepayReminderPicker(
                        on = repayRemindOn,
                        date = repayRemindDate,
                        hour = repayRemindHour,
                        minute = repayRemindMinute,
                        onToggle = { turnOn ->
                            repayRemindOn = turnOn
                            repayRemindCustomized = false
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
                        },
                        onTime = { hour, minute ->
                            repayRemindHour = hour
                            repayRemindMinute = minute
                            repayRemindCustomized = true
                        },
                    )
                }

                FieldLabel("材料", optional = true)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickImage() }) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (imageBytes == null) "选择材料" else "重新选择")
                    }
                    val pickedBytes = imageBytes
                    if (pickedBytes != null) {
                        Text(
                            text = "已选择 · ${formatSize(pickedBytes.size)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }

                Button(onClick = { submit() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text(if (isAdmin) "直接添加" else "提交审核")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/** 关联人：可选已有账号，也可直接手写姓名；输入时按昵称/用户名过滤 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PersonCombo(
    accounts: List<MemberBrief>,
    text: String,
    selectedId: Long?,
    expanded: Boolean,
    onTextChange: (String) -> Unit,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (MemberBrief) -> Unit,
) {
    val keyword = text.trim()
    val matches = accounts.filter {
        keyword.isEmpty() || it.displayName.contains(keyword, ignoreCase = true) || it.username.contains(keyword, ignoreCase = true)
    }
    // 没有匹配的账号时不弹菜单，输入的姓名会作为手写关联人
    val menuExpanded = expanded && matches.isNotEmpty()
    ExposedDropdownMenuBox(
        expanded = menuExpanded,
        onExpandedChange = onExpandedChange,
        modifier = Modifier.fillMaxWidth(),
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            label = { Text("关联人") },
            placeholder = { Text("选择账号，或直接输入姓名") },
            singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = menuExpanded) },
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { onExpandedChange(false) },
        ) {
            matches.forEach { m ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(m.displayName)
                            Text(m.username, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    onClick = { onSelect(m) },
                )
            }
        }
    }
}

/**
 * 记代办：名称 + 描述 + 开始日期 + 结束日期（选填，跨天时日历上连成一片）+ 备注（选填）+ 提醒时间。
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
    // 开始时间默认当前时刻（写死 09:00 的话过了早上九点就存不了）
    var startDate by remember { mutableStateOf(DateUtil.today()) }
    var startHour by remember { mutableIntStateOf(currentHour()) }
    var startMinute by remember { mutableIntStateOf(currentMinute()) }
    var endDate by remember { mutableStateOf<LocalDate?>(null) }
    var endHour by remember { mutableIntStateOf(18) }
    var endMinute by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf("") }
    var remindOn by remember { mutableStateOf(true) }
    // 提醒时间默认跟随开始时间，单独改过之后才固定
    var remindDate by remember { mutableStateOf(DateUtil.today()) }
    var remindHour by remember { mutableIntStateOf(currentHour()) }
    var remindMinute by remember { mutableIntStateOf(currentMinute()) }
    var remindCustomized by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun setStart(date: LocalDate = startDate, hour: Int = startHour, minute: Int = startMinute) {
        startDate = date
        startHour = hour
        startMinute = minute
        if (!remindCustomized) {
            remindDate = date
            remindHour = hour
            remindMinute = minute
        }
    }

    fun submit() {
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                if (title.isBlank()) throw IllegalStateException("请填写待办名称")
                val occurAt = DateUtil.at(startDate, startHour, startMinute)
                val endAt = endDate?.let { DateUtil.at(it, endHour, endMinute) }
                if (endAt != null && endAt <= occurAt) throw IllegalStateException("结束时间需晚于开始时间")
                // 提醒时间必须在未来：整件待办都已经过去就不再提醒，否则提示改时间
                val now = DateUtil.nowDateTimeString()
                val picked = if (remindOn) DateUtil.at(remindDate, remindHour, remindMinute) else null
                val remindAt = when {
                    picked == null -> null
                    picked > now -> picked
                    occurAt <= now -> null
                    else -> throw IllegalStateException("提醒时间需晚于当前时间")
                }
                repo.createTodo(
                    title.trim(), description.trim().takeIf { it.isNotBlank() },
                    occurAt, endAt, remindAt, note.trim().takeIf { it.isNotBlank() },
                )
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
                DateQuickChips { setStart(date = it) }
                DateTimeRow(
                    date = startDate,
                    hour = startHour,
                    minute = startMinute,
                    onDate = { setStart(date = it) },
                    onTime = { hour, minute -> setStart(hour = hour, minute = minute) },
                )

                FieldLabel("结束日期", optional = true)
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
                DateTimeRow(
                    date = endDate,
                    hour = endHour,
                    minute = endMinute,
                    onDate = { endDate = it },
                    onTime = { hour, minute ->
                        endHour = hour
                        endMinute = minute
                    },
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(255) },
                    label = { Text("备注（选填）") },
                    modifier = Modifier.fillMaxWidth(),
                )

                FilterChip(
                    selected = remindOn,
                    onClick = {
                        remindOn = !remindOn
                        // 重新打开时回到跟随开始时间
                        remindCustomized = false
                        remindDate = startDate
                        remindHour = startHour
                        remindMinute = startMinute
                    },
                    label = { Text("单独设置提醒时间") },
                )
                if (remindOn) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DateField("提醒日期", remindDate, { remindDate = it; remindCustomized = true }, Modifier.weight(1f))
                        TimeField(
                            label = "提醒时间",
                            hour = remindHour,
                            minute = remindMinute,
                            onChange = { hour, minute ->
                                remindHour = hour
                                remindMinute = minute
                                remindCustomized = true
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
