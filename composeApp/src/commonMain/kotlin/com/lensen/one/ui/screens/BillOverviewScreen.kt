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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lensen.one.data.OneRepository
import com.lensen.one.data.OutstandingView
import com.lensen.one.data.RecordView
import com.lensen.one.data.SessionExpiredException
import com.lensen.one.ui.BackHandler
import com.lensen.one.ui.DateUtil
import com.lensen.one.ui.EmptyHint
import com.lensen.one.ui.MergedBillCard
import com.lensen.one.ui.OnePalette
import com.lensen.one.ui.RecordCard
import com.lensen.one.ui.formatAmount
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * 账目总览的统计周期：上月 28 日的下一天算第 1 天，到本月 28 日算最后一天。
 * 上月只有 28 天（平年的 2 月）时，「上月 28 日的下一天」就是本月 1 日
 */
data class BillPeriod(val start: LocalDate, val end: LocalDate) {

    /** 往前 / 往后数几期 */
    fun shifted(months: Int): BillPeriod = ending(DateUtil.addMonths(end, months))

    /** 「2026-11-29 至 2026-12-28」（全 App 的日期只有这一种写法，见 DateUtil） */
    val label: String
        get() = DateUtil.dayRange(start, end)

    /** 从这一期到 [other] 隔了几期：往后是正数，往前是负数 */
    fun monthsTo(other: BillPeriod): Int =
        (other.end.year - end.year) * 12 + other.end.monthNumber - end.monthNumber

    companion object {
        /** 以 month 这个月的 28 日收尾的那一期 */
        fun ending(month: LocalDate): BillPeriod {
            val end = LocalDate(month.year, month.monthNumber, 28)
            return BillPeriod(DateUtil.addMonths(end, -1).plus(1, DateTimeUnit.DAY), end)
        }

        /** date 所在的那一期：28 日及以前在本月收尾的这一期里，29 日以后在下一个月收尾的那一期里 */
        fun containing(date: LocalDate): BillPeriod =
            if (date.dayOfMonth <= 28) ending(date) else ending(DateUtil.addMonths(date, 1))
    }
}

/** 账单日期（yyyy-MM-dd 开头）在不在这一期里；period 为空 = 总的（不分周期） */
private fun String?.inScope(period: BillPeriod?): Boolean {
    val day = this?.take(10) ?: return false
    if (period == null) return true
    return day >= period.start.toString() && day <= period.end.toString()
}

/** 一个范围（一期、总的，或某个人）内的账目统计，金额以分计 */
class BillStats {
    var transferCount = 0
    var transferCents = 0L

    /** 转账日条目的结算状态：已结算 / 未结算 */
    var settledCount = 0
    var settledCents = 0L
    var unsettledCount = 0
    var unsettledCents = 0L

    /** 这些转账里对方还没还的（看的是付款，和还款日落在哪一期无关；成员端拿不到状态，一直是 0） */
    var transferUnpaidCount = 0
    var transferUnpaidCents = 0L

    var repayCount = 0
    var repayCents = 0L

    /** 还款日条目的还款状态：已还款 / 未还款 */
    var repaidCount = 0
    var repaidCents = 0L
    var unpaidCount = 0
    var unpaidCents = 0L
}

private class PersonStats(val key: String, val name: String, val stats: BillStats)

/** 同一个人的账归到一行：有账号的按 personId，手写的人物按名字 */
private fun keyOf(r: RecordView): String = r.personId?.toString() ?: "name:${r.personName}"
private fun keyOf(o: OutstandingView): String = o.personId?.toString() ?: "name:${o.personName}"

private fun centsOf(r: RecordView): Long = (r.amount * 100).roundToLong()

/** 范围内账单的一类。点汇总里的状态格、表格里的某一格进来时，按它筛 */
private enum class Bucket(val label: String) {
    TRANSFER("转账"),
    REPAY("应还款"),
    SETTLED("已结算"),
    UNSETTLED("待结算"),
    REPAID("已还款"),
    UNPAID("待还款"),
}

/** 这些类看的是还款日条目：卡片是还款那一条，带「标记已还」；其余是转账日条目，带「标记已结」 */
private val repayBuckets = setOf(Bucket.REPAY, Bucket.REPAID, Bucket.UNPAID)

/** 账单属不属于范围内的这一类 */
private fun RecordView.inBucket(bucket: Bucket, period: BillPeriod?): Boolean {
    val transfer = occurAt.inScope(period)
    val repay = repayAt.inScope(period)
    return when (bucket) {
        Bucket.TRANSFER -> transfer
        Bucket.REPAY -> repay
        Bucket.SETTLED -> transfer && settlement == "SETTLED"
        Bucket.UNSETTLED -> transfer && settlement != "SETTLED"
        Bucket.REPAID -> repay && repayment == "REPAID"
        Bucket.UNPAID -> repay && repayment != "REPAID"
    }
}

