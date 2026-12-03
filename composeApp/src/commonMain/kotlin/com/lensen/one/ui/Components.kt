package com.lensen.one.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lensen.one.data.ApiException
import com.lensen.one.data.AppLog
import com.lensen.one.data.RecordView
import com.lensen.one.data.SessionExpiredException
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import kotlin.math.roundToLong

/** 全屏转圈遮罩：异步操作期间给用户明确的「处理中」反馈 */
@Composable
fun LoadingOverlay(busy: Boolean, text: String = "处理中…") {
    if (!busy) return
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator()
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/**
 * 页面加载统一入口。
 * 请求进行中页面被切走时协程会被取消——这不是失败，不提示；
 * 真失败才提示「加载失败」，会话过期走回调。
 */
suspend fun <T> loadOr(
    onSessionExpired: () -> Unit,
    showMessage: (String) -> Unit,
    tag: String,
    block: suspend () -> T,
): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: SessionExpiredException) {
    onSessionExpired()
    null
} catch (e: Exception) {
    AppLog.d("load", "$tag: ${e::class.simpleName}: ${e.message}")
    showMessage("加载失败")
    null
}

/** 统一异步操作包装：转圈 + 错误提示 + 会话过期回调 */
suspend fun safeCall(
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    block: suspend () -> Unit,
) {
    setBusy(true)
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: SessionExpiredException) {
        onSessionExpired()
    } catch (e: ApiException) {
        showMessage(e.message)
    } catch (e: IllegalStateException) {
        // 表单校验等业务提示
        showMessage(e.message ?: "操作失败")
    } catch (e: Exception) {
        AppLog.d("action", "${e::class.simpleName}: ${e.message}")
        showMessage("网络异常，请检查网络")
    } finally {
        setBusy(false)
    }
}

/** 下拉选择框：输入框样式，菜单与输入框同宽、贴着下沿展开 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DropdownField(
    label: String,
    options: List<Pair<Long, String>>,
    selectedId: Long?,
    modifier: Modifier = Modifier,
    onSelect: (Long) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.first == selectedId }?.second
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = selected ?: "",
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            placeholder = { Text("请选择") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (options.isEmpty()) {
                DropdownMenuItem(text = { Text("暂无可选项") }, onClick = { expanded = false })
            }
            options.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = { onSelect(id); expanded = false },
                )
            }
        }
    }
}

/** 日期选择框：只读输入框，点击弹出月历 */
@Composable
fun DateField(
    label: String,
    date: LocalDate?,
    onChange: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "请选择",
) {
    var show by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    OutlinedTextField(
        value = date?.let { DateUtil.at(it).take(10) } ?: "",
        onValueChange = {},
        readOnly = true,
        singleLine = true,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        trailingIcon = { Icon(Icons.Outlined.DateRange, contentDescription = null) },
        interactionSource = interactionSource,
        modifier = modifier,
    )
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) show = true
        }
    }
    if (show) {
        MonthPickerDialog(
            initial = date ?: DateUtil.today(),
            onConfirm = {
                show = false
                onChange(it)
            },
            onDismiss = { show = false },
        )
    }
}

