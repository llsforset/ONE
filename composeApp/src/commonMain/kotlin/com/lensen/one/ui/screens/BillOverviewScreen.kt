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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.lensen.one.ui.OnePalette
import com.lensen.one.ui.MergedBillCard
import com.lensen.one.ui.RecordCard
import com.lensen.one.ui.formatAmount
import com.lensen.one.ui.safeCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.math.roundToLong

/** 一个范围（整月或某个人）内的账目统计，金额以分计 */
class BillStats {
    var transferCount = 0
    var transferCents = 0L

    /** 转账日条目的结算状态：已结算 / 未结算 */
    var settledCount = 0
    var settledCents = 0L
    var unsettledCount = 0
    var unsettledCents = 0L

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

/** 本月账单里的一类。点汇总里的状态格、表格里的某一格进来时，按它筛 */
private enum class Bucket(val label: String) {
    ALL("全部"),
    TRANSFER("转账"),
    REPAY("应还款"),
    SETTLED("已结算"),
    UNSETTLED("未结算"),
    REPAID("已还款"),
    UNPAID("未还款"),
}

/** 这些类看的是还款日条目：卡片是还款那一条，带「标记已还」；其余是转账日条目，带「标记已结」 */
private val repayBuckets = setOf(Bucket.REPAY, Bucket.REPAID, Bucket.UNPAID)

/**
 * 点进去看到的那一页：
 * - outstandingOnly：某个人「当前未还」的那几笔（不分月份，已审核 + 未还款）
 * - 其余：本月的账单里的某一类（bucket），可以再限定到某一个人（personKey 为空 = 不限人）
 */
private class Drill(
    val title: String,
    val subtitle: String,
    val outstandingOnly: Boolean = false,
    val personKey: String? = null,
    val bucket: Bucket = Bucket.ALL,
)

/** 本月的账单属不属于这一类（scoped 里本来就是当月的账单，「全部」不用再筛） */
private fun RecordView.inBucket(bucket: Bucket, month: LocalDate): Boolean {
    if (type != "BILL") return false
    val prefix = DateUtil.monthKey(month)
    val transfer = occurAt?.startsWith(prefix) == true
    val repay = repayAt?.startsWith(prefix) == true
    return when (bucket) {
        Bucket.ALL -> true
        Bucket.TRANSFER -> transfer
        Bucket.REPAY -> repay
        Bucket.SETTLED -> transfer && settlement == "SETTLED"
        Bucket.UNSETTLED -> transfer && settlement != "SETTLED"
        Bucket.REPAID -> repay && repayment == "REPAID"
        Bucket.UNPAID -> repay && repayment != "REPAID"
    }
}

/** 某个人那一页的标题：全部账单用名字，某一类写成「名字 · 类别」 */
private fun drillTitle(name: String, bucket: Bucket): String =
    if (bucket == Bucket.ALL) name else "$name · ${bucket.label}"

/**
 * 按月统计，并按人汇总：
 * - 转账日落在本月的 → 本月转账，按结算状态（转账日条目）分成已结算 / 未结算
 * - 还款日落在本月的 → 本月应还款，按还款状态（还款日条目）分成已还款 / 未还款
 */
private fun summarize(records: List<RecordView>, month: LocalDate): Pair<BillStats, List<PersonStats>> {
    val prefix = DateUtil.monthKey(month)
    val total = BillStats()
    val byPerson = LinkedHashMap<String, PersonStats>()
    for (r in records) {
        if (r.type != "BILL") continue
        val cents = (r.amount * 100).roundToLong()
        val key = keyOf(r)
        val person = byPerson.getOrPut(key) { PersonStats(key, r.personName, BillStats()) }
        if (r.occurAt?.startsWith(prefix) == true) {
            val settled = r.settlement == "SETTLED"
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
            }
        }
        if (r.repayAt?.startsWith(prefix) == true) {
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

/**
 * 账目总览：
 * - 顶部是本月的数字：转了多少、应还款多少；转账里已结算 / 未结算各多少，应还款里已还款 / 未还款各多少。
 *   四个状态格都能点进去看具体是哪几笔（和「当前未还」一样是账单卡片，可以直接改状态）
 * - 「当前未还」：每个人手上还没还的账（已审核 + 未还款，不分月份，和结算状态无关），其中几笔已经过了还款日；
 *   点一个人看他具体是哪几笔，卡片上可以直接「标记已结」「标记已还」
 * - 「本月按人」：本月转账 / 应还款 / 还款的明细。点名字看他这个月全部的账，点某一格只看那一列的账
 * 管理员看全租户；成员只看自己名下的账，而且只有转账（拿不到还款时间和状态）。
 * 配色克制：数字用常规文字色，转账跟日历上的转账条同一个灰蓝，已结/已还绿、未结紫、未还红，没有笔数的淡显。
 */
@Composable
fun BillOverviewScreen(
    month: LocalDate,
    records: List<RecordView>,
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
    /** 数据有变动（别人改了账）时跟着变：当前未还要重新取 */
    refreshTick: Int = 0,
) {
    // 在这里改过的账单：当月账单是日历那边的状态，改完先在本地覆盖，关掉总览时日历会重新拉
    var overrides by remember { mutableStateOf<Map<Long, RecordView>>(emptyMap()) }
    fun applied(list: List<RecordView>): List<RecordView> =
        if (overrides.isEmpty()) list else list.map { overrides[it.id] ?: it }

    val scoped = remember(records, showRepay, ownPersonId, overrides) {
        applied(records).let { if (showRepay) it else it.filter { it.type == "BILL" && it.personId == ownPersonId } }
    }
    val (total, persons) = remember(month, scoped) { summarize(scoped, month) }

    var outstanding by remember { mutableStateOf<List<OutstandingView>>(emptyList()) }
    var unpaid by remember { mutableStateOf<List<RecordView>>(emptyList()) }
    var outstandingFailed by remember { mutableStateOf(false) }
    var outTick by remember { mutableIntStateOf(0) }
    var drill by remember { mutableStateOf<Drill?>(null) }
    val scope = rememberCoroutineScope()

    // 当前未还单独取：不分月份，也不在日历已加载的当月账单里
    LaunchedEffect(outTick, refreshTick) {
        try {
            outstanding = repo.outstanding()
            unpaid = repo.unpaidBills()
            outstandingFailed = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: SessionExpiredException) {
            onSessionExpired()
        } catch (e: Exception) {
            outstandingFailed = true
        }
    }

    // 返回键：在某个人的那一页就回到总览，在总览就关掉总览（不然会直接退出 App）
    BackHandler(enabled = true) {
        if (drill != null) drill = null else onClose()
    }

    // 详情条目里展开着的那张合并卡片（一次只展开一张）
    var expandedKey by remember { mutableStateOf<String?>(null) }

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
                outTick++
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
                outTick++
                showMessage(if (target) "已标记还款" else "已改回未还款")
                onChanged()
            }
        }
    }

