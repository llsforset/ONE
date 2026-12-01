package com.lensen.one.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import com.lensen.one.ui.TodoCard
import com.lensen.one.ui.formatMoney

// 事件颜色：未结算账目=红、已结算账目=绿、待办=紫
private val ColorRed = Color(0xFFE53935)
private val ColorGreen = Color(0xFF43A047)
private val ColorPurple = Color(0xFF8E24AA)

private fun eventColor(r: RecordView): Color = when {
    r.type == "TODO" -> ColorPurple
    r.settlement == "SETTLED" -> ColorGreen
    else -> ColorRed
}

/**
 * 日历（苹果日历式）：格子里直接显示当日事件条（账单显示金额，待办显示名称）；
 * 账单优先排列；点格子查看下方详情条目。右下角双入口：记账（绿）/ 记代办（紫）。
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
            showMessage("加载月账目失败")
        }
    }

    fun dayRecords(date: kotlinx.datetime.LocalDate): List<RecordView> {
        val prefix = DateUtil.at(date).take(10)
        // 账单排在待办前面（账单优先）
        val bills = records.filter { it.occurAt?.startsWith(prefix) == true && it.type == "BILL" }
        val todos = records.filter { it.occurAt?.startsWith(prefix) == true && it.type == "TODO" }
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

            // 苹果日历式：格子里直接显示当日事件
            DateUtil.monthGrid(month).chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    repeat(7) { idx ->
                        val date = week.getOrNull(idx)
                        Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                            if (date != null) {
                                val isToday = date == DateUtil.today()
                                val isSelected = date == selected
                                val dayRecords = dayRecords(date)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            when {
                                                isSelected -> MaterialTheme.colorScheme.primaryContainer
                                                isToday -> MaterialTheme.colorScheme.surfaceVariant
                                                else -> Color.Transparent
                                            },
                                            RoundedCornerShape(8.dp),
                                        )
                                        .clickable { selected = date }
                                        .padding(vertical = 3.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        "${date.dayOfMonth}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    )
                                    // 格子内事件条：最多 2 条，账单优先
                                    dayRecords.take(2).forEach { r ->
                                        Box(
                                            Modifier
                                                .padding(horizontal = 3.dp, vertical = 1.dp)
                                                .fillMaxWidth()
                                                .background(eventColor(r).copy(alpha = 0.16f), RoundedCornerShape(3.dp)),
                                        ) {
                                            Text(
                                                text = if (r.type == "TODO") (r.title ?: "待办").take(4)
                                                else formatMoney(r.amount),
                                                fontSize = 8.sp,
                                                lineHeight = 10.sp,
                                                color = eventColor(r),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 3.dp),
                                            )
                                        }
                                    }
                                    if (dayRecords.size > 2) {
                                        Text(
                                            "+${dayRecords.size - 2}",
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

            // 详情条目：选中日期的详细列表
            val selPrefix = DateUtil.at(selected).take(10)
            val dayList = records.filter { it.occurAt?.startsWith(selPrefix) == true }
            Text(
                "${selected.monthNumber} 月 ${selected.dayOfMonth} 日 · 详情条目",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
            )
            if (dayList.isEmpty()) {
                Text(
                    "这一天没有账目与待办",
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

        // 右下角双入口：等宽、颜色区分（记账=墨绿 / 记代办=紫）
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).width(118.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ExtendedFloatingActionButton(
                onClick = onAddTodo,
                modifier = Modifier.fillMaxWidth(),
                containerColor = Color(0xFFEFE4F7),
                contentColor = ColorPurple,
                icon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                text = { Text("记代办") },
            )
            ExtendedFloatingActionButton(
                onClick = onAddBill,
                modifier = Modifier.fillMaxWidth(),
                containerColor = ColorGreen.copy(alpha = 0.18f),
                contentColor = ColorGreen,
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text("记账") },
            )
        }
    }
}
