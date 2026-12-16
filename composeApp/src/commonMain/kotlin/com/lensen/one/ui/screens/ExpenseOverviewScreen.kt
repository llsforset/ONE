package com.lensen.one.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import com.lensen.one.data.SessionExpiredException
import com.lensen.one.data.isExpense
import com.lensen.one.ui.BackHandler
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.EmptyHint
import com.lensen.one.ui.OnePalette
import com.lensen.one.ui.RecordCard
import com.lensen.one.ui.formatAmount
import com.lensen.one.ui.nameWithNote
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.math.roundToLong

/** 报销总览当前这一期所在的页号。页号没有上下限，往两边都能一直翻，所以放在一个很大的数的正中间 */
private const val EXPENSE_HOME_PAGE = 1 shl 20

/**
 * 报销总览的统计周期：一个自然月，1 日到月末，和日历顶上的月份对得上。
 * 账目总览另有一套周期（[BillPeriod]，上月 29 日 ~ 本月 28 日），两边各算各的，互不影响
 */
data class ExpensePeriod(val start: LocalDate, val end: LocalDate) {

    /** 往前 / 往后数几期（一期就是一个月） */
    fun shifted(months: Int): ExpensePeriod = of(DateUtil.addMonths(start, months))

    /** 「2026 年 12 月」，和日历顶上的月份一个写法 */
    val label: String
        get() = "${start.year} 年 ${start.monthNumber} 月"

    /** 从这一期到 [other] 隔了几期：往后是正数，往前是负数 */
    fun monthsTo(other: ExpensePeriod): Int =
        (other.end.year - end.year) * 12 + other.end.monthNumber - end.monthNumber

    companion object {
        /** date 所在的那个自然月（传哪一天都行，按它的年月算） */
        fun of(date: LocalDate): ExpensePeriod {
            val first = LocalDate(date.year, date.monthNumber, 1)
            val last = DateUtil.addMonths(first, 1).plus(-1, DateTimeUnit.DAY)
            return ExpensePeriod(first, last)
        }
    }
}

/** 一个数：几笔、多少钱（分） */
private class ExpCell(val count: Int, val cents: Long)

/** 一批报销单的三个数：一共多少、其中已结算多少、待结算多少 */
private class ExpStats(val total: ExpCell, val settled: ExpCell, val unsettled: ExpCell) {
    companion object {
        private fun cell(list: List<RecordView>) = ExpCell(list.size, list.sumOf { (it.amount * 100).roundToLong() })

        fun of(list: List<RecordView>): ExpStats {
            val settled = list.filter { it.settlement == "SETTLED" }
            val unsettled = list.filter { it.settlement != "SETTLED" }
            return ExpStats(cell(list), cell(settled), cell(unsettled))
        }
    }
}

/** 看哪一种结算状态（点汇总卡的哪一行） */
private enum class SettleState { ANY, SETTLED, UNSETTLED }

/** 按提交人汇总的一行 */
private class SubmitterStats(val key: Long, val name: String, val realName: String?, val stats: ExpStats)

private fun bySubmitter(list: List<RecordView>): List<SubmitterStats> =
    list.groupBy { it.submittedByMemberId }
        .map { (id, rows) ->
            SubmitterStats(id, rows.first().submittedByName, rows.first().submittedByRealName, ExpStats.of(rows))
        }
        .sortedWith(compareByDescending<SubmitterStats> { it.stats.total.cents }.thenBy { it.name })

/** 点进去看的一页：谁的、哪一期（null = 总的）、哪一种结算状态 */
private class ExpDrill(
    val title: String,
    val subtitle: String,
    val submitter: Long? = null,
    val period: ExpensePeriod? = null,
    val state: SettleState = SettleState.ANY,
) {
    fun pick(list: List<RecordView>): List<RecordView> = list.filter {
        (submitter == null || it.submittedByMemberId == submitter) &&
            it.occurAt.inScope(period) &&
            when (state) {
                SettleState.ANY -> true
                SettleState.SETTLED -> it.settlement == "SETTLED"
                SettleState.UNSETTLED -> it.settlement != "SETTLED"
            }
    }
}

/** 报销日期（yyyy-MM-dd 开头）在不在这一期（这个月）里；period 为空 = 总的（不分周期） */
private fun String?.inScope(period: ExpensePeriod?): Boolean {
    val day = this?.take(10) ?: return false
    if (period == null) return true
    return day >= period.start.toString() && day <= period.end.toString()
}

