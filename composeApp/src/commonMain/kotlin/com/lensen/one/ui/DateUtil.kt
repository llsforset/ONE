package com.lensen.one.ui

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

/** 轻量日期工具：全部输出服务端格式字符串 yyyy-MM-dd HH:mm:ss */
object DateUtil {

    private val tz: TimeZone get() = TimeZone.currentSystemDefault()

    fun today(): LocalDate = Clock.System.now().toLocalDateTime(tz).date

    fun nowDateTimeString(): String {
        val now: LocalDateTime = Clock.System.now().toLocalDateTime(tz)
        return format(now.date, now.hour, now.minute, now.second ?: 0)
    }

    fun monthKey(date: LocalDate): String = "${date.year}-${date.monthNumber.pad()}"

    fun addMonths(date: LocalDate, months: Int): LocalDate = date.plus(months, DateTimeUnit.MONTH)

    fun at(date: LocalDate, hour: Int = 9, minute: Int = 0): String =
        format(date, hour, minute, 0)

    /** 月历网格：周一开头；null 表示前导空白 */
    fun monthGrid(date: LocalDate): List<LocalDate?> {
        val first = LocalDate(date.year, date.monthNumber, 1)
        val leading = (first.dayOfWeek.isoValue() - 1 + 7) % 7
        val days = daysInMonth(date.year, date.monthNumber)
        return List(leading) { null } + (1..days).map { LocalDate(date.year, date.monthNumber, it) }
    }

    private fun daysInMonth(year: Int, month: Int): Int = when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        else -> if (isLeapYear(year)) 29 else 28
    }

    private fun format(date: LocalDate, hour: Int, minute: Int, second: Int): String =
        "${date.year}-${date.monthNumber.pad()}-${date.dayOfMonth.pad()} " +
            "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}:${second.toString().padStart(2, '0')}"

    private fun Int.pad(): String = toString().padStart(2, '0')

    private fun DayOfWeek.isoValue(): Int = when (this) {
        DayOfWeek.MONDAY -> 1
        DayOfWeek.TUESDAY -> 2
        DayOfWeek.WEDNESDAY -> 3
        DayOfWeek.THURSDAY -> 4
        DayOfWeek.FRIDAY -> 5
        DayOfWeek.SATURDAY -> 6
        DayOfWeek.SUNDAY -> 7
    }

    private fun isLeapYear(year: Int): Boolean =
        (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

    // ---------- 界面上的统一写法（全 App 的日期只用这一种） ----------

    /** 日期：2026-12-08。服务端的字符串本来就是 yyyy-MM-dd 开头，取前 10 位 */
    fun day(iso: String): String = iso.take(10)

    /** 日期 + 时刻：2026-12-08 14:30 */
    fun dateTime(iso: String): String = iso.take(16)

    /** 只要时刻：14:30 */
    fun timeOf(iso: String?): String = if (iso != null && iso.length >= 16) iso.substring(11, 16) else ""

    /** 一段日期：2026-12-08 至 2027-01-09 */
    fun dayRange(fromIso: String, toIso: String): String = "${day(fromIso)} 至 ${day(toIso)}"

    fun day(date: LocalDate): String = date.toString()

    fun dayRange(from: LocalDate, to: LocalDate): String = "$from 至 $to"

    /** 服务端格式字符串的日期部分；解析不了返回 null */
    fun dateOf(dateTime: String): LocalDate? =
        runCatching { LocalDate.parse(dateTime.take(10)) }.getOrNull()

    /** 安全读取小时（0..23），格式不完整返回 null */
    fun hourOf(dateTime: String?): Int? =
        dateTime?.takeIf { it.length >= 13 }?.substring(11, 13)?.toIntOrNull()?.takeIf { it in 0..23 }

    /** 安全读取分钟（0..59），格式不完整返回 null */
    fun minuteOf(dateTime: String?): Int? =
        dateTime?.takeIf { it.length >= 16 }?.substring(14, 16)?.toIntOrNull()?.takeIf { it in 0..59 }

    /** 安全读取 HH:mm:ss，不足时返回默认 12:00:00 */
    fun hmsOf(dateTime: String?): String =
        dateTime?.takeIf { it.length >= 19 }?.substring(11, 19)
            ?: dateTime?.takeIf { it.length >= 16 }?.let { it.substring(11, 16) + ":00" }
            ?: "12:00:00"

    // ---------- 聊天里的时间显示 ----------

    /** 会话列表用：今天只显示时刻，昨天显示「昨天」，一周内显示星期，更早显示日期 */
    fun relativeTime(dateTime: String): String {
        val date = dateOf(dateTime) ?: return dateTime.take(16)
        val n = Clock.System.now().toLocalDateTime(tz)
        val days = (n.date.toEpochDays() - date.toEpochDays()).toInt()
        val hms = dateTime.substringAfter(' ', "").split(':')
        val msgSec = (hms.getOrNull(0)?.toIntOrNull() ?: 99) * 3600 +
            (hms.getOrNull(1)?.toIntOrNull() ?: 99) * 60 + (hms.getOrNull(2)?.toIntOrNull() ?: 0)
        val nowSec = n.hour * 3600 + n.minute * 60 + n.second
        val diffSec = days * 86_400 + (nowSec - msgSec)
        return when {
            // 不满一分钟（容忍 2 分钟内设备与服务端时钟偏差，包含跨午夜）说「刚刚」
            diffSec in -120..60 -> "刚刚"
            days == 0 -> timeOf(dateTime).ifEmpty { dateTime.take(16) }
            days == 1 -> "昨天"
            days in 2..6 -> weekdayName(date)
            // 更早的都写 2026-12-08，不分今年往年
            else -> day(date)
        }
    }

    /** 聊天详情里的日期分隔线 */
    fun dayLabel(date: LocalDate): String {
        val days = (today().toEpochDays() - date.toEpochDays()).toInt()
        return when {
            days == 0 -> "今天"
            days == 1 -> "昨天"
            // 今天、昨天之外一律写 2026-12-08，后面带上星期几；不分今年往年
            else -> "${day(date)} ${weekdayName(date)}"
        }
    }

    private fun weekdayName(date: LocalDate): String = when (date.dayOfWeek) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }
}
