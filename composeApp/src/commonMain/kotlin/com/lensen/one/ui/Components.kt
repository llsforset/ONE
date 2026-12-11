package com.lensen.one.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.lensen.one.data.ApiException
import com.lensen.one.data.AppLog
import com.lensen.one.data.MemberBrief
import com.lensen.one.data.PersonSuggestion
import com.lensen.one.data.PayeeView
import com.lensen.one.data.RecordView
import com.lensen.one.data.SessionExpiredException
import com.lensen.one.data.hasMaterial
import com.lensen.one.data.isExpense
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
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

/**
 * 下拉还开着时的小操作（从名单里删一项）：和 safeCall 一样处理失败，但不盖全屏的转圈，
 * 失败只在底部提示
 */
fun CoroutineScope.quietCall(
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    block: suspend () -> Unit,
) = launch { safeCall(setBusy = {}, showMessage, onSessionExpired) { block() } }

/**
 * 弹窗里的操作：和 safeCall 一样包一层，但失败原因交给 onError 显示在弹窗里——
 * 底部提示条会被弹窗盖住，走 showMessage 的话用户点了按钮看不到任何反应。
 */
suspend fun dialogCall(
    setBusy: (Boolean) -> Unit,
    onError: (String) -> Unit,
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
        onError(e.message)
    } catch (e: IllegalStateException) {
        onError(e.message ?: "操作失败")
    } catch (e: Exception) {
        AppLog.d("action", "${e::class.simpleName}: ${e.message}")
        onError("网络异常，请检查网络")
    } finally {
        setBusy(false)
    }
}