    val current = drill
    val scopedUnpaid = remember(unpaid, overrides) { applied(unpaid) }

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
                Column {
                    Text(
                        if (current != null) current.title else "账目总览",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (current != null) current.subtitle else "${month.year} 年 ${month.monthNumber} 月",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (current != null) {
                // 这一页是还款日条目（卡片带「标记已还」）还是转账日条目（卡片带「标记已结」）
                val repayment = current.outstandingOnly || current.bucket in repayBuckets
                val bills = remember(current, scopedUnpaid, scoped) {
                    (if (current.outstandingOnly) scopedUnpaid else scoped)
                        .filter {
                            it.type == "BILL" &&
                                (current.personKey == null || keyOf(it) == current.personKey) &&
                                (current.outstandingOnly || it.inBucket(current.bucket, month))
                        }
                        // 最新的在前：按还款日条目看的按还款日期排，其余按转账日期
                        .sortedByDescending { if (current.bucket in repayBuckets) it.repayAt ?: "" else it.occurAt ?: "" }
                }
                // 按关联人合并：同一个人的账合成一张卡，不要求同一天（这一页里的条目本来就是同一种：转账的或还款的，
                // 转账不会和还款合在一起）。只有一笔的还是一张普通卡片。哪个人最新的一笔越靠前，越排在前面
                val groups = remember(bills, repayment) {
                    val dayOf: (RecordView) -> String = { (if (repayment) it.repayAt else it.occurAt) ?: "" }
                    bills.groupBy { keyOf(it) }
                        .map { (key, list) -> Triple(key, list.first().personName, list) }
                        .sortedByDescending { (_, _, list) -> list.maxOf(dayOf) }
                }
                // 换了一页，上一张展开的卡片收起来
                LaunchedEffect(current) { expandedKey = null }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        val total = formatAmount(bills.sumOf { (it.amount * 100).roundToLong() })
                        Text(
                            when {
                                // 某个人当前未还的那几笔
                                current.outstandingOnly -> "共 ${bills.size} 笔 · ¥$total"
                                // 某个人本月的全部账单
                                current.bucket == Bucket.ALL -> "${month.monthNumber} 月的账单 ${bills.size} 笔，按转账时间从新到旧"
                                // 某一类账：所有人的，或某个人的
                                else -> "共 ${bills.size} 笔 · ¥$total · 同一个关联人的合成一张卡，最新的在前"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                    if (bills.isEmpty()) {
                        item {
                            Text(
                                when {
                                    current.outstandingOnly -> "都已还清"
                                    current.bucket == Bucket.ALL -> "这个月没有账单"
                                    else -> "这个月没有${current.bucket.label}的账单"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        }
                    }
                    items(groups, key = { it.first }) { (key, _, list) ->
                        // 一张卡是一个条目、一个按钮（repayment 见上面取数处的说明）
                        fun approved(r: RecordView) = isAdmin && r.status == "APPROVED"
                        if (list.size == 1) {
                            val r = list.first()
                            RecordCard(
                                r,
                                repayment = repayment,
                                // 这里都是已审核的账，徽章就不重复了，留给状态按钮的地方
                                showStatus = r.status != "APPROVED",
                                onClick = { onOpenRecord(r.id) },
                                onToggle = if (approved(r)) {
                                    { if (repayment) toggleRepaid(listOf(r)) else toggleSettled(listOf(r)) }
                                } else null,
                            )
                        } else {
                            // 同一个人的几笔合成一张：卡片上的按钮管全部，展开后每一笔有自己的按钮
                            MergedBillCard(
                                records = list,
                                repayment = repayment,
                                expanded = expandedKey == key,
                                onToggleExpand = { expandedKey = if (expandedKey == key) null else key },
                                onOpenRecord = { onOpenRecord(it.id) },
                                onToggle = if (list.all { approved(it) }) {
                                    { if (repayment) toggleRepaid(list) else toggleSettled(list) }
                                } else null,
                                onToggleOne = { r ->
                                    if (approved(r)) { if (repayment) toggleRepaid(listOf(r)) else toggleSettled(listOf(r)) }
                                },
                            )
                        }
                    }
                }
            } else {
                val outCents = outstanding.sumOf { (it.amount * 100).roundToLong() }
                val outCount = outstanding.sumOf { it.count }
                val overdue = outstanding.sumOf { it.overdueCount }
                val noBillsAtAll = persons.isEmpty() && outstanding.isEmpty() && !outstandingFailed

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
                    if (persons.isNotEmpty()) {
                        item {
                            SummaryCard(total, showRepay) { bucket ->
                                drill = Drill(bucket.label, "${month.year} 年 ${month.monthNumber} 月", bucket = bucket)
                            }
                        }
                    }

                    // 当前未还：所有人都有（成员看到的是自己名下的）
                    item {
                        Column {
                            SectionTitle("当前未还", "已审核、对方还没还的账，不分月份")
                            when {
                                outstandingFailed -> Row(
                                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "未还数据加载失败",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    TextButton(onClick = { outTick++ }) { Text("重试") }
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
                                            drill = Drill(o.personName, "当前未还", outstandingOnly = true, personKey = keyOf(o))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (persons.isNotEmpty()) {
                        item { SectionTitle("本月按人", "点名字看他这个月的账，点某一格只看那一列") }
                        item { TableHeader(showRepay) }
                        items(persons, key = { it.key }) { p ->
                            PersonRow(p, showRepay) { bucket ->
                                drill = Drill(
                                    drillTitle(p.name, bucket),
                                    "${month.year} 年 ${month.monthNumber} 月",
                                    personKey = p.key,
                                    bucket = bucket,
                                )
                            }
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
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

@Composable
private fun SummaryCard(total: BillStats, showRepay: Boolean, onStatus: (Bucket) -> Unit) {
    val one = OnePalette.colors
    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth()) {
                StatCell("本月转账", total.transferCount, total.transferCents, Modifier.weight(1f), one.billTransfer)
                if (showRepay) {
                    StatCell("本月应还款", total.repayCount, total.repayCents, Modifier.weight(1f), null)
                }
            }
            if (showRepay) {
                HorizontalDivider()
                // 结算状态属于转账日条目；还款状态属于还款日条目。四个状态格都能点进去看是哪几笔
                Text(
                    "转账",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.fillMaxWidth()) {
                    StatCell("已结算", total.settledCount, total.settledCents, Modifier.weight(1f), one.billSettled) { onStatus(Bucket.SETTLED) }
                    StatCell("未结算", total.unsettledCount, total.unsettledCents, Modifier.weight(1f), one.billUnsettled) { onStatus(Bucket.UNSETTLED) }
                }
                Text(
                    "应还款",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.fillMaxWidth()) {
                    StatCell("已还款", total.repaidCount, total.repaidCents, Modifier.weight(1f), one.billSettled) { onStatus(Bucket.REPAID) }
                    StatCell("未还款", total.unpaidCount, total.unpaidCents, Modifier.weight(1f), one.billUnpaid) { onStatus(Bucket.UNPAID) }
                }
            }
        }
    }
}

/**
 * 一个统计格：色点 + 标签（tint 为空就是中性灰），笔数和金额用常规文字色。
 * 传了 onClick 就能点进去看明细（没有笔数时点进去也是空的，不给点）
 */
@Composable
private fun StatCell(
    label: String,
    count: Int,
    cents: Long,
    modifier: Modifier = Modifier,
    tint: Color?,
    onClick: (() -> Unit)? = null,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = tint ?: muted
    val open = onClick?.takeIf { count > 0 }
    Column(modifier.clickable(enabled = open != null) { open?.invoke() }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(8.dp).background(accent, CircleShape))
            Text(label, style = MaterialTheme.typography.bodySmall, color = accent)
            // 能点的格子带一个小箭头，和「当前未还」那几行一个意思
            if (open != null) {
                Icon(Icons.Outlined.ChevronRight, contentDescription = null, modifier = Modifier.size(14.dp), tint = muted)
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

/** 点进去的入口：没有笔数的格子不给点（点进去也是空的） */
private fun openIf(count: Int, onDrill: () -> Unit): (() -> Unit)? = onDrill.takeIf { count > 0 }

/** 本月按人的一行：名字（和行尾的箭头）看他这个月全部的账，各格只看那一列的账 */
@Composable
private fun PersonRow(row: PersonStats, showRepay: Boolean, onDrill: (Bucket) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            row.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(if (showRepay) NAME_WEIGHT else 1f)
                .clickable { onDrill(Bucket.ALL) },
        )
        CountAmountCell(
            row.stats.transferCount,
            row.stats.transferCents,
            if (showRepay) Modifier.weight(CELL_WEIGHT) else Modifier,
            amountColor = OnePalette.colors.billTransfer,
            onClick = openIf(row.stats.transferCount) { onDrill(Bucket.TRANSFER) },
        )
        if (showRepay) {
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
                    prefix = "未还",
                    onClick = openIf(row.stats.unpaidCount) { onDrill(Bucket.UNPAID) },
                )
            }
        }
        Icon(
            Icons.Outlined.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp).clickable { onDrill(Bucket.ALL) },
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
