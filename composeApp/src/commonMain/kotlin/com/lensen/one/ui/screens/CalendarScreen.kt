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

        // 事件条：两行固定槽位紧挨堆叠——第一行账单（红/绿），第二行跨天待办（紫连条）
        val barH = 16.dp
        val barGap = 2.dp
        val barTop = 22.dp

        // 第一行：单日账单条（每天最多 1 条，红=未结算 / 绿=已结算，显示金额）
        for (idx in 0..6) {
            val date = week.getOrNull(idx) ?: continue
            val prefix = DateUtil.at(date).take(10)
            val bill = records.firstOrNull {
                it.type == "BILL" && it.occurAt?.startsWith(prefix) == true
            } ?: continue
            val settled = bill.settlement == "SETTLED"
            Box(
                Modifier
                    .offset(x = cellW * idx + 1.dp, y = barTop)
                    .width(cellW - 3.dp)
                    .height(barH)
                    .background(
                        if (settled) Color(0xFF2E9E6B) else Color(0xFFE55348),
                        RoundedCornerShape(4.dp),
                    )
                    .clickable { onSelect(date) },
            ) {
                Text(
                    "¥${formatMoney(bill.amount)}",
                    fontSize = 8.sp,
                    color = Color.White,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 4.dp),
                )
            }
        }

        // 第二行：跨天待办连条（同周内连成一条直线，起始端带时钟图标）
        records.filter { it.type == "TODO" && isMultiDay(it) }.forEach { t ->
            val occurDate = kotlinx.datetime.LocalDate.parse(dateStr(t))
            val endDate = kotlinx.datetime.LocalDate.parse(t.endAt!!.take(10))
            if (endDate < firstDate || occurDate > lastDate) return@forEach
            val sIdx = maxOf(0, occurDate.toEpochDays() - firstDate.toEpochDays())
            val eIdx = minOf(6, maxOf(0, endDate.toEpochDays() - firstDate.toEpochDays()))
            val startsHere = occurDate >= firstDate
            val endsHere = endDate <= lastDate
            val shape = when {
                startsHere && endsHere -> RoundedCornerShape(4.dp)
                startsHere -> RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp)
                endsHere -> RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)
                else -> RoundedCornerShape(0.dp)
            }
            Box(
                Modifier
                    .offset(x = cellW * sIdx + 1.dp, y = barTop + barH + barGap)
                    .width(cellW * (eIdx - sIdx + 1) - 2.dp)
                    .height(barH)
                    .background(Color(0xFFB65CD6), shape)
                    .clickable { onSelect(week.getOrNull(sIdx)) },
            ) {
                if (startsHere) {
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(10.dp),
                            tint = Color.White,
                        )
                        Text(
                            t.title ?: "待办",
                            fontSize = 8.sp,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}



private fun isMultiDay(r: RecordView): Boolean = r.endAt != null

