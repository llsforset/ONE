package com.lensen.one.ui

import com.lensen.one.data.RecordView
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** 一条重复规则最多展开多少次，防止异常数据把页面拖死 */
private const val MAX_OCCURRENCES = 400

/**
 * 一条待办在某个起始日期上的「那一次」：把它的开始/结束/提醒时间挪到这一次，完成状态看 doneDates 里有没有这一天。
 * 不是重复待办、或这一天不在规则上（比如 2 月 30 日）时返回 null。
 */
fun occurrenceOf(record: RecordView, date: LocalDate): RecordView? {
    val anchor = record.occurAt ?: return null
    if (record.type != "TODO" || record.repeat == "NONE") return null
    val anchorDate = DateUtil.dateOf(anchor) ?: return null
    var k = 0
    while (k < MAX_OCCURRENCES) {
        val start = DateUtil.repeatAt(anchor, record.repeat, k)
        val startDate = DateUtil.dateOf(start) ?: return null
        if (startDate > date) return null
        if (startDate == date) return shiftOccurrence(record, anchor, start, startDate)
        k++
    }
    return null
}

/**
 * 把 records 里的重复待办展开成落在 [from, to] 范围里的每一次（跨天的那一次只要与范围有交集）。
 * 每一次是一条「虚拟」记录：id 不变，时间挪到那一次。不重复的待办和账单原样返回。
 */
fun expandRecurring(records: List<RecordView>, from: LocalDate, to: LocalDate): List<RecordView> {
    val out = ArrayList<RecordView>(records.size)
    for (r in records) {
        val anchor = r.occurAt
        if (r.type != "TODO" || r.repeat == "NONE" || anchor == null) {
            out += r
            continue
        }
        val anchorDate = DateUtil.dateOf(anchor) ?: run { out += r; continue }
        val spanDays = r.endAt?.let { end ->
            DateUtil.dateOf(end)?.let { (it.toEpochDays() - anchorDate.toEpochDays()).toInt() }
        } ?: 0
        // 从哪一次开始找：往前多退一格，保证跨天的那一次不漏
        var k = when (r.repeat) {
            "DAILY" -> maxOf(0L, from.toEpochDays() - anchorDate.toEpochDays() - spanDays - 1)
            "WEEKLY" -> maxOf(0L, (from.toEpochDays() - anchorDate.toEpochDays() - spanDays - 7) / 7)
            "MONTHLY" -> maxOf(0L, ((from.year - anchorDate.year) * 12 + (from.monthNumber - anchorDate.monthNumber) - 1).toLong())
            "YEARLY" -> maxOf(0L, (from.year - anchorDate.year - 1).toLong())
            else -> 0L
        }.toInt()
        val guard = k + MAX_OCCURRENCES
        while (k < guard) {
            val start = DateUtil.repeatAt(anchor, r.repeat, k)
            val startDate = DateUtil.dateOf(start) ?: break
            if (startDate > to) break
            k++
            val endDate = if (spanDays > 0) startDate.plus(spanDays, DateTimeUnit.DAY) else null
            if (endDate != null && endDate < from) continue
            out += shiftOccurrence(r, anchor, start, startDate)
        }
    }
    return out
}

/** 把一条待办挪到「以 startDate 为开始日期、起始时刻为 start」的那一次上 */
private fun shiftOccurrence(record: RecordView, anchor: String, start: String, startDate: LocalDate): RecordView {
    val spanDays = record.endAt?.let { end ->
        DateUtil.dateOf(end)?.let { (it.toEpochDays() - (DateUtil.dateOf(anchor)?.toEpochDays() ?: 0)).toInt() }
    } ?: 0
    val endHour = record.endAt?.substring(11, 13)?.toIntOrNull() ?: 18
    val endMinute = record.endAt?.substring(14, 16)?.toIntOrNull() ?: 0
    val day = startDate.toString()
    return record.copy(
        occurAt = start,
        endAt = if (spanDays > 0) {
            DateUtil.at(startDate.plus(spanDays, DateTimeUnit.DAY), endHour, endMinute)
        } else null,
        // 提醒如果比开始早一天或晚一天，时分要跟着那天一起挪，不能贴回这一次的开始日期
        remindAt = shiftRemind(record.remindAt, anchor, startDate),
        isFuture = start > DateUtil.nowDateTimeString(),
        doneDates = if (day in record.doneDates) listOf(day) else emptyList(),
    )
}

/** 把提醒时间按它和锚点相差的天数，挪到这一次上。同一天的提醒 dayOffset 是 0 */
private fun shiftRemind(remindAt: String?, anchor: String, startDate: LocalDate): String? {
    if (remindAt == null) return null
    val anchorDate = DateUtil.dateOf(anchor) ?: return null
    val remindDate = DateUtil.dateOf(remindAt) ?: return null
    val hour = remindAt.substring(11, 13).toIntOrNull() ?: return null
    val minute = remindAt.substring(14, 16).toIntOrNull() ?: return null
    val dayOffset = (remindDate.toEpochDays() - anchorDate.toEpochDays()).toInt()
    return DateUtil.at(startDate.plus(dayOffset, DateTimeUnit.DAY), hour, minute)
}