/** 点进去看到的是哪一种账 */
private enum class Kind {
    /** 范围内的全部账单（按转账日）。外面包一层按天 / 按渠道的聚合，点开一层才看到账单 */
    AGGREGATE,
    /** 范围内某一类的账单，平铺 */
    BUCKET,
    /** 某个人（或所有人）当前还没还的那几笔，不分周期，平铺 */
    OUTSTANDING,
    /** 这一期付的、对方还没还的，平铺 */
    PERIOD_UNPAID,
}

private class Drill(
    val title: String,
    val subtitle: String,
    val kind: Kind,
    val bucket: Bucket = Bucket.TRANSFER,
    /** 哪一期；null = 总的（不分周期） */
    val period: BillPeriod? = null,
    val personKey: String? = null,
) {
    /** 这一页是还款日条目（卡片带「标记已还」）还是转账日条目（卡片带「标记已结」） */
    val repayment: Boolean
        get() = kind == Kind.OUTSTANDING || kind == Kind.PERIOD_UNPAID || (kind == Kind.BUCKET && bucket in repayBuckets)
}

private class Group(val key: String, val label: String, val bills: List<RecordView>)

/** 聚合的两种看法 */
private enum class GroupBy(val label: String) {
    /** 同一天的账算一组 */
    DAY("按天"),
    /** 同一个渠道的账算一组，不再往下按天分 */
    CHANNEL("按渠道"),
}

/** 「按人」表看的是哪一种范围 */
private enum class PersonScope(val label: String) {
    PERIOD("本期"),
    ALL("总的"),
}

private fun billsFor(d: Drill, bills: List<RecordView>): List<RecordView> {
    val mine = bills.filter { it.type == "BILL" && (d.personKey == null || keyOf(it) == d.personKey) }
    val period = d.period
    return when (d.kind) {
        Kind.AGGREGATE -> mine.filter { it.occurAt.inScope(period) }
        Kind.BUCKET -> mine.filter { it.inBucket(d.bucket, period) }
        Kind.OUTSTANDING -> mine.filter { it.repayment == "UNPAID" }
        Kind.PERIOD_UNPAID -> mine.filter { it.occurAt.inScope(period) && it.repayment == "UNPAID" }
    }
}

/** 平铺的一页里，同一个人的账先合成一张卡：哪个人最新的一笔越靠前，越排在前面 */
private fun cardGroups(bills: List<RecordView>, repayment: Boolean): List<Triple<String, String, List<RecordView>>> {
    val dayOf: (RecordView) -> String = { (if (repayment) it.repayAt else it.occurAt) ?: "" }
    return bills.groupBy { keyOf(it) }
        .map { (key, list) -> Triple(key, list.first().personName, list) }
        .sortedByDescending { (_, _, list) -> list.maxOf(dayOf) }
}

/** 聚合页的分组：按天从新到旧；按渠道按金额从大到小 */
private fun groupOf(bills: List<RecordView>, by: GroupBy): List<Group> = when (by) {
    GroupBy.DAY -> bills.groupBy { it.occurAt?.take(10) ?: "" }
        .map { (day, list) ->
            Group(day, day, list)
        }
        .sortedByDescending { it.key }
    GroupBy.CHANNEL -> bills.groupBy { it.channelName.ifBlank { "-" } }
        .map { (name, list) -> Group("channel:$name", name, list) }
        .sortedWith(compareByDescending<Group> { g -> g.bills.sumOf { centsOf(it) } }.thenBy { it.label })
}

private class GroupStats(val cents: Long, val unpaidCents: Long)

private fun statsOf(bills: List<RecordView>): GroupStats {
    var cents = 0L
    var unpaid = 0L
    for (r in bills) {
        val c = centsOf(r)
        cents += c
        if (r.repayment == "UNPAID") unpaid += c
    }
    return GroupStats(cents, unpaid)
}

private fun Drill.headline(bills: List<RecordView>, showRepay: Boolean): String {
    val cents = bills.sumOf { centsOf(it) }
    return when (kind) {
        Kind.AGGREGATE -> "共 ${bills.size} 笔 · 付款 ¥${formatAmount(cents)}" +
            (if (showRepay) " · 待还 ¥${formatAmount(statsOf(bills).unpaidCents)}" else "") +
            " · 点一行展开里面的账单"
        Kind.OUTSTANDING -> "共 ${bills.size} 笔 · ¥${formatAmount(cents)}"
        Kind.PERIOD_UNPAID -> "这一期付的、对方还没还的：共 ${bills.size} 笔 · ¥${formatAmount(cents)}"
        // 某一类账：所有人的，或某个人的
        Kind.BUCKET -> "共 ${bills.size} 笔 · ¥${formatAmount(cents)} · 同一个关联人的合成一张卡，最新的在前"
    }
}

private fun Drill.emptyText(): String = when (kind) {
    Kind.AGGREGATE -> if (period != null) "这一期没有账单" else "还没有账单"
    Kind.OUTSTANDING -> "都已还清"
    Kind.PERIOD_UNPAID -> "这一期付的都还清了"
    Kind.BUCKET -> if (period != null) "这一期没有${bucket.label}的账单" else "总的没有${bucket.label}的账单"
}

