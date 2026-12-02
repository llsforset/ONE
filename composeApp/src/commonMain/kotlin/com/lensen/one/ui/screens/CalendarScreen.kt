package com.lensen.one.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lensen.one.data.OneRepository
import com.lensen.one.data.RecordView
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.RecordCard
import com.lensen.one.ui.OnePalette
import com.lensen.one.ui.OneColors
import com.lensen.one.ui.TodoCard
import com.lensen.one.ui.formatMoney

// 事件颜色：未结算账目=红、已结算账目=绿、待办=紫
@Composable
private fun oneColors(): com.lensen.one.ui.OneColors = OnePalette.colors

@Composable
private fun billColor(r: RecordView): Color =
    if (r.settlement == "SETTLED") oneColors().billSettled else oneColors().billUnsettled

private fun dateStr(r: RecordView) = r.occurAt?.take(10) ?: ""

private fun isMultiDay(r: RecordView): Boolean = r.endAt != null

/**
 * 日历（苹果日历式）：
 * - 格子放大；事件条直接画在格子里：账单=红（未结算）/绿（已结算）显示金额，待办=紫色显示名称
 * - 跨天待办在同周内连成一条；点格子查看下方「详情条目」
 * - 右下角双入口：记账（绿）/ 记代办（紫），等宽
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
        // 待办覆盖判定：开始日命中，或跨天区间包含该日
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

            // 苹果式周行：日期数字 + 格内事件条；跨天待办在同周连成一片
            DateUtil.monthGrid(month).chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth().height(76.dp)) {
                    repeat(7) { idx ->
                        val date = week.getOrNull(idx)
                        Box(
                            Modifier.weight(1f).fillMaxHeight().padding(1.dp),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            if (date != null) {
                                val isToday = date == DateUtil.today()
                                val isSelected = date == selected
                                val dayRecords = recordsOn(date)
                                val bills = dayRecords.filter { it.type == "BILL" }
                                val spanned = dayRecords.filter { it.type == "TODO" }

                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            when {
                                                isSelected -> MaterialTheme.colorScheme.primaryContainer
                                                isToday -> MaterialTheme.colorScheme.surfaceVariant
                                                else -> Color.Transparent
                                            },
                                            RoundedCornerShape(8.dp),
                                        )
                                        .clickable { selected = date }
                                        .padding(vertical = 3.dp, horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        "${date.dayOfMonth}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    )
                                    // 单日账单条（红=未结算 / 绿=已结算，显示金额）
                                    bills.take(1).forEach { b ->
                                        EventBar(
                                            color = billColor(b),
                                            text = formatMoney(b.amount),
                                            roundStart = true,
                                            roundEnd = true,
                                        )
                                    }
                                    // 跨天待办连条：起始日显示名称，延续段为空条
                                    spanned.forEach { t ->
                                        val isStart = dateStr(t) == DateUtil.at(date).take(10)
                                        val isEnd = !continuesAfter(date, t, week)
                                        EventBar(
                                            color = Color(0xFFEFD9F7),
                                            text = t.title ?: "待办",
                                            roundStart = isStart,
                                            roundEnd = isEnd,
                                        )
                                    }
                                    if (bills.size > 1 || spanned.size > 1) {
                                        Text(
                                            "+${bills.size + spanned.size - 1}",
                                            fontSize = 8.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 详情条目：选中日期的详细列表（账单卡片 / 待办卡片分开渲染）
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
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).width(118.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ExtendedFloatingActionButton(
                onClick = onAddTodo,
                modifier = Modifier.fillMaxWidth(),
                containerColor = oneColors().todoFabContainer,
                contentColor = oneColors().todo,
                icon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                text = { Text("记代办") },
            )
            ExtendedFloatingActionButton(
                onClick = onAddBill,
                modifier = Modifier.fillMaxWidth(),
                containerColor = oneColors().billFabContainer,
                contentColor = oneColors().billFabContent,
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text("记账") },
            )
        }
    }
}

/** 该待办是否延续到本周之后（用于圆角判断） */
private fun continuesAfter(date: kotlinx.datetime.LocalDate, r: RecordView, week: List<kotlinx.datetime.LocalDate?>): Boolean {
    val endStr = r.endAt?.take(10) ?: return false
    val last = week.lastOrNull { it != null } ?: return false
    return endStr > DateUtil.at(last).take(10)
}

/** 格子内事件条：圆角参数控制跨天连条的视觉衔接 */
@Composable
private fun EventBar(
    color: Color,
    text: String,
    roundStart: Boolean,
    roundEnd: Boolean,
) {
    val shape = when {
        roundStart && roundEnd -> RoundedCornerShape(4.dp)
        roundStart -> RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp)
        roundEnd -> RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)
        else -> RoundedCornerShape(0.dp)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .background(color.copy(alpha = 0.16f), shape),
    ) {
        if (text.isNotBlank()) {
            Text(
                text,
                fontSize = 8.sp,
                lineHeight = 10.sp,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 3.dp),
            )
        } else {
            Spacer(Modifier.height(10.dp))
        }
    }
}
