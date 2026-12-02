package com.lensen.one.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lensen.one.data.OneRepository
import com.lensen.one.data.RecordView
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.OnePalette
import com.lensen.one.ui.RecordCard
import com.lensen.one.ui.TodoCard
import com.lensen.one.ui.formatMoney
import kotlinx.datetime.LocalDate

// 事件颜色：未结算账目=红、已结算账目=绿、待办横条=紫底深紫字
@Composable
private fun colorBillUnsettled() = OnePalette.colors.billUnsettled

@Composable
private fun colorBillSettled() = OnePalette.colors.billSettled

@Composable
private fun colorTodoBar() = Color(0xFFB65CD6)

private fun dateStr(r: RecordView) = r.occurAt?.take(10) ?: ""

/**
 * 日历（苹果日历式）：事件横条直接画在行画布上。
 * - 账单：红（未结算）/ 绿（已结算），显示金额
 * - 待办：紫色横条显示名称；跨天待办在同周连成一条直线
 * - 点格子查看下方「详情条目」；右下角双入口：记代办 / 账目审核
 */
@Composable
fun CalendarScreen(
    repo: OneRepository,
    refreshTick: Int,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onAddBill: () -> Unit,
    onAddTodo: () -> Unit,
) {
    var month by remember { mutableStateOf(DateUtil.today()) }
    var selected by remember { mutableStateOf(DateUtil.today()) }
    var records by remember { mutableStateOf<List<RecordView>>(emptyList()) }

    LaunchedEffect(month, refreshTick) {
        try {
            records = repo.recordsMonth(DateUtil.monthKey(month))
        } catch (e: com.lensen.one.data.SessionExpiredException) {
            onSessionExpired()
        } catch (_: Exception) {
            showMessage("加载失败")
        }
    }

    fun coversDay(r: RecordView, prefix: String): Boolean {
        val start = r.occurAt?.take(10) ?: return false
        val end = r.endAt?.take(10)
        return start == prefix || (end != null && prefix > start && prefix <= end)
    }
    fun recordsOn(date: kotlinx.datetime.LocalDate): List<RecordView> {
        val prefix = DateUtil.at(date).take(10)
        val bills = records.filter { it.occurAt?.startsWith(prefix) == true && it.type == "BILL" }
        val todos = records.filter { it.type == "TODO" && coversDay(it, prefix) }
        return bills + todos
    }


    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = { month = DateUtil.addMonths(month, -1); selected = month }) {
                    Icon(Icons.Outlined.ChevronLeft, contentDescription = "上月")
                }
                Text(
                    "${month.year} 年 ${month.monthNumber} 月",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { month = DateUtil.today(); selected = month }) { Text("今天") }
                IconButton(onClick = { month = DateUtil.addMonths(month, 1); selected = month }) {
                    Icon(Icons.Outlined.ChevronRight, contentDescription = "下月")
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("一", "二", "三", "四", "五", "六", "日").forEach { d ->
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        Text(d, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            DateUtil.monthGrid(month).chunked(7).forEach { week ->
                WeekRow(
                    week = week,
                    month = month,
                    records = records,
                    selected = selected,
                    onSelect = { it?.let { selected = it } },
                )
            }

            val selPrefix = DateUtil.at(selected).take(10)
            val dayList = recordsOn(selected)
            Text(
                "${selected.monthNumber} 月 ${selected.dayOfMonth} 日 · 详情条目",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
            )
            if (dayList.isEmpty()) {
                Text(
                    "当日无详情条目",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(dayList, key = { it.id }) {
                        if (it.type == "TODO") TodoCard(it) else RecordCard(it)
                    }
                }
            }
        }

        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).width(136.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ExtendedFloatingActionButton(
                onClick = onAddTodo,
                modifier = Modifier.fillMaxWidth(),
                containerColor = OnePalette.colors.todoFabContainer,
                contentColor = OnePalette.colors.todoFabContent,
                icon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                text = { Text("记代办") },
            )
            ExtendedFloatingActionButton(
                onClick = onAddBill,
                modifier = Modifier.fillMaxWidth(),
                containerColor = OnePalette.colors.billFabContainer,
                contentColor = OnePalette.colors.billFabContent,
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text("账目审核") },
            )
        }
    }
}

/** 周内事件（已裁剪到本周） */
private class WeekEvent(
    val record: RecordView,
    val startIdx: Int,
    val endIdx: Int,
    val trueStart: Boolean,
    val trueEnd: Boolean,
    val isBill: Boolean,
)