/** 下拉选择框：输入框样式，菜单与输入框同宽、贴着下沿展开；error 非空时红框并在下方提示 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DropdownField(
    label: String,
    options: List<Pair<Long, String>>,
    selectedId: Long?,
    modifier: Modifier = Modifier,
    onSelect: (Long) -> Unit,
    error: String? = null,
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
            isError = !error.isNullOrBlank(),
            supportingText = { if (!error.isNullOrBlank()) Text(error) },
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

/** 日期选择框：只读输入框，点击弹出月历；error 非空时红框并在下方提示 */
@Composable
fun DateField(
    label: String,
    date: LocalDate?,
    onChange: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "请选择",
    error: String? = null,
) {
    var show by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    OutlinedTextField(
        value = date?.let { DateUtil.day(it) } ?: "",
        onValueChange = {},
        readOnly = true,
        singleLine = true,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        trailingIcon = { Icon(Icons.Outlined.DateRange, contentDescription = null) },
        interactionSource = interactionSource,
        isError = !error.isNullOrBlank(),
        supportingText = { if (!error.isNullOrBlank()) Text(error) },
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
                // 最后一行要补齐 7 格：月末最后几天后面用空位占着，每一天才落在自己的星期列上。
                // 不补的话这一行只剩几个格子，被拉开铺满整行，最后几天看着就乱了
                DateUtil.monthGrid(viewMonth).chunked(7).forEach { days ->
                    val week = if (days.size < 7) days + List(7 - days.size) { null } else days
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

/** 审批状态徽章（置于卡片最右）。审批通过是个不再变化的事实，用中性灰；绿色只留给「已结算」 */
@Composable
fun StatusBadge(status: String?) {
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    val (text, color) = when (status) {
        "PENDING" -> "待审核" to Color(0xFFEF6C00)
        "APPROVED" -> "已审核" to neutral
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

/**
 * 名字，管理员备注过名称时在名字右下角带一个括号里的名称，和名字同一行。realName 为空就不显示，成员端服务端也不会给这个字段。
 */
@Composable
fun AdminName(
    name: String,
    realName: String?,
    style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyLarge,
    fontWeight: FontWeight? = null,
    modifier: Modifier = Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        Text(
            name,
            style = style,
            fontWeight = fontWeight,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (!realName.isNullOrBlank()) {
            Text(
                "（$realName）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 2.dp),
            )
        }
    }
}

/** 某人的名字，带不带括号里的名称备注（[AdminName]）：备注为空就是光秃秃的名字 */
fun nameWithNote(name: String, realName: String?): String =
    if (realName.isNullOrBlank()) name else "$name（$realName）"

@Composable
fun TypeBadge(type: String) {
    val one = OnePalette.colors
    val (text, color) = when (type) {
        "TODO" -> "待办" to one.todo
        "EXPENSE" -> "报销" to one.billUnsettled
        else -> "账单" to one.billTransfer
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

/**
 * 账单卡片：标签=账单+渠道；右侧=状态徽章 + 审批状态 + 金额，状态按钮固定在卡片右下角。
 * 一笔账有两个条目，一张卡只带其中一个的状态、只出一个按钮：
 * - 转账日条目（repayment=false）带结算状态：未结算紫 / 已结算绿，「标记已结 / 取消已结」
 * - 还款日条目（repayment=true，标签「还款」，第一行是还款日期）带还款状态：未还款红 / 已还款绿，「标记已还 / 取消已还」
 * 日历里转账与还款同一天的账也是两张卡；审核页的卡片是转账日条目，总览「当前未还」里的是还款日条目。
 * 报销单只有一种卡：类目当名字，第二行是日期（管理员看的时候再带上提交人），状态是结算（待结算 / 已结算）
 */
@Composable
fun RecordCard(
    record: RecordView,
    trailing: (@Composable () -> Unit)? = null,
    /** true = 还款日的那张（带还款状态）；false = 转账日的那张（带结算状态） */
    repayment: Boolean = false,
    /** 点击整张卡（打开条目详情） */
    onClick: (() -> Unit)? = null,
    /** 点一下切换这张卡的状态（只有管理员、已审核的账单才传；成员端没有这个按钮） */
    onToggle: (() -> Unit)? = null,
    /** 已审核列表里每张都是「已审核」，传 false 把这个徽章收起来 */
    showStatus: Boolean = true,
    /** 账目总览里还款状态写成「待还款」；日历仍用「未还款」 */
    unpaidLabel: String = "未还款",
    /** 报销单的第二行带上「提交人 ×××」（管理员看别人提的报销时传；看自己提的不用） */
    showSubmitter: Boolean = false,
) {
    val repaid = record.repayment == "REPAID"
    // 「还款」标签跟还款状态走：没还红、已还绿
    val repayColor = if (repaid) OnePalette.colors.billSettled else OnePalette.colors.billUnpaid
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth().clickableIf(onClick),
    ) {
        // 右边一栏撑满卡片高度，状态按钮才能贴在右下角
        Row(modifier = Modifier.padding(12.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TypeBadge(record.type)
                    if (repayment) TagText("还款", repayColor)
                    if (record.channelName.isNotBlank() && record.channelName != "-") TagText(record.channelName, MaterialTheme.colorScheme.primary)
                }
                AdminName(
                    // 报销单的类目就是这张卡的名字
                    name = if (record.isExpense) (record.title ?: "报销") else record.personName,
                    realName = if (record.isExpense) null else record.personRealName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                if (record.isExpense) {
                    Text(
                        text = listOfNotNull(
                            record.occurAt?.let { DateUtil.day(it) } ?: "日期待定",
                            if (showSubmitter) "提交人 ${nameWithNote(record.submittedByName, record.submittedByRealName)}" else null,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = muted,
                    )
                } else if (repayment) {
                    // 还款只到日期：几点几分没有意义，卡片上不显示
                    record.repayAt?.let { Text(text = "还款 ${DateUtil.day(it)}", style = MaterialTheme.typography.bodySmall, color = muted) }
                    record.occurAt?.let { Text(text = "转账 ${DateUtil.day(it)}", style = MaterialTheme.typography.bodySmall, color = muted) }
                } else {
                    // 转账也只到日期：表单里已经不选几点几分了
                    Text(
                        text = record.occurAt?.let { "转账 ${DateUtil.day(it)}" } ?: "转账日期待审核确定",
                        style = MaterialTheme.typography.bodySmall,
                        color = muted,
                    )
                    // 转账卡上的还款日期只是信息，不带状态色：还款状态属于还款日那一条
                    record.repayAt?.let {
                        Text(text = "还款 ${DateUtil.day(it)}", style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
                record.rejectReason?.let {
                    Text("驳回原因：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            Column(
                modifier = Modifier.fillMaxHeight(),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    when {
                        record.type == "EXPENSE" -> SettlementBadge(record.settlement, unsettledLabel = "待结算")
                        repayment -> RepaymentBadge(record.repayment, unpaidLabel = unpaidLabel)
                        else -> SettlementBadge(record.settlement)
                    }
                    if (showStatus) StatusBadge(record.status)
                }
                Text(
                    text = "¥${formatMoney(record.amount)}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (record.hasMaterial) {
                    Text("有材料", style = MaterialTheme.typography.labelSmall, color = muted)
                }
                trailing?.invoke()
                if (onToggle != null) {
                    Spacer(Modifier.weight(1f))
                    StatusAction(
                        done = if (repayment) repaid else record.settlement == "SETTLED",
                        todoLabel = if (repayment) "标记已还" else "标记已结",
                        doneLabel = if (repayment) "取消已还" else "取消已结",
                        onClick = onToggle,
                    )
                }
            }
        }
    }
}

/**
 * 账单的状态按钮，在卡片右下角：没完成时是「标记已结 / 标记已还」的小胶囊，
 * 完成后收成「取消已结 / 取消已还」的文字。
 */
@Composable
private fun StatusAction(done: Boolean, todoLabel: String, doneLabel: String, onClick: () -> Unit) {
    if (done) {
        Text(
            text = doneLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable(onClick = onClick).padding(vertical = 2.dp),
        )
    } else {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onClick)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(14.dp))
            Text(todoLabel, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/**
 * 合并后的账单卡：同一个关联人的账单合成一张，金额相加。日历的「详情条目」里是同一天的；
 * 账目总览里点进去的列表不要求同一天，几笔不在同一天时副标题写成日期范围。
 * 一张卡里只有转账日的账单，或者只有还款日的账单（repayment），所以只有一个状态、一个按钮：
 * 点卡片上的状态按钮，里面所有账单的状态一起变。点卡片本身是展开，看里面是哪几笔，
 * 每一笔自己的状态标签左边有它自己的按钮（只管这一笔），点行上别的地方是打开它自己的详情。
 */
@Composable
fun MergedBillCard(
    /** 同一个人、同一天的账单；repayment=true 时是它们还款日落在这一天的那些 */
    records: List<RecordView>,
    repayment: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onOpenRecord: (RecordView) -> Unit,
    /** 点一下切换里面所有账单的状态（只有管理员、已审核的账单才传；成员端没有这个按钮） */
    onToggle: (() -> Unit)? = null,
    /** 展开后每一笔自己的状态按钮，只切换传进去的那一笔（有没有按钮跟 onToggle 一致） */
    onToggleOne: ((RecordView) -> Unit)? = null,
    /** 账目总览里还款状态写成「待还款」；日历仍用「未还款」 */
    unpaidLabel: String = "未还款",
) {
    val first = records.first()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    fun isDone(r: RecordView) = if (repayment) r.repayment == "REPAID" else r.settlement == "SETTLED"
    val doneCount = records.count { isDone(it) }
    val allDone = doneCount == records.size
    // 「还款」标签跟还款状态走：没还红、已还绿；合并后只要有一笔没还就算没还
    val tagColor = if (repayment && allDone) OnePalette.colors.billSettled else if (repayment) OnePalette.colors.billUnpaid else MaterialTheme.colorScheme.primary
    val channels = records.map { it.channelName }.filter { it.isNotBlank() && it != "-" }.distinct()
    val totalCents = records.sumOf { (it.amount * 100).roundToLong() }
    val repayDates = records.mapNotNull { it.repayAt?.let(DateUtil::day) }.distinct()

    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth().clickable(onClick = onToggleExpand)) {
        Column(Modifier.padding(12.dp)) {
            // 右边一栏撑满卡片高度，状态按钮才能贴在右下角
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TypeBadge(first.type)
                        if (repayment) TagText("还款", tagColor)
                        channels.forEach { TagText(it, MaterialTheme.colorScheme.primary) }
                    }
                    Text(text = first.personName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    // 几笔在同一天就写这一天；不在同一天（总览里按人合并的）写最早到最晚
                    val days = records.map { (if (repayment) it.repayAt else it.occurAt)?.let(DateUtil::day) ?: "" }.filter { it.isNotEmpty() }
                    val day = when {
                        days.isEmpty() -> ""
                        days.distinct().size == 1 -> days.first()
                        // 不在同一天的写最早到最晚，两头都是全写法（2026-12-08 至 2027-01-09）
                        else -> DateUtil.dayRange(days.min(), days.max())
                    }
                    Text(
                        text = "共 ${records.size} 笔 · ${if (repayment) "还款" else "转账"} $day",
                        style = MaterialTheme.typography.bodySmall,
                        color = muted,
                    )
                    // 转账卡上的还款日期只是信息；合并的几笔还款日不一样时说一声
                    if (!repayment && repayDates.isNotEmpty()) {
                        Text(
                            text = if (repayDates.size == 1) "还款 ${repayDates[0]}" else "还款日期不一",
                            style = MaterialTheme.typography.bodySmall,
                            color = muted,
                        )
                    }
                    Text(
                        text = if (expanded) "收起" else "点开看是哪几笔",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Column(
                    modifier = Modifier.fillMaxHeight(),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        // 几笔状态不一样：说清楚几笔完成了，不冒充「全部完成」
                        if (doneCount in 1 until records.size) {
                            val color = if (repayment) OnePalette.colors.billUnpaid else OnePalette.colors.billUnsettled
                            val label = if (repayment) "已还 $doneCount/${records.size}" else "已结 $doneCount/${records.size}"
                            Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    label,
                                    color = color,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        } else if (repayment) {
                            RepaymentBadge(if (allDone) "REPAID" else records.first().repayment, unpaidLabel = unpaidLabel)
                        } else {
                            SettlementBadge(if (allDone) "SETTLED" else records.first().settlement)
                        }
                        StatusBadge(first.status)
                    }
                    Text(text = "¥${formatMoney(totalCents / 100.0)}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (onToggle != null) {
                        Spacer(Modifier.weight(1f))
                        StatusAction(
                            done = allDone,
                            todoLabel = if (repayment) "标记全部已还" else "标记全部已结",
                            doneLabel = if (repayment) "取消全部已还" else "取消全部已结",
                            onClick = onToggle,
                        )
                    }
                }
            }

            // 展开后列出里面是哪几笔：每一笔状态标签的左边是它自己的按钮，点行上别的地方打开它自己的详情
            if (expanded) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                records.forEach { r ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenRecord(r) }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 地方紧时渠道名、日期折行，不截断
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(r.channelName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2)
                            val when_ = (if (repayment) r.repayAt else r.occurAt)?.let(DateUtil::day) ?: ""
                            Text(
                                text = "${if (repayment) "还款" else "转账"} $when_" + if (r.hasMaterial) " · 有材料" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = muted,
                                maxLines = 2,
                            )
                        }
                        // 这一笔自己的按钮：管它自己，不影响同一张卡里的其他几笔
                        if (onToggleOne != null) {
                            Spacer(Modifier.size(8.dp))
                            StatusAction(
                                done = isDone(r),
                                todoLabel = if (repayment) "标记已还" else "标记已结",
                                doneLabel = if (repayment) "取消已还" else "取消已结",
                                onClick = { onToggleOne(r) },
                            )
                        }
                        Spacer(Modifier.size(8.dp))
                        if (repayment) RepaymentBadge(r.repayment, unpaidLabel = unpaidLabel) else SettlementBadge(r.settlement)
                        Spacer(Modifier.size(8.dp))
                        Text(text = "¥${formatMoney(r.amount)}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Icon(Icons.Outlined.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp), tint = muted)
                    }
                }
            }
        }
    }
}

/** 下拉一次最多露出 5 行（每行 48dp），更多的在这块区域里滚动看 */
private val SUGGEST_MENU_MAX_HEIGHT = 240.dp

/**
 * 关联人输入框 + 预选下拉（记一笔、条目详情共用）。下拉里是账号（名字 + 用户名）和这个团队里已经有名字的关联人，
 * 最近记过账的在前；一次露出 5 行，更多的在里面滚动，边输入边筛，名字开头的排在前面。
 * 选账号回调 onSelect（带账号 id）；选一个只是名字的回调 onPickName（等于替用户把这个名字打进输入框）。
 * onDelete 非空时（管理员）手写姓名那一行的行尾有个 ×：把它从名单里删掉（账单上不受影响；账号对应的删不了）。
 * 一个都没有时不弹菜单，输入的姓名会作为手写关联人
 */
@Composable
fun PersonCombo(
    accounts: List<MemberBrief>,
    persons: List<PersonSuggestion> = emptyList(),
    text: String,
    selectedId: Long?,
    expanded: Boolean,
    error: String? = null,
    onTextChange: (String) -> Unit,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (MemberBrief) -> Unit,
    onPickName: (String) -> Unit = {},
    onDelete: ((PersonSuggestion) -> Unit)? = null,
) {
    val keyword = text.trim()
    val options = remember(accounts, persons, keyword) { personOptions(accounts, persons, keyword) }
    SuggestField(
        text = text, onTextChange = onTextChange, expanded = expanded, onExpandedChange = onExpandedChange,
        label = "关联人", placeholder = "选择已有的关联人，或直接输入姓名", error = error, optionCount = options.size,
    ) {
        options.forEach { option ->
            when (option) {
                is PersonOption.Account -> SuggestRow(
                    name = option.member.displayName,
                    subtitle = option.member.username,
                    onClick = { onSelect(option.member) },
                )
                is PersonOption.Name -> SuggestRow(
                    name = option.person.name,
                    onClick = { onPickName(option.person.name) },
                    onRemove = onDelete?.let { delete -> { delete(option.person) } },
                )
            }
        }
    }
}

/**
 * 收款方输入框（记一笔、提交账单、改账单共用）：只能手输；输过的都在这个团队的名单里，最近用过的在前，
 * 一次露出 5 行、多了滚动，边输入边筛。onDelete 非空时（管理员）行尾的 × 把它从名单里删掉（账单上记着的收款方不变）
 */
@Composable
fun PayeeCombo(
    payees: List<PayeeView>,
    text: String,
    expanded: Boolean,
    onTextChange: (String) -> Unit,
    onExpandedChange: (Boolean) -> Unit,
    onPick: (String) -> Unit = {},
    onDelete: ((PayeeView) -> Unit)? = null,
) {
    val keyword = text.trim()
    val options = remember(payees, keyword) {
        if (keyword.isEmpty()) payees else payees.filter { it.name.contains(keyword, ignoreCase = true) }
            .sortedBy { !it.name.startsWith(keyword, ignoreCase = true) }
    }
    SuggestField(
        text = text, onTextChange = onTextChange, expanded = expanded, onExpandedChange = onExpandedChange,
        label = "收款方", placeholder = "付给了谁，可不填", error = null, optionCount = options.size,
    ) {
        options.forEach { payee ->
            SuggestRow(name = payee.name, onClick = { onPick(payee.name) }, onRemove = onDelete?.let { delete -> { delete(payee) } })
        }
    }
}

/** 带预选下拉的输入框：菜单和输入框同宽、贴着下沿展开；一个可列的都没有时不弹 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SuggestField(
    text: String,
    onTextChange: (String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    label: String,
    placeholder: String,
    error: String?,
    optionCount: Int,
    content: @Composable () -> Unit,
) {
    val menuExpanded = expanded && optionCount > 0
    ExposedDropdownMenuBox(
        expanded = menuExpanded,
        onExpandedChange = onExpandedChange,
        modifier = Modifier.fillMaxWidth(),
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            singleLine = true,
            isError = !error.isNullOrBlank(),
            supportingText = { if (!error.isNullOrBlank()) Text(error) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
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
            // 一次露出 5 行，更多的在这里滚动
            Column(Modifier.heightIn(max = SUGGEST_MENU_MAX_HEIGHT).verticalScroll(rememberScrollState())) { content() }
        }
    }
}

/** 下拉里的一行：名字（账号另带用户名）；onRemove 非空时行尾有个 × */
@Composable
private fun SuggestRow(name: String, subtitle: String? = null, onClick: () -> Unit, onRemove: (() -> Unit)? = null) {
    DropdownMenuItem(
        text = {
            Column {
                Text(name)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        onClick = onClick,
        trailingIcon = onRemove?.let { remove ->
            {
                IconButton(onClick = remove) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = "从名单里删掉",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        },
    )
}

/** 下拉里的一行：一个账号，或者只是一个已有的关联人名字 */
private sealed interface PersonOption {
    val name: String

    class Account(val member: MemberBrief) : PersonOption {
        override val name: String get() = member.displayName
    }

    class Name(val person: PersonSuggestion) : PersonOption {
        override val name: String get() = person.name
    }
}

/**
 * 下拉里列哪些。已有的关联人按服务端给的顺序（最近记过账的在前），名下是账号的按账号显示；
 * 还没记过账的账号排在它们后面；同名的只留第一个。有关键字就只留匹配的，名字开头的排前面
 */
private fun personOptions(accounts: List<MemberBrief>, persons: List<PersonSuggestion>, keyword: String): List<PersonOption> {
    val accountOf = accounts.associateBy { it.id }
    val listedAccounts = mutableSetOf<Long>()
    val seenNames = mutableSetOf<String>()
    val all = mutableListOf<PersonOption>()
    for (person in persons) {
        val account = person.memberId?.let { accountOf[it] }
        val option = if (account != null) {
            listedAccounts += account.id
            PersonOption.Account(account)
        } else {
            PersonOption.Name(person)
        }
        if (seenNames.add(option.name.lowercase())) all += option
    }
    for (member in accounts) {
        if (member.id !in listedAccounts && seenNames.add(member.displayName.lowercase())) all += PersonOption.Account(member)
    }
    val matched = if (keyword.isEmpty()) {
        all
    } else {
        all.filter {
            it.name.contains(keyword, ignoreCase = true) ||
                (it is PersonOption.Account && it.member.username.contains(keyword, ignoreCase = true))
        }
    }
    return matched.sortedBy { !it.name.startsWith(keyword, ignoreCase = true) }
}

/** 待办的完成框，在卡片右下角（18dp）：点一下把这一次标成完成 / 取消完成 */
@Composable
private fun DoneBox(done: Boolean, onClick: () -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .size(18.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(if (done) primary else Color.Transparent)
            .border(2.dp, if (done) primary else MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(4.dp))
            .toggleable(value = done, onValueChange = { onClick() }, role = Role.Checkbox),
        contentAlignment = Alignment.Center,
    ) {
        if (done) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(12.dp))
        }
    }
}

/** 待办卡片（独立模板）：名称 + 描述 + 日期，无金额与审批状态。
 *  onToggleDone 非空时右下角带一个勾选框（和账单的状态按钮同一个位置），直接把这一次标成完成 / 取消完成。 */
@Composable
fun TodoCard(
    record: RecordView,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    done: Boolean = false,
    onToggleDone: (() -> Unit)? = null,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth().clickableIf(onClick),
    ) {
        Row(modifier = Modifier.padding(12.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TypeBadge(record.type)
                    if (record.repeat != "NONE") TagText(repeatLabel(record.repeat), OnePalette.colors.todo)
                    if (record.isFuture) TagText("进行中/未来", OnePalette.colors.todo)
                    if (done) TagText("已完成", OnePalette.colors.billSettled)
                }
                Text(
                    text = record.title ?: "待办",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                    color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                )
                record.remark?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = muted)
                }
                record.note?.let {
                    Text("备注：$it", style = MaterialTheme.typography.bodySmall, color = muted)
                }
                Text(text = record.occurAt?.let(DateUtil::dateTime) ?: "", style = MaterialTheme.typography.bodySmall, color = muted)
            }
            // 右边一栏撑满卡片高度，勾选框才能贴在右下角
            Column(
                modifier = Modifier.fillMaxHeight(),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (record.remindAt != null) {
                    Text("已设提醒", style = MaterialTheme.typography.labelSmall, color = OnePalette.colors.todo)
                }
                trailing?.invoke()
                if (onToggleDone != null) {
                    Spacer(Modifier.weight(1f))
                    DoneBox(done, onToggleDone)
                }
            }
        }
    }
}

/** 重复规则的中文叫法 */
fun repeatLabel(rule: String): String = when (rule) {
    "DAILY" -> "每天"
    "WEEKLY" -> "每周"
    "MONTHLY" -> "每月"
    "YEARLY" -> "每年"
    else -> "不重复"
}

/** 结算徽章：挂在转账日条目上 */
@Composable
fun SettlementBadge(settlement: String?, unsettledLabel: String = "未结算") {
    val (text, color) = when (settlement) {
        "SETTLED" -> "已结算" to OnePalette.colors.billSettled
        "UNSETTLED" -> unsettledLabel to OnePalette.colors.billUnsettled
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

/** 还款徽章：挂在还款日条目上，和结算状态无关 */
@Composable
fun RepaymentBadge(repayment: String?, unpaidLabel: String = "未还款") {
    val (text, color) = when (repayment) {
        "REPAID" -> "已还款" to OnePalette.colors.billSettled
        "UNPAID" -> unpaidLabel to OnePalette.colors.billUnpaid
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

/**
 * 空状态：一句说明，可选一个「下一步」按钮（空页面要告诉用户接下来去哪）。
 * 还可以再并排放一个次要的（描边的）按钮：下一步有两个去处的时候用
 */
@Composable
fun EmptyHint(
    text: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (secondaryLabel != null && onSecondary != null) {
                    OutlinedButton(onClick = onSecondary) { Text(secondaryLabel) }
                }
                Button(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

/** 字段下方的行内错误提示（用于日期行、分组这类不是输入框的字段） */
@Composable
fun FieldError(text: String?) {
    if (text.isNullOrBlank()) return
    Text(
        text,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/** 关闭一个有未保存改动的页面前先确认；左上角的关闭和返回键走同一个入口 */
@Composable
fun DiscardConfirmDialog(
    show: Boolean,
    onStay: () -> Unit,
    onDiscard: () -> Unit,
    what: String = "已填写的内容",
) {
    if (!show) return
    AlertDialog(
        onDismissRequest = onStay,
        title = { Text("放弃这次修改？") },
        text = { Text("关闭后${what}不会保存") },
        confirmButton = {
            TextButton(onClick = onDiscard) { Text("放弃", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onStay) { Text("继续编辑") } },
    )
}

/** 密码输入框：默认遮罩，点眼睛图标可显示明文；用密码键盘（输入法不联想、不学习） */
@Composable
fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Done,
    onDone: (() -> Unit)? = null,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = modifier,
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrect = false,
            capitalization = KeyboardCapitalization.None,
            imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (visible) "隐藏密码" else "显示密码",
                )
            }
        },
    )
}

/** 金额框：带小数点的数字键盘（记账最常输的就是金额，不该让人先切数字键） */
val AmountKeyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done)

/** 搜索框：不联想、不学习，回车即搜索 */
val SearchKeyboard = KeyboardOptions(
    autoCorrect = false,
    capitalization = KeyboardCapitalization.None,
    imeAction = ImeAction.Done,
)

/** 用户名/聊天 ID 这类英文数字字段：不自动纠正、不大写，回车跳下一项 */
val PlainNextKeyboard = KeyboardOptions(
    autoCorrect = false,
    capitalization = KeyboardCapitalization.None,
    imeAction = ImeAction.Next,
)