/**
 * 报销总览（报销视图里顶上的那四个字，对应账目视图的账目总览）。只看已经通过的报销单，数据和账目总览不一样：
 * - 汇总卡：一共报了多少、其中已结算多少、待结算多少，本期和总的各一列，每个数都能点进去看是哪几笔
 * - 当前待结算（不分周期）：谁的报销通过了还没结，一人一行，点进去是哪几笔，卡片上可以直接「标记已结」
 * - 按人：这一期（或总的）每个人报了几笔、已结算多少、待结算多少，点名字、点某一格都能点进去
 * 管理员看全团队；成员只看自己提交的，没有「当前待结算」和「按人」，直接是自己这一期的报销单。
 * 待审核、被驳回的不在这里，在「审核」页里。一期就是一个自然月（见 [ExpensePeriod]），左右滑翻期
 */
@Composable
fun ExpenseOverviewScreen(
    /** 刚打开时看哪一期：日历停在当月就是当前这个月，停在别的月份就是那个月 */
    initialPeriod: ExpensePeriod,
    onClose: () -> Unit,
    repo: OneRepository,
    isAdmin: Boolean,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onChanged: () -> Unit = {},
    onOpenRecord: (Long) -> Unit,
    /** 数据有变动（别人提交了、自己改了结算）时重新取 */
    refreshTick: Int = 0,
) {
    val currentPeriod = remember { ExpensePeriod.of(DateUtil.today()) }
    // 左右滑动翻期（和日历翻月一样）：当前这一期在中间那一页，往两边都能一直翻
    val pager = rememberPagerState(initialPage = EXPENSE_HOME_PAGE + currentPeriod.monthsTo(initialPeriod)) { Int.MAX_VALUE }
    /** 翻到哪一页了：拖着的时候过了半页就算翻过去，顶上的周期和箭头跟着换 */
    var page by remember { mutableIntStateOf(pager.currentPage) }
    fun periodOf(p: Int): ExpensePeriod = currentPeriod.shifted(p - EXPENSE_HOME_PAGE)
    val period = periodOf(page)
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page = it }
    }
    /** 「按人」看这一期还是总的 */
    var allScope by remember { mutableStateOf(false) }
    var drill by remember { mutableStateOf<ExpDrill?>(null) }
    val scope = rememberCoroutineScope()

    /** 翻到某一期：点箭头和「回到本期」。隔了好几期就直接跳过去，一页页翻太慢 */
    fun goPeriod(target: Int) {
        scope.launch {
            if (abs(target - pager.settledPage) > 1) pager.scrollToPage(target) else pager.animateScrollToPage(target)
        }
    }

    /** 全部已通过的报销单；null = 还没取回来 */
    var loaded by remember { mutableStateOf<List<RecordView>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var loadTick by remember { mutableIntStateOf(0) }
    // 在这里改过结算的：先在本地覆盖，重新取回来以后以服务端的为准
    var overrides by remember { mutableStateOf<Map<Long, RecordView>>(emptyMap()) }
    fun applied(list: List<RecordView>): List<RecordView> =
        if (overrides.isEmpty()) list else list.map { overrides[it.id] ?: it }

    LaunchedEffect(loadTick, refreshTick) {
        try {
            loaded = repo.recordsExpenses()
            overrides = emptyMap()
            loadFailed = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: SessionExpiredException) {
            onSessionExpired()
        } catch (e: Exception) {
            loadFailed = true
        }
    }

    val scoped = remember(loaded, overrides) { applied(loaded ?: emptyList()).filter { it.isExpense } }
    val allStats = remember(scoped) { ExpStats.of(scoped) }
    // 当前待结算：不分周期，已经通过、还没结的
    val unsettled = remember(scoped) { scoped.filter { it.settlement != "SETTLED" } }
    // 一人一行（列表的 lambda 里不能调 remember，先在外面算好）
    val unsettledRows = remember(unsettled) { bySubmitter(unsettled) }

    // 返回键：在点进去的那一页就回到总览，在总览就关掉总览（不然会直接退出 App）
    BackHandler(enabled = true) {
        if (drill != null) drill = null else onClose()
    }

    /** 卡片上直接切换结算状态（只有管理员才给这个按钮） */
    fun toggleSettled(record: RecordView) {
        val target = record.settlement != "SETTLED"
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                val updated = repo.setSettled(record, target)
                overrides = overrides + (updated.id to updated)
                showMessage(if (target) "已标记结清" else "已改回待结算")
                onChanged()
                loadTick++
            }
        }
    }

    val allScopeText = "全部（不分周期）"
    val current = drill

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (current != null) {
                    IconButton(onClick = { drill = null }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                    }
                } else {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Outlined.Close, contentDescription = "关闭")
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        if (current != null) current.title else "报销总览",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        when {
                            current != null -> current.subtitle
                            period == currentPeriod -> "${period.label} · 本期"
                            else -> period.label
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // 翻期：点箭头往前 / 往后一次一期，列表上左右滑也行；不在当前这一期时可以一键回来
                if (current == null) {
                    if (page != EXPENSE_HOME_PAGE) {
                        TextButton(onClick = { goPeriod(EXPENSE_HOME_PAGE) }) { Text("回到本期") }
                    }
                    IconButton(onClick = { goPeriod(pager.settledPage - 1) }) {
                        Icon(Icons.Outlined.ChevronLeft, contentDescription = "上一期")
                    }
                    IconButton(onClick = { goPeriod(pager.settledPage + 1) }) {
                        Icon(Icons.Outlined.ChevronRight, contentDescription = "下一期")
                    }
                }
            }

            when {
                loaded == null && loadFailed -> Column(
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("报销加载失败", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { loadTick++ }) { Text("重试") }
                }
                loaded == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("加载中…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                current != null -> {
                    val list = remember(current, scoped) { current.pick(scoped) }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "head") {
                            Text(
                                "共 ${list.size} 笔 · ¥${formatAmount(list.sumOf { (it.amount * 100).roundToLong() })}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                        }
                        if (list.isEmpty()) {
                            item(key = "empty") { EmptyLine("这里还没有报销单") }
                        }
                        // 最新的在前
                        items(list.sortedByDescending { it.occurAt ?: "" }, key = { it.id }) { r ->
                            // 这里都是已通过的：状态徽章留给结算徽章，不用再挂「已审核」
                            RecordCard(
                                r,
                                showStatus = false,
                                showSubmitter = true,
                                onClick = { onOpenRecord(r.id) },
                                onToggle = if (isAdmin) {
                                    { toggleSettled(r) }
                                } else null,
                            )
                        }
                    }
                }
                else -> {
                    // 一页一期，左右滑动翻期（和日历翻月一样，跟着手指走）；每一页算自己那一期的数
                    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { p ->
                        val pagePeriod = periodOf(p)
                        val inPeriod = remember(scoped, pagePeriod) { scoped.filter { it.occurAt.inScope(pagePeriod) } }
                        val pageStats = remember(inPeriod) { ExpStats.of(inPeriod) }
                        // 「按人」的行：本期 / 总的各算各的（列表的 lambda 里不能调 remember，先在外面算好）
                        val personRows = remember(scoped, allScope, pagePeriod) {
                            bySubmitter(if (allScope) scoped else inPeriod)
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // 一张报销单都没有：只提示一句，不给「报销费用」的入口（提交报销在日历底下的按钮里）
                            if (scoped.isEmpty()) {
                                item {
                                    EmptyHint(
                                        if (isAdmin) "还没有报销。有人提交报销并通过审核后，会汇总在这里"
                                        else "还没有通过的报销。提交报销并通过审核后，会显示在这里",
                                    )
                                }
                            }
                            if (scoped.isNotEmpty()) {
                                item(key = "summary") {
                                    SummaryCard(
                                        current = pageStats,
                                        all = allStats,
                                        onDrill = { allTime, state ->
                                            val (periodUsed, scopeText) = if (allTime) null to allScopeText else pagePeriod to pagePeriod.label
                                            val what = when (state) {
                                                SettleState.ANY -> "报销"
                                                SettleState.SETTLED -> "已结算"
                                                SettleState.UNSETTLED -> "待结算"
                                            }
                                            drill = ExpDrill(
                                                if (allTime) "总的$what" else "本期$what",
                                                scopeText,
                                                period = periodUsed,
                                                state = state,
                                            )
                                        },
                                    )
                                }

                                if (isAdmin) {
                                    item(key = "unsettled-title") {
                                        SectionTitle("当前待结算", "已经通过、还没结的报销，不分周期")
                                    }
                                    if (unsettled.isEmpty()) {
                                        item(key = "unsettled-empty") {
                                            Text(
                                                "目前没有待结算的报销",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(vertical = 12.dp),
                                            )
                                        }
                                    } else {
                                        item(key = "unsettled-head") {
                                            Row(
                                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                Text(
                                                    "共 ${unsettled.size} 笔 · ¥${formatAmount(allStats.unsettled.cents)}",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                        }
                                        items(unsettledRows, key = { "unsettled:${it.key}" }) { s ->
                                            OutstandingRow(s) {
                                                drill = ExpDrill(
                                                    "${s.name} · 待结算",
                                                    "当前待结算",
                                                    submitter = s.key,
                                                    state = SettleState.UNSETTLED,
                                                )
                                            }
                                        }
                                    }

                                    // 按人：这一期 / 总的
                                    item(key = "persons-title") {
                                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text("按人", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                                Text(
                                                    if (allScope) "不分周期；点名字看这个人全部的报销，点某一格只看那一列"
                                                    else "点名字看这个人这一期的报销，点某一格只看那一列",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                ExpenseScope.entries.forEach { s ->
                                                    FilterChip(selected = allScope == s.all, onClick = { allScope = s.all }, label = { Text(s.label) })
                                                }
                                            }
                                        }
                                    }
                                    item(key = "persons-head") { PersonTableHead() }
                                    items(personRows, key = { "person:${if (allScope) "all" else "period"}:${it.key}" }) { s ->
                                        PersonRow(s, allScope, pagePeriod) { state ->
                                            drill = when {
                                                // 总的范围里「待结算」就是当前待结算
                                                allScope && state == SettleState.UNSETTLED ->
                                                    ExpDrill("${s.name} · 待结算", "当前待结算", submitter = s.key, state = state)
                                                else -> ExpDrill(
                                                    "${s.name}${if (allScope) "" else " · 本期"}",
                                                    if (allScope) allScopeText else pagePeriod.label,
                                                    submitter = s.key,
                                                    period = if (allScope) null else pagePeriod,
                                                    state = state,
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    // 成员：只有自己提交的，直接列出来
                                    item(key = "list-title") {
                                        SectionTitle(
                                            if (pagePeriod == currentPeriod) "本期报销" else "这一期的报销",
                                            "待审核、被驳回的在「审核」里",
                                        )
                                    }
                                    items(inPeriod.sortedByDescending { it.occurAt ?: "" }, key = { it.id }) { r ->
                                        RecordCard(r, showStatus = false, onClick = { onOpenRecord(r.id) })
                                    }
                                }
                            }
                            item(key = "bottom") { Spacer(Modifier.height(24.dp)) }
                        }
                    }
                }
            }
        }
    }
}

private enum class ExpenseScope(val label: String, val all: Boolean) {
    PERIOD("本期", false),
    ALL("总的", true),
}

/** 汇总卡：三行（报销合计 / 已结算 / 待结算）× 两列（本期 / 总的），每个数都能点进去看是哪几笔 */
@Composable
private fun SummaryCard(current: ExpStats, all: ExpStats, onDrill: (allTime: Boolean, state: SettleState) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle = MaterialTheme.typography.labelMedium
    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(0.9f))
                Text("本期", style = labelStyle, color = muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Text("总的", style = labelStyle, color = muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
            SummaryRow("报销合计", null, current.total, all.total) { onDrill(it, SettleState.ANY) }
            HorizontalDivider()
            SummaryRow("已结算", OnePalette.colors.billSettled, current.settled, all.settled) { onDrill(it, SettleState.SETTLED) }
            SummaryRow("待结算", OnePalette.colors.billUnsettled, current.unsettled, all.unsettled) { onDrill(it, SettleState.UNSETTLED) }
        }
    }
}

@Composable
private fun SummaryRow(
    label: String,
    tint: Color?,
    current: ExpCell,
    all: ExpCell,
    /** allTime：点的是本期（false）还是总的（true） */
    onClick: (allTime: Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(0.9f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // 色点为空（合计那一行）也占同样的位置，三行的文字对得齐
            Box(Modifier.size(8.dp).background(tint ?: Color.Transparent, CircleShape))
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        StatCell(current.count, current.cents, Modifier.weight(1f)) { onClick(false) }
        StatCell(all.count, all.cents, Modifier.weight(1f)) { onClick(true) }
    }
}

/** 「当前待结算」里的一个人：名字 · 几笔 · 多少钱。整行可点，看是哪几笔 */
@Composable
private fun OutstandingRow(s: SubmitterStats, onClick: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            nameWithNote(s.name, s.realName),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            "${s.stats.unsettled.count} 笔 · ¥${formatAmount(s.stats.unsettled.cents)}",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
        )
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, modifier = Modifier.size(18.dp), tint = muted)
    }
    HorizontalDivider()
}