/**
 * 按范围统计，并按人汇总（period 为空 = 总的，不分周期）：
 * - 转账日落在范围内的 → 付款，按结算状态（转账日条目）分成已结算 / 未结算；其中还没还的另算一笔「未还款」
 * - 还款日落在范围内的 → 应还款，按还款状态（还款日条目）分成已还款 / 未还款
 */
private fun summarize(records: List<RecordView>, period: BillPeriod?): Pair<BillStats, List<PersonStats>> {
    val total = BillStats()
    val byPerson = LinkedHashMap<String, PersonStats>()
    for (r in records) {
        val cents = centsOf(r)
        val key = keyOf(r)
        val person = byPerson.getOrPut(key) { PersonStats(key, r.personName, BillStats()) }
        if (r.occurAt.inScope(period)) {
            val settled = r.settlement == "SETTLED"
            val unpaid = r.repayment == "UNPAID"
            for (s in listOf(total, person.stats)) {
                s.transferCount++
                s.transferCents += cents
                if (settled) {
                    s.settledCount++
                    s.settledCents += cents
                } else {
                    s.unsettledCount++
                    s.unsettledCents += cents
                }
                if (unpaid) {
                    s.transferUnpaidCount++
                    s.transferUnpaidCents += cents
                }
            }
        }
        if (r.repayAt.inScope(period)) {
            val repaid = r.repayment == "REPAID"
            for (s in listOf(total, person.stats)) {
                s.repayCount++
                s.repayCents += cents
                if (repaid) {
                    s.repaidCount++
                    s.repaidCents += cents
                } else {
                    s.unpaidCount++
                    s.unpaidCents += cents
                }
            }
        }
    }
    val rows = byPerson.values.sortedWith(
        compareByDescending<PersonStats> { it.stats.transferCents }.thenBy { it.name },
    )
    return total to rows
}

/** 每个人当前还没还的账（已审核 + 未还款，不分周期）：和以前的「当前未还」一个口径 */
private fun outstandingOf(unpaid: List<RecordView>): List<OutstandingView> {
    val now = DateUtil.nowDateTimeString()
    return unpaid.groupBy { keyOf(it) }.map { (_, group) ->
        OutstandingView(
            personId = group.first().personId,
            personName = group.first().personName,
            count = group.size,
            amount = group.sumOf { it.amount },
            overdueCount = group.count { (it.repayAt ?: "") < now },
        )
    }.sortedWith(compareByDescending<OutstandingView> { it.amount }.thenBy { it.personName })
}

/**
 * 账目总览。统计周期是「上月 29 日 ~ 本月 28 日」（见 [BillPeriod]），可以往前 / 往后翻期；数据是一份全部已审核账单，
 * 周期里的数、总的数、按人、按天 / 按渠道都从这一份里算：
 * - 顶部是两列「本期」「总的」：各付了多少（总付款）、其中对方还没还的（未还款）。四个数都能点进去看是哪几笔。
 *   本期的下面还有转账的结算状态、应还款的还款状态四个格，也能点进去
 * - 「当前未还」：每个人手上还没还的账（不分周期），点一个人看他具体是哪几笔，卡片上可以直接「标记已还」
 * - 「按人」可以切「本期 / 总的」：本期是这一期的转账 / 应还款 / 还款的明细；总的是这个人一共付了多少、还了多少、还欠多少。
 *   点名字进去，账单外面多包一层：按天看（某一天付了多少、多少待还）或者按渠道看（某个渠道一共多少），
 *   点一行展开里面的账单；各状态格点进去还是平铺的账单
 * 管理员看全租户；成员只看自己名下的账，而且只有转账（拿不到还款时间和状态）。
 */
