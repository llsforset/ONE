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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.dp
import com.lensen.one.data.OneRepository
import com.lensen.one.data.RecordView
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.RecordCard

/**
 * 日历：账单标记=实心墨绿点，待办标记=紫色空心圈；同日两者都有时账单优先显示。
 * 右下角两个等宽入口：记账（墨绿）/ 记代办（紫色），颜色区分。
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
        return records.filter { it.occurAt?.startsWith(prefix) == true }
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
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    repeat(7) { idx ->
                        val date = week.getOrNull(idx)
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            if (date != null) {
                                val isToday = date == DateUtil.today()
                                val isSelected = date == selected
                                val dayRecords = dayRecords(date)
                                val hasBill = dayRecords.any { it.type == "BILL" }
                                val hasTodo = dayRecords.any { it.type == "TODO" }
                                Column(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .background(
                                            when {
                                                isSelected -> MaterialTheme.colorScheme.primary
                                                isToday -> MaterialTheme.colorScheme.primaryContainer
                                                else -> Color.Transparent
                                            },
                                            CircleShape,
                                        )
                                        .clickable { selected = date },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        "${date.dayOfMonth}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    )
                                    // 标记：账单=实心墨绿点（优先），待办=紫色空心圈
                                    when {
                                        hasBill -> Box(
                                            Modifier.size(5.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                                        )
                                        hasTodo -> Box(
                                            Modifier.size(6.dp).border(1.5.dp, Color(0xFF6A1B9A), CircleShape),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val selPrefix = DateUtil.at(selected).take(10)
            val dayList = records.filter { it.occurAt?.startsWith(selPrefix) == true }
            Text(
                "${selected.monthNumber} 月 ${selected.dayOfMonth} 日 · 账目与待办",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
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
                    items(dayList, key = { it.id }) { RecordCard(it) }
                }
            }
        }

        // 右下角双入口：等宽、颜色区分（记账=主题色 / 记代办=紫色）
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).width(118.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ExtendedFloatingActionButton(
                onClick = onAddTodo,
                modifier = Modifier.fillMaxWidth(),
                containerColor = Color(0xFFEFE4F7),
                contentColor = Color(0xFF6A1B9A),
                icon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                text = { Text("记代办") },
            )
            ExtendedFloatingActionButton(
                onClick = onAddBill,
                modifier = Modifier.fillMaxWidth(),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.primary,
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text("记账") },
            )
        }
    }
}