/** 点进去的入口：没有笔数的格子不给点（点进去也是空的） */
private fun openIf(count: Int, onDrill: () -> Unit): (() -> Unit)? = onDrill.takeIf { count > 0 }

// 列宽：名字 1.1，笔数 / 已结算 / 待结算各 1
private const val SUBMITTER_WEIGHT = 1.1f

/** 「按人」的表头：提交人 ｜ 全部 ｜ 已结算 ｜ 待结算 */
@Composable
private fun PersonTableHead() {
    val labelStyle = MaterialTheme.typography.labelMedium
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth()) {
        Text("提交人", style = labelStyle, color = neutral, modifier = Modifier.weight(SUBMITTER_WEIGHT))
        Text("全部", style = labelStyle, color = neutral, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        Text("已结算", style = labelStyle, color = OnePalette.colors.billSettled, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        Text("待结算", style = labelStyle, color = OnePalette.colors.billUnsettled, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        // 行尾留给箭头的位置，和下面的行对齐
        Spacer(Modifier.width(18.dp))
    }
}

/** 「按人」的一行：名字和箭头看这个人的全部，各格只看那一列（onDrill 收到的是哪一种状态） */
@Composable
private fun PersonRow(s: SubmitterStats, allScope: Boolean, period: ExpensePeriod, onDrill: (SettleState) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            nameWithNote(s.name, s.realName),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(SUBMITTER_WEIGHT)
                .clickable { onDrill(SettleState.ANY) },
        )
        CountAmountCell(
            s.stats.total.count, s.stats.total.cents, Modifier.weight(1f),
            onClick = openIf(s.stats.total.count) { onDrill(SettleState.ANY) },
        )
        CountAmountCell(
            s.stats.settled.count, s.stats.settled.cents, Modifier.weight(1f),
            amountColor = OnePalette.colors.billSettled,
            onClick = openIf(s.stats.settled.count) { onDrill(SettleState.SETTLED) },
        )
        CountAmountCell(
            s.stats.unsettled.count, s.stats.unsettled.cents, Modifier.weight(1f),
            amountColor = OnePalette.colors.billUnsettled,
            onClick = openIf(s.stats.unsettled.count) { onDrill(SettleState.UNSETTLED) },
        )
        Icon(
            Icons.Outlined.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp).clickable { onDrill(SettleState.ANY) },
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    HorizontalDivider()
}

@Composable
private fun EmptyLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 12.dp),
    )
}