/** 时间选择框：只读输入框，点击弹出 24 小时制时钟 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeField(
    label: String,
    hour: Int,
    minute: Int,
    onChange: (hour: Int, minute: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var show by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    OutlinedTextField(
        value = "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}",
        onValueChange = {},
        readOnly = true,
        singleLine = true,
        label = { Text(label) },
        trailingIcon = { Icon(Icons.Outlined.Schedule, contentDescription = null) },
        interactionSource = interactionSource,
        modifier = modifier,
    )
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) show = true
        }
    }
    if (show) {
        val state = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text("选择时间") },
            text = {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TimePicker(state = state)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    show = false
                    onChange(state.hour, state.minute)
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { show = false }) { Text("取消") } },
        )
    }
}

/** 日期选择对话框：中文月历，周一开头 */
@Composable
private fun MonthPickerDialog(
    initial: LocalDate,
    onConfirm: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    var viewMonth by remember { mutableStateOf(initial) }
    var picked by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择日期") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    IconButton(onClick = { viewMonth = DateUtil.addMonths(viewMonth, -1) }) {
                        Icon(Icons.Outlined.ChevronLeft, contentDescription = "上月")
                    }
                    Text(
                        "${viewMonth.year} 年 ${viewMonth.monthNumber} 月",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { viewMonth = DateUtil.addMonths(viewMonth, 1) }) {
                        Icon(Icons.Outlined.ChevronRight, contentDescription = "下月")
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    listOf("一", "二", "三", "四", "五", "六", "日").forEach { d ->
                        Box(Modifier.weight(1f).padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                            Text(d, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                DateUtil.monthGrid(viewMonth).chunked(7).forEach { week ->
                    Row(Modifier.fillMaxWidth()) {
                        week.forEach { date ->
                            Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                                if (date != null) {
                                    val selected = date == picked
                                    Box(
                                        Modifier
                                            .fillMaxSize(0.84f)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    selected -> MaterialTheme.colorScheme.primary
                                                    date == DateUtil.today() -> MaterialTheme.colorScheme.primaryContainer
                                                    else -> Color.Transparent
                                                },
                                            )
                                            .clickable { picked = date },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            "${date.dayOfMonth}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(picked) }) { Text("确定") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 小标签（渠道/人物等，置于卡片顶部） */
@Composable
fun TagText(text: String, color: Color = MaterialTheme.colorScheme.primary) {
    Surface(color = color.copy(alpha = 0.10f), shape = RoundedCornerShape(6.dp)) {
        Text(
            text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** 审批状态徽章（置于卡片最右） */
@Composable
fun StatusBadge(status: String?) {
    val (text, color) = when (status) {
        "PENDING" -> "待审核" to Color(0xFFEF6C00)
        "APPROVED" -> "已审核" to OnePalette.colors.billSettled
        "REJECTED" -> "已驳回" to MaterialTheme.colorScheme.error
        else -> return
    }
    Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(6.dp)) {
        Text(
            text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** 类型徽章：账单 / 待办 */
@Composable
fun TypeBadge(type: String) {
    val one = OnePalette.colors
    val (text, color) = if (type == "TODO") "待办" to one.todo else "账单" to one.billTransfer
    Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(6.dp)) {
        Text(
            text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** 金额转「元.分」字符串（不带千分位，事件条等窄处用）；先四舍五入到分，避免 66.6×100=6659.99… 被截成 66.59 */
fun formatMoney(v: Double): String {
    val cents = (v * 100).roundToLong()
    return "${cents / 100}.${((cents % 100 + 100) % 100).toString().padStart(2, '0')}"
}

/** 分 → 带千分位的「元.分」字符串（总览等宽处用） */
fun formatAmount(cents: Long): String {
    val grouped = (cents / 100).toString().reversed().chunked(3).joinToString(",").reversed()
    return "$grouped.${((cents % 100 + 100) % 100).toString().padStart(2, '0')}"
}

/** 有点击行为时整张卡可点（打开条目详情），否则不响应 */
private fun Modifier.clickableIf(onClick: (() -> Unit)?): Modifier =
    if (onClick == null) this else clickable(onClick = onClick)

/** 账单卡片：标签=账单+渠道；右侧=结算徽章（已审核左边）+ 审批状态 + 金额。
 *  转账日与还款日各显示一张：repayment=true 为还款日的那张（标签「还款」）。 */
@Composable
fun RecordCard(
    record: RecordView,
    trailing: (@Composable () -> Unit)? = null,
    repayment: Boolean = false,
    /** 结算状态只属于还款那一条；日历里的转账卡不显示 */
    showSettlement: Boolean = true,
    /** 点击整张卡（打开条目详情） */
    onClick: (() -> Unit)? = null,
) {
    val settled = record.settlement == "SETTLED"
    // 还款相关的标记与日历一致：待还款红、已还款绿
    val repayColor = if (settled) OnePalette.colors.billSettled else OnePalette.colors.billUnsettled
    Surface(
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth().clickableIf(onClick),
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TypeBadge(record.type)
                    if (repayment) TagText("还款", repayColor)
                    if (record.channelName.isNotBlank() && record.channelName != "-") TagText(record.channelName, MaterialTheme.colorScheme.primary)
                }
                Text(
                    text = record.personName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                if (repayment) {
                    Text(
                        text = "还款 ${record.repayAt?.take(16) ?: ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "转账 ${record.occurAt?.take(16) ?: ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = record.occurAt?.take(16) ?: "日期待审核确定",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // 转账卡上的还款时间不带状态色：结算状态只属于还款那一条
                    record.repayAt?.let {
                        Text(
                            text = "还款 ${it.take(16)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                record.rejectReason?.let {
                    Text("驳回原因：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (showSettlement) SettlementBadge(record.settlement)
                    StatusBadge(record.status)
                }
                Text(
                    text = "¥${formatMoney(record.amount)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (record.imagePath != null) {
                    Text("有材料", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                trailing?.invoke()
            }
        }
    }
}

/** 待办卡片（独立模板）：名称 + 描述 + 日期，无金额与审批状态 */
@Composable
fun TodoCard(record: RecordView, trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth().clickableIf(onClick),
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TypeBadge(record.type)
                    if (record.isFuture) TagText("进行中/未来", OnePalette.colors.todo)
                }
                Text(
                    text = record.title ?: "待办",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                record.remark?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                record.note?.let {
                    Text("备注：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    text = record.occurAt?.take(16) ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (record.remindAt != null) {
                    Text("已设提醒", style = MaterialTheme.typography.labelSmall, color = OnePalette.colors.todo)
                }
                trailing?.invoke()
            }
        }
    }
}

/** 结算徽章 */
@Composable
fun SettlementBadge(settlement: String?) {
    val (text, color) = when (settlement) {
        "SETTLED" -> "已结算" to OnePalette.colors.billSettled
        "UNSETTLED" -> "未结算" to OnePalette.colors.billUnsettled
        else -> return
    }
    Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(6.dp)) {
        Text(
            text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun EmptyHint(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}