/** 周行渲染：日期数字层 + 事件横条层（跨天待办连成一条直线） */
@Composable
private fun WeekRow(
    week: List<kotlinx.datetime.LocalDate?>,
    month: kotlinx.datetime.LocalDate,
    records: List<RecordView>,
    selected: kotlinx.datetime.LocalDate,
    onSelect: (kotlinx.datetime.LocalDate?) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(84.dp)) {
        val cellW = maxWidth / 7

        // 底层：格子底色（选中/今天）+ 可点选
        Row(Modifier.fillMaxSize()) {
            repeat(7) { idx ->
                val date = week.getOrNull(idx)
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(1.dp)
                        .background(
                            when {
                                date != null && date == selected -> MaterialTheme.colorScheme.primaryContainer
                                date != null && date == DateUtil.today() -> MaterialTheme.colorScheme.surfaceVariant
                                else -> Color.Transparent
                            },
                            RoundedCornerShape(8.dp),
                        )
                        .clickable { onSelect(date) },
                )
            }
        }

        // 日期数字
        repeat(7) { idx ->
            val date = week.getOrNull(idx)
            if (date != null) {
                val isToday = date == DateUtil.today()
                Text(
                    "${date.dayOfMonth}",
                    fontSize = 11.sp,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                    color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .offset(x = cellW * idx)
                        .width(cellW)
                        .padding(top = 3.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }

        val firstDate = week.firstOrNull { it != null } ?: return@BoxWithConstraints
        val lastDate = week.lastOrNull { it != null } ?: return@BoxWithConstraints

        // 收集与本周有交集的事件（账单单日条 + 待办可跨天连条）
        val events = mutableListOf<WeekEvent>()
        for (r in records) {
            val occur = r.occurAt?.take(10) ?: continue
            val occurDate = kotlinx.datetime.LocalDate.parse(occur)
            val endDate = r.endAt?.take(10)?.let { kotlinx.datetime.LocalDate.parse(it) } ?: occurDate
            if (endDate < firstDate || occurDate > lastDate) continue

            fun diff(d: kotlinx.datetime.LocalDate): Int = (d.toEpochDays() - firstDate.toEpochDays()).toInt()
            val sIdx = maxOf(0, diff(occurDate))
            val eIdx = minOf(6, maxOf(0, diff(endDate)))
            events.add(
                WeekEvent(
                    record = r,
                    startIdx = sIdx,
                    endIdx = eIdx,
                    trueStart = occurDate >= firstDate,
                    trueEnd = endDate <= lastDate,
                    isBill = r.type == "BILL",
                ),
            )
        }
        // 账单优先，其后按起始日
        events.sortWith(compareBy({ !it.isBill }, { it.startIdx }, { it.endIdx }))

        // 事件横条：竖排紧挨堆叠（最多 3 条）；跨天段方角衔接连成一条直线，起始端带时钟图标
        val barH = 16.dp
        events.take(3).forEachIndexed { slot, ev ->
            val x = cellW * ev.startIdx + 1.dp
            val w = cellW * (ev.endIdx - ev.startIdx + 1) - 2.dp
            val shape = when {
                ev.trueStart && ev.trueEnd -> RoundedCornerShape(4.dp)
                ev.trueStart -> RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp)
                ev.trueEnd -> RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)
                else -> RoundedCornerShape(0.dp)
            }
            val isBill = ev.record.type == "BILL"
            val barColor = if (isBill) {
                if (ev.record.settlement == "SETTLED") colorBillSettled().copy(alpha = 0.88f)
                else colorBillUnsettled().copy(alpha = 0.88f)
            } else {
                colorTodoBar().copy(alpha = 0.85f)
            }
            val isSpanStart = ev.trueStart && !ev.isBill
            Box(
                Modifier
                    .offset(x = x, y = 22.dp + barH * slot + 2.dp * slot)
                    .width(w)
                    .height(barH)
                    .background(barColor, shape)
                    .clickable { onSelect(week.getOrNull(ev.startIdx)) },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (isSpanStart) {
                        Icon(
                            Icons.Outlined.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(10.dp),
                            tint = Color.White,
                        )
                    }
                    Text(
                        text = if (isBill) "¥${formatMoney(ev.record.amount)}" else (ev.record.title ?: "待办"),
                        fontSize = 8.sp,
                        lineHeight = 10.sp,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // 超 3 条时的数量提示
        if (events.size > 3) {
            Text(
                "+${events.size - 3}",
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 8.dp, bottom = 2.dp),
            )
        }
    }
}

private fun kotlinx.datetime.LocalDate.dayOfMonthDiff(other: kotlinx.datetime.LocalDate): Int =
    (this.toEpochDays() - other.toEpochDays()).toInt()
