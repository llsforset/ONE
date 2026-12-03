package com.lensen.one.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lensen.one.data.RecordView
import com.lensen.one.ui.OnePalette
import com.lensen.one.ui.formatAmount
import kotlinx.datetime.LocalDate
import kotlin.math.roundToLong

/** 一个范围（整月或某个人）内的账目统计，金额以分计 */
class BillStats {
    var transferCount = 0
    var transferCents = 0L
    var repayCount = 0
    var repayCents = 0L
    var settledCount = 0
    var settledCents = 0L
    var unsettledCount = 0
    var unsettledCents = 0L
}

private class PersonStats(val key: String, val name: String, val stats: BillStats)

/** 按月统计：转账日、还款日落在本月的已生效账单，并按人汇总 */
private fun summarize(records: List<RecordView>, month: LocalDate): Pair<BillStats, List<PersonStats>> {
    val prefix = "${month.year}-${(month.month.ordinal + 1).toString().padStart(2, '0')}"
    val total = BillStats()
    val byPerson = LinkedHashMap<String, PersonStats>()
    for (r in records) {
        if (r.type != "BILL") continue
        val cents = (r.amount * 100).roundToLong()
        val key = r.personId?.toString() ?: "name:${r.personName}"
        val person = byPerson.getOrPut(key) { PersonStats(key, r.personName, BillStats()) }
        if (r.occurAt?.startsWith(prefix) == true) {
            for (s in listOf(total, person.stats)) {
                s.transferCount++
                s.transferCents += cents
            }
        }
        if (r.repayAt?.startsWith(prefix) == true) {
            val settled = r.settlement == "SETTLED"
            for (s in listOf(total, person.stats)) {
                s.repayCount++
                s.repayCents += cents
                if (settled) {
                    s.settledCount++
                    s.settledCents += cents
                } else {
                    s.unsettledCount++
                    s.unsettledCents += cents
                }
            }
        }
    }
    val rows = byPerson.values.sortedWith(
        compareByDescending<PersonStats> { it.stats.transferCents }.thenBy { it.name },
    )
    return total to rows
}

/**
 * 账目总览：本月转账了多少、本月应还款多少、应还款里已结算/未结算各多少，下面按人列出同样的数字。
 * 数据直接取自日历已加载的当月账单。管理员看全租户；成员只看自己名下的账，而且只有转账（拿不到还款时间）。
 * 配色：转账靛蓝、应还款琥珀、已结算绿、未结算红，四种语义各一色。
 */
@Composable
fun BillOverviewScreen(
    month: LocalDate,
    records: List<RecordView>,
    showRepay: Boolean,
    onClose: () -> Unit,
    ownPersonId: Long? = null,
) {
    val scoped = remember(records, showRepay, ownPersonId) {
        if (showRepay) records else records.filter { it.type == "BILL" && it.personId == ownPersonId }
    }
    val (total, persons) = remember(month, scoped) { summarize(scoped, month) }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭")
                }
                Column {
                    Text("账目总览", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "${month.year} 年 ${month.month.ordinal + 1} 月",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item { SummaryCard(total, showRepay) }
                if (persons.isEmpty()) {
                    item {
                        Text(
                            "本月没有账目",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                } else {
                    item { TableHeader(showRepay) }
                    items(persons, key = { it.key }) { PersonRow(it, showRepay) }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun SummaryCard(total: BillStats, showRepay: Boolean) {
    val one = OnePalette.colors
    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth()) {
                StatCell("本月转账", total.transferCount, total.transferCents, Modifier.weight(1f), one.overviewTransfer)
                if (showRepay) {
                    StatCell("本月应还款", total.repayCount, total.repayCents, Modifier.weight(1f), one.overviewRepay)
                }
            }
            if (showRepay) {
                HorizontalDivider()
                Text(
                    "应还款里",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.fillMaxWidth()) {
                    StatCell("已结算", total.settledCount, total.settledCents, Modifier.weight(1f), one.billSettled)
                    StatCell("未结算", total.unsettledCount, total.unsettledCents, Modifier.weight(1f), one.billUnsettled)
                }
            }
        }
    }
}

/** 一个统计格：色点 + 彩色标签，笔数加粗，金额跟标签同色 */
@Composable
private fun StatCell(label: String, count: Int, cents: Long, modifier: Modifier = Modifier, tint: Color) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(8.dp).background(tint, CircleShape))
            Text(label, style = MaterialTheme.typography.bodySmall, color = tint)
        }
        Text("$count 笔", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "¥${formatAmount(cents)}",
            style = MaterialTheme.typography.bodyMedium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 列宽：姓名占 1.1，其余每列 1；成员端只有转账一列时贴右对齐 */
private const val NAME_WEIGHT = 1.1f

@Composable
private fun TableHeader(showRepay: Boolean) {
    val one = OnePalette.colors
    val labelStyle = MaterialTheme.typography.labelMedium
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth()) {
        Text("按人", style = labelStyle, color = neutral, modifier = Modifier.weight(if (showRepay) NAME_WEIGHT else 1f))
        Text(
            "转账",
            style = labelStyle,
            color = one.overviewTransfer,
            textAlign = if (showRepay) TextAlign.Center else TextAlign.End,
            modifier = Modifier.weight(1f),
        )
        if (showRepay) {
            Text("应还款", style = labelStyle, color = one.overviewRepay, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            Text("结算", style = labelStyle, color = neutral, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun PersonRow(row: PersonStats, showRepay: Boolean) {
    val one = OnePalette.colors
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            row.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(if (showRepay) NAME_WEIGHT else 1f),
        )
        CountAmountCell(
            row.stats.transferCount,
            row.stats.transferCents,
            if (showRepay) Modifier.weight(1f) else Modifier,
            one.overviewTransfer,
        )
        if (showRepay) {
            CountAmountCell(row.stats.repayCount, row.stats.repayCents, Modifier.weight(1f), one.overviewRepay)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("已结 ${row.stats.settledCount}", style = MaterialTheme.typography.bodySmall, color = one.billSettled)
                Text("未结 ${row.stats.unsettledCount}", style = MaterialTheme.typography.bodySmall, color = one.billUnsettled)
            }
        }
    }
    HorizontalDivider()
}

@Composable
private fun CountAmountCell(count: Int, cents: Long, modifier: Modifier, tint: Color) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$count 笔", style = MaterialTheme.typography.bodyMedium)
        Text("¥${formatAmount(cents)}", style = MaterialTheme.typography.bodySmall, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