@Composable
private fun SectionTitle(text: String, sub: String) {
    Column(Modifier.padding(top = 8.dp)) {
        Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 一个统计格：笔数（大字）+ 金额。传了 onClick 就能点进去看明细（没有笔数时不给点） */
@Composable
private fun StatCell(count: Int, cents: Long, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val open = onClick?.takeIf { count > 0 }
    Column(
        modifier.clickable(enabled = open != null) { open?.invoke() },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "$count 笔",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (count > 0) Color.Unspecified else muted,
        )
        Text(
            "¥${formatAmount(cents)}",
            style = MaterialTheme.typography.bodyMedium,
            color = if (count > 0) Color.Unspecified else muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // 能点的格子带一个小箭头，和「当前待结算」那几行一个意思
        if (open != null) {
            Text("看明细 ›", style = MaterialTheme.typography.labelSmall, color = muted)
        }
    }
}

/**
 * 表格单元：第一行笔数，第二行金额（amountColor 为空就是常规文字色）。
 * 没有笔数时整格淡显，不让一排「0」抢眼。传了 onClick 就能点进去看这一格的报销单
 */
@Composable
private fun CountAmountCell(
    count: Int,
    cents: Long,
    modifier: Modifier,
    amountColor: Color? = null,
    onClick: (() -> Unit)? = null,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val has = count > 0
    val amount = "¥${formatAmount(cents)}"
    Column(
        modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "$count 笔",
            style = MaterialTheme.typography.bodySmall,
            color = if (has) Color.Unspecified else muted,
            maxLines = 1,
        )
        Text(
            amount,
            // 金额较长时缩一号，尽量不在单元格里省略
            style = MaterialTheme.typography.bodySmall.copy(fontSize = if (amount.length > 10) 10.sp else 12.sp),
            color = if (has) (amountColor ?: Color.Unspecified) else muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