@Composable
fun BillOverviewScreen(
    /** 刚打开时看哪一期：日历停在当月就是当前这一期，停在别的月份就是那个月的 28 日收尾的那一期 */
    initialPeriod: BillPeriod,
    showRepay: Boolean,
    onClose: () -> Unit,
    ownPersonId: Long? = null,
    repo: OneRepository,
    isAdmin: Boolean,
    setBusy: (Boolean) -> Unit,
    showMessage: (String) -> Unit,
    onSessionExpired: () -> Unit,
    onChanged: () -> Unit = {},
    onOpenRecord: (Long) -> Unit,
    onAddBill: () -> Unit = {},
    /** 数据有变动（别人改了账、自己改了关联人）时重新取 */
    refreshTick: Int = 0,
) {
    val currentPeriod = remember { BillPeriod.containing(DateUtil.today()) }
    // 左右滑动翻期（和日历翻月一样）：当前这一期在中间那一页，往两边都能一直翻。
    // 刚打开时看哪一期由日历决定，所以第一页不一定在中间
    val pager = rememberPagerState(initialPage = HOME_PAGE + currentPeriod.monthsTo(initialPeriod)) { Int.MAX_VALUE }
    /** 翻到哪一页了：拖着的时候过了半页就算翻过去，顶上的周期和箭头跟着换 */
    var page by remember { mutableIntStateOf(pager.currentPage) }
    fun periodOf(p: Int): BillPeriod = currentPeriod.shifted(p - HOME_PAGE)
    val period = periodOf(page)
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page = it }
    }
    var personScope by remember { mutableStateOf(PersonScope.PERIOD) }
    var groupBy by remember { mutableStateOf(GroupBy.DAY) }
    var drill by remember { mutableStateOf<Drill?>(null) }
    val scope = rememberCoroutineScope()

    /** 翻到某一期：点箭头和「回到本期」。隔了好几期就直接跳过去，一页页翻太慢 */
    fun goPeriod(target: Int) {
        scope.launch {
            if (abs(target - pager.settledPage) > 1) pager.scrollToPage(target) else pager.animateScrollToPage(target)
        }
    }

    /** 全部已审核账单；null = 还没取回来 */
    var loaded by remember { mutableStateOf<List<RecordView>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var loadTick by remember { mutableIntStateOf(0) }
    // 在这里改过的账单：先在本地覆盖，重新取回来以后以服务端的为准
    var overrides by remember { mutableStateOf<Map<Long, RecordView>>(emptyMap()) }
    fun applied(list: List<RecordView>): List<RecordView> =
        if (overrides.isEmpty()) list else list.map { overrides[it.id] ?: it }

    // 成员看不到还款状态：他的「当前未还」还是问服务端要
    var memberOutstanding by remember { mutableStateOf<List<OutstandingView>>(emptyList()) }
    var memberUnpaid by remember { mutableStateOf<List<RecordView>>(emptyList()) }

    LaunchedEffect(loadTick, refreshTick) {
        try {
            loaded = repo.recordsAll()
            if (!showRepay) {
                memberOutstanding = repo.outstanding()
                memberUnpaid = repo.unpaidBills()
            }
            loadFailed = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: SessionExpiredException) {
            onSessionExpired()
        } catch (e: Exception) {
            loadFailed = true
        }
    }

    // 管理员看全租户；成员只看自己名下的账
    val scoped = remember(loaded, showRepay, ownPersonId, overrides) {
        applied(loaded ?: emptyList()).filter { it.type == "BILL" && (showRepay || it.personId == ownPersonId) }
    }
    // 这一期的数在分页的每一页里各算各的（见下面的 HorizontalPager）；这里只算「总的」
    val (allTotal, allPersons) = remember(scoped) { summarize(scoped, null) }
    val unpaidBills = remember(scoped, memberUnpaid, overrides) {
        if (showRepay) scoped.filter { it.repayment == "UNPAID" } else applied(memberUnpaid)
    }
    val outstanding = remember(unpaidBills, memberOutstanding, showRepay) {
        if (showRepay) outstandingOf(unpaidBills) else memberOutstanding
    }

    // 返回键：在点进去的那一页就回到总览，在总览就关掉总览（不然会直接退出 App）
    BackHandler(enabled = true) {
        if (drill != null) drill = null else onClose()
    }

    /** 聚合页里展开着的那一行（一次只展开一行） */
    var expandedGroup by remember { mutableStateOf<String?>(null) }
    /** 展开着的那张合并卡片（一次只展开一张） */
    var expandedCard by remember { mutableStateOf<String?>(null) }

    /**
     * 直接切换结算状态（只有管理员、已审核的账单才给这个按钮）；还款状态不受影响。
     * 传一张合并卡里的所有账单时：只要有一笔没结算就全部标成已结，全都结算了就全部改回未结算
     */
    fun toggleSettled(items: List<RecordView>) {
        val target = items.any { it.settlement != "SETTLED" }
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                items.forEach { r ->
                    val updated = repo.setSettled(r, target)
                    overrides = overrides + (updated.id to updated)
                }
                loadTick++
                showMessage(if (target) "已标记结清" else "已改回未结算")
                onChanged()
            }
        }
    }

    /** 直接切换还款状态；结算状态不受影响。还了之后这笔账会从「当前未还」里消失。合并卡同上 */
    fun toggleRepaid(items: List<RecordView>) {
        val target = items.any { it.repayment != "REPAID" }
        scope.launch {
            safeCall(setBusy, showMessage, onSessionExpired) {
                items.forEach { r ->
                    val updated = repo.setRepaid(r, target)
                    overrides = overrides + (updated.id to updated)
                }
                loadTick++
                showMessage(if (target) "已标记还款" else "已改回未还款")
                onChanged()
            }
        }
    }

    val current = drill
    val allScope = "全部（不分周期）"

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
                        if (current != null) current.title else "账目总览",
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
                    if (page != HOME_PAGE) {
                        TextButton(onClick = { goPeriod(HOME_PAGE) }) { Text("回到本期") }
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
                    Text("账目加载失败", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { loadTick++ }) { Text("重试") }
                }
                loaded == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("加载中…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                current != null -> {
                    val repayment = current.repayment
                    val bills = remember(current, scoped, unpaidBills) {
                        billsFor(current, if (current.kind == Kind.OUTSTANDING) unpaidBills else scoped)
                    }
                    // 聚合页的分组（按天 / 按渠道）；列表的 lambda 里不能调 remember，先在外面算好
                    val groups = remember(bills, groupBy) { groupOf(bills, groupBy) }
                    // 换了一页，上一张展开的卡片收起来，聚合回到按天
                    LaunchedEffect(current) {
                        expandedGroup = null
                        expandedCard = null
                        groupBy = GroupBy.DAY
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (current.kind == Kind.AGGREGATE) {
                            item(key = "groupBy") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    GroupBy.entries.forEach { g ->
                                        FilterChip(selected = groupBy == g, onClick = { groupBy = g }, label = { Text(g.label) })
                                    }
                                }
                            }
                            item(key = "head") {
                                Text(
                                    current.headline(bills, showRepay),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (bills.isEmpty()) {
                                item(key = "empty") { EmptyLine(current.emptyText()) }
                            }
                            items(groups, key = { it.key }) { g ->
                                val stats = statsOf(g.bills)
                                val open = expandedGroup == g.key
                                Column {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { expandedGroup = if (open) null else g.key }
                                            .padding(horizontal = 4.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            Icons.Outlined.ChevronRight,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp).rotate(if (open) 90f else 0f),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            g.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                "${g.bills.size} 笔 · ¥${formatAmount(stats.cents)}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            if (showRepay) {
                                                Text(
                                                    "待还 ¥${formatAmount(stats.unpaidCents)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = if (stats.unpaidCents > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                    if (open) {
                                        Column(
                                            Modifier.padding(start = 12.dp, bottom = 4.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            // 渠道不再往下按天分；同一组里同一个人的账照旧合成一张卡
                                            cardGroups(
                                                g.bills.sortedByDescending { it.occurAt ?: "" },
                                                repayment,
                                            ).forEach { (key, _, list) ->
                                                val cardKey = "${g.key}|$key"
                                                BillCards(
                                                    list = list,
                                                    repayment = repayment,
                                                    isAdmin = isAdmin,
                                                    onOpenRecord = onOpenRecord,
                                                    onToggle = { if (repayment) toggleRepaid(it) else toggleSettled(it) },
                                                    expanded = expandedCard == cardKey,
                                                    onToggleExpand = { expandedCard = if (expandedCard == cardKey) null else cardKey },
                                                )
                                            }
                                        }
                                    }
                                    HorizontalDivider()
                                }
                            }
                        } else {
                            // 平铺的一页：某个人当前未还的、某一类的账
                            item(key = "head") {
                                Text(
                                    current.headline(bills, showRepay),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )
                            }
                            if (bills.isEmpty()) {
                                item(key = "empty") { EmptyLine(current.emptyText()) }
                            }
                            // 最新的在前：按还款日条目看的按还款日期排，其余按转账日期
                            items(
                                cardGroups(
                                    bills.sortedByDescending { if (repayment) it.repayAt ?: "" else it.occurAt ?: "" },
                                    repayment,
                                ),
                                key = { it.first },
                            ) { (key, _, list) ->
                                BillCards(
                                    list = list,
                                    repayment = repayment,
                                    isAdmin = isAdmin,
                                    onOpenRecord = onOpenRecord,
                                    onToggle = { if (repayment) toggleRepaid(it) else toggleSettled(it) },
                                    expanded = expandedCard == key,
                                    onToggleExpand = { expandedCard = if (expandedCard == key) null else key },
                                )
                            }
                        }
                    }
                }
                else -> {
                    val outCents = outstanding.sumOf { (it.amount * 100).roundToLong() }
                    val outCount = outstanding.sumOf { it.count }
                    val overdue = outstanding.sumOf { it.overdueCount }
                    val noBillsAtAll = scoped.isEmpty() && outstanding.isEmpty()

                    // 一页一期，左右滑动翻期（和日历翻月一样，跟着手指走）；每一页算自己那一期的数
                    HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { p ->
                        val pagePeriod = periodOf(p)
                        val (pageTotal, pagePersons) = remember(scoped, pagePeriod) { summarize(scoped, pagePeriod) }
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (noBillsAtAll) {
                                item {
                                    EmptyHint(
                                        if (isAdmin) "还没有账目。记一笔之后，这里会按人汇总转账、应还款和还款情况"
                                        else "还没有与你相关的账目。提交账单并通过审核后，会显示在这里",
                                        if (isAdmin) "记一笔" else "提交账单",
                                        onAddBill,
                                    )
                                }
                            }
                            if (scoped.isNotEmpty()) {
                                item(key = "summary") {
                                    SummaryCard(
                                        pageTotal,
                                        allTotal,
                                        showRepay,
                                        onSummary = { allTime, unpaid ->
                                            drill = if (unpaid) {
                                                // 本期按还款日算待还款，不按付款日
                                                if (allTime) {
                                                    Drill("总的待还款", allScope, Kind.OUTSTANDING)
                                                } else {
                                                    Drill("本期待还款", pagePeriod.label, Kind.BUCKET, Bucket.UNPAID, pagePeriod)
                                                }
                                            } else {
                                                Drill(
                                                    if (allTime) "总的付款" else "本期付款",
                                                    if (allTime) allScope else pagePeriod.label,
                                                    Kind.AGGREGATE,
                                                    period = if (allTime) null else pagePeriod,
                                                )
                                            }
                                        },
                                        onStatus = { bucket ->
                                            drill = Drill(bucket.label, pagePeriod.label, Kind.BUCKET, bucket, pagePeriod)
                                        },
                                    )
                                }
                            }

                            // 当前未还：所有人都有（成员看到的是自己名下的）
                            item(key = "outstanding") {
                                Column {
                                    SectionTitle("当前未还", "已审核、对方还没还的账，不分周期")
                                    when {
                                        !showRepay && loadFailed -> Row(
                                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                "未还数据加载失败",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            TextButton(onClick = { loadTick++ }) { Text("重试") }
                                        }
                                        outstanding.isEmpty() -> Text(
                                            "目前没有未还的账",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(vertical = 12.dp),
                                        )
                                        else -> {
                                            Row(
                                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                Text(
                                                    "共 $outCount 笔 · ¥${formatAmount(outCents)}",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                                if (overdue > 0) {
                                                    Text(
                                                        "$overdue 笔已过还款日",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = FontWeight.Medium,
                                                        color = MaterialTheme.colorScheme.error,
                                                    )
                                                }
                                            }
                                            outstanding.forEach { o ->
                                                PersonOutstandingRow(o) {
                                                    drill = Drill(o.personName, "当前未还", Kind.OUTSTANDING, personKey = keyOf(o))
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (scoped.isNotEmpty()) {
                                item(key = "persons-title") {
                                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("按人", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            Text(
                                                if (personScope == PersonScope.PERIOD) "点名字按天、按渠道看，点某一格只看那一列"
                                                else "不分周期；点名字按天、按渠道看全部账单",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            PersonScope.entries.forEach { s ->
                                                FilterChip(selected = personScope == s, onClick = { personScope = s }, label = { Text(s.label) })
                                            }
                                        }
                                    }
                                }
                                if (personScope == PersonScope.PERIOD) {
                                    item(key = "persons-head") { TableHeader(showRepay) }
                                    items(pagePersons, key = { "period:${it.key}" }) { p ->
                                        PersonRow(p, showRepay, PersonScope.PERIOD) { bucket ->
                                            drill = if (bucket == null) {
                                                Drill(p.name, pagePeriod.label, Kind.AGGREGATE, period = pagePeriod, personKey = p.key)
                                            } else {
                                                Drill("${p.name} · ${bucket.label}", pagePeriod.label, Kind.BUCKET, bucket, pagePeriod, p.key)
                                            }
                                        }
                                    }
                                } else {
                                    item(key = "persons-head") { AllTableHeader(showRepay) }
                                    items(allPersons, key = { "all:${it.key}" }) { p ->
                                        PersonRow(p, showRepay, PersonScope.ALL) { bucket ->
                                            drill = when (bucket) {
                                                null -> Drill(p.name, allScope, Kind.AGGREGATE, personKey = p.key)
                                                // 总的范围里「未还」就是当前未还
                                                Bucket.UNPAID -> Drill(p.name, "当前未还", Kind.OUTSTANDING, personKey = p.key)
                                                else -> Drill("${p.name} · 已还", allScope, Kind.BUCKET, Bucket.REPAID, personKey = p.key)
                                            }
                                        }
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

/** 当前这一期所在的页号。页号没有上下限，往两边都能一直翻，所以放在一个很大的数的正中间 */
private const val HOME_PAGE = 1 shl 20

@Composable
private fun EmptyLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 12.dp),
    )
}

/** 一张卡是一整笔账：只有一笔是普通卡片；同一个人的几笔合成一张（展开后每一笔有自己的按钮） */
@Composable
private fun BillCards(
    list: List<RecordView>,
    repayment: Boolean,
    isAdmin: Boolean,
    onOpenRecord: (Long) -> Unit,
    onToggle: (List<RecordView>) -> Unit,
    expanded: Boolean = false,
    onToggleExpand: () -> Unit = {},
) {
    fun approved(r: RecordView) = isAdmin && r.status == "APPROVED"
    if (list.size == 1) {
        val r = list.first()
        RecordCard(
            r,
            repayment = repayment,
            // 这里都是已审核的账，徽章就不重复了，留给状态按钮的地方
            showStatus = r.status != "APPROVED",
            unpaidLabel = "待还款",
            onClick = { onOpenRecord(r.id) },
            onToggle = if (approved(r)) ({ onToggle(listOf(r)) }) else null,
        )
    } else {
        MergedBillCard(
            records = list,
            repayment = repayment,
            expanded = expanded,
            onToggleExpand = onToggleExpand,
            onOpenRecord = { onOpenRecord(it.id) },
            onToggle = if (list.all { approved(it) }) ({ onToggle(list) }) else null,
            onToggleOne = { r -> if (approved(r)) onToggle(listOf(r)) },
            unpaidLabel = "待还款",
        )
    }
}

/** 小节标题 + 一句说明 */
@Composable
private fun SectionTitle(text: String, sub: String) {
    Column(Modifier.padding(top = 8.dp)) {
        Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// 汇总卡片：行名一列 + 「本期」「总的」两列
private const val ROW_WEIGHT = 0.8f

/**
 * 顶上的汇总卡：两列「本期」「总的」，各是总付款和未还款（这期 / 一共付了多少、其中对方还没还的）。
 * 四个数都能点进去看是哪几笔。下面是本期的构成：转账的结算状态、应还款的还款状态
 */
@Composable
private fun SummaryCard(
    current: BillStats,
    all: BillStats,
    showRepay: Boolean,
    onSummary: (allTime: Boolean, unpaid: Boolean) -> Unit,
    onStatus: (Bucket) -> Unit,
) {
    val one = OnePalette.colors
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle = MaterialTheme.typography.labelMedium
    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(ROW_WEIGHT))
                Text("本期", style = labelStyle, color = muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Text("总的", style = labelStyle, color = muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "总付款",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(ROW_WEIGHT),
                )
                StatCell(null, current.transferCount, current.transferCents, Modifier.weight(1f)) { onSummary(false, false) }
                StatCell(null, all.transferCount, all.transferCents, Modifier.weight(1f)) { onSummary(true, false) }
            }
            if (showRepay) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "总还款",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(ROW_WEIGHT),
                    )
                    StatCell(null, current.unpaidCount, current.unpaidCents, Modifier.weight(1f)) { onSummary(false, true) }
                    StatCell(null, all.unpaidCount, all.unpaidCents, Modifier.weight(1f)) { onSummary(true, true) }
                }
                HorizontalDivider()
                // 结算状态属于转账日条目；还款状态属于还款日条目。四个状态格都能点进去看是哪几笔
                Text("本期转账", style = labelStyle, color = muted)
                Row(Modifier.fillMaxWidth()) {
                    StatCell("已结算", current.settledCount, current.settledCents, Modifier.weight(1f), one.billSettled) { onStatus(Bucket.SETTLED) }
                    StatCell("待结算", current.unsettledCount, current.unsettledCents, Modifier.weight(1f), one.billUnsettled) { onStatus(Bucket.UNSETTLED) }
                }
                Text("本期应还款", style = labelStyle, color = muted)
                Row(Modifier.fillMaxWidth()) {
                    StatCell("已还款", current.repaidCount, current.repaidCents, Modifier.weight(1f), one.billSettled) { onStatus(Bucket.REPAID) }
                    StatCell("待还款", current.unpaidCount, current.unpaidCents, Modifier.weight(1f), one.billUnpaid) { onStatus(Bucket.UNPAID) }
                }
            }
        }
    }
}

/**
 * 一个统计格：色点 + 标签（label 为空就不带这一行；tint 为空就是中性灰），笔数和金额用常规文字色。
 * 传了 onClick 就能点进去看明细（没有笔数时点进去也是空的，不给点）
 */
@Composable
private fun StatCell(
    label: String?,
    count: Int,
    cents: Long,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    onClick: (() -> Unit)? = null,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = tint ?: muted
    val open = onClick?.takeIf { count > 0 }
    Column(
        modifier.clickable(enabled = open != null) { open?.invoke() },
        horizontalAlignment = if (label != null) Alignment.Start else Alignment.CenterHorizontally,
    ) {
        if (label != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(8.dp).background(accent, CircleShape))
                Text(label, style = MaterialTheme.typography.bodySmall, color = accent)
                // 能点的格子带一个小箭头，和「当前未还」那几行一个意思
                if (open != null) {
                    Icon(Icons.Outlined.ChevronRight, contentDescription = null, modifier = Modifier.size(14.dp), tint = muted)
                }
            }
        }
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
        // 不带标签的格子（汇总的两列）能点时，在金额后面带一个小箭头
        if (label == null && open != null) {
            Text("看明细 ›", style = MaterialTheme.typography.labelSmall, color = muted)
        }
    }
}

/** 「当前未还」里的一个人：名字 · 几笔 · 多少钱；过了还款日的单独标红。整行可点，看是哪几笔 */
@Composable
private fun PersonOutstandingRow(o: OutstandingView, onClick: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            o.personName,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "${o.count} 笔 · ¥${formatAmount((o.amount * 100).roundToLong())}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
            if (o.overdueCount > 0) {
                Text(
                    "${o.overdueCount} 笔已过还款日",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                Text("均未到还款日", style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
        Icon(
            Icons.Outlined.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = muted,
        )
    }
}

// 列宽：姓名 0.75，转账 / 应还款 / 已还 / 未还各 1；「还款」表头横跨已还、未还两列
private const val NAME_WEIGHT = 0.75f
private const val CELL_WEIGHT = 1f

@Composable
private fun TableHeader(showRepay: Boolean) {
    val labelStyle = MaterialTheme.typography.labelMedium
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth()) {
        Text("按人", style = labelStyle, color = neutral, modifier = Modifier.weight(if (showRepay) NAME_WEIGHT else 1f))
        Text(
            "转账",
            style = labelStyle,
            color = OnePalette.colors.billTransfer,
            textAlign = if (showRepay) TextAlign.Center else TextAlign.End,
            modifier = Modifier.weight(CELL_WEIGHT),
        )
        if (showRepay) {
            Text("应还款", style = labelStyle, color = neutral, textAlign = TextAlign.Center, modifier = Modifier.weight(CELL_WEIGHT))
            Text("还款", style = labelStyle, color = neutral, textAlign = TextAlign.Center, modifier = Modifier.weight(CELL_WEIGHT * 2))
        }
        // 行尾留给箭头的位置，和下面的行对齐
        Spacer(Modifier.width(18.dp))
    }
}

/** 「总的」范围的表头：一共付了多少、其中还了多少、还欠多少 */
@Composable
private fun AllTableHeader(showRepay: Boolean) {
    val labelStyle = MaterialTheme.typography.labelMedium
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth()) {
        Text("按人", style = labelStyle, color = neutral, modifier = Modifier.weight(if (showRepay) NAME_WEIGHT else 1f))
        Text(
            "付款",
            style = labelStyle,
            color = OnePalette.colors.billTransfer,
            textAlign = if (showRepay) TextAlign.Center else TextAlign.End,
            modifier = Modifier.weight(CELL_WEIGHT),
        )
        if (showRepay) {
            Text("已还", style = labelStyle, color = neutral, textAlign = TextAlign.Center, modifier = Modifier.weight(CELL_WEIGHT))
            Text("待还", style = labelStyle, color = neutral, textAlign = TextAlign.Center, modifier = Modifier.weight(CELL_WEIGHT))
        }
        Spacer(Modifier.width(18.dp))
    }
}

/** 点进去的入口：没有笔数的格子不给点（点进去也是空的） */
private fun openIf(count: Int, onDrill: () -> Unit): (() -> Unit)? = onDrill.takeIf { count > 0 }

/**
 * 「按人」的一行。名字（和行尾的箭头）看他范围内的全部账单（外面按天 / 按渠道包了一层），各格只看那一列的账。
 * 本期：转账 / 应还款 / 还款；总的：付款 / 已还 / 未还（onDrill 收到 null = 点的是名字）
 */
@Composable
private fun PersonRow(row: PersonStats, showRepay: Boolean, scope: PersonScope, onDrill: (Bucket?) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            row.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(if (showRepay) NAME_WEIGHT else 1f)
                .clickable { onDrill(null) },
        )
        CountAmountCell(
            row.stats.transferCount,
            row.stats.transferCents,
            if (showRepay) Modifier.weight(CELL_WEIGHT) else Modifier,
            amountColor = OnePalette.colors.billTransfer,
            onClick = openIf(row.stats.transferCount) { onDrill(if (scope == PersonScope.PERIOD) Bucket.TRANSFER else null) },
        )
        if (showRepay) {
            if (scope == PersonScope.PERIOD) {
                CountAmountCell(
                    row.stats.repayCount, row.stats.repayCents, Modifier.weight(CELL_WEIGHT),
                    onClick = openIf(row.stats.repayCount) { onDrill(Bucket.REPAY) },
                )
                // 还款列：已还、未还各一笔数 + 金额
                Row(Modifier.weight(CELL_WEIGHT * 2)) {
                    CountAmountCell(
                        row.stats.repaidCount,
                        row.stats.repaidCents,
                        Modifier.weight(CELL_WEIGHT),
                        labelColor = OnePalette.colors.billSettled,
                        prefix = "已还",
                        onClick = openIf(row.stats.repaidCount) { onDrill(Bucket.REPAID) },
                    )
                    CountAmountCell(
                        row.stats.unpaidCount,
                        row.stats.unpaidCents,
                        Modifier.weight(CELL_WEIGHT),
                        labelColor = OnePalette.colors.billUnpaid,
                        prefix = "待还",
                        onClick = openIf(row.stats.unpaidCount) { onDrill(Bucket.UNPAID) },
                    )
                }
            } else {
                CountAmountCell(
                    row.stats.repaidCount, row.stats.repaidCents, Modifier.weight(CELL_WEIGHT),
                    onClick = openIf(row.stats.repaidCount) { onDrill(Bucket.REPAID) },
                )
                CountAmountCell(
                    row.stats.transferUnpaidCount, row.stats.transferUnpaidCents, Modifier.weight(CELL_WEIGHT),
                    onClick = openIf(row.stats.transferUnpaidCount) { onDrill(Bucket.UNPAID) },
                )
            }
        }
        Icon(
            Icons.Outlined.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp).clickable { onDrill(null) },
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    HorizontalDivider()
}

/**
 * 表格单元：第一行笔数（带 prefix 时「已还 2 笔」，用 labelColor 着色），第二行金额（amountColor 为空就是常规文字色）。
 * 没有笔数时整格淡显，不让一排「未还 0」抢眼。传了 onClick 就能点进去看这一格的账。
 */
@Composable
private fun CountAmountCell(
    count: Int,
    cents: Long,
    modifier: Modifier,
    labelColor: Color? = null,
    amountColor: Color? = null,
    prefix: String? = null,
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
            if (prefix != null) "$prefix $count 笔" else "$count 笔",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (prefix != null) FontWeight.Medium else FontWeight.Normal,
            color = when {
                !has -> muted
                else -> labelColor ?: Color.Unspecified
            },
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
