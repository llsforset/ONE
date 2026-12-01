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

    fun monthKeyOf(year: Int, month: Int): String = "$year-${month.pad()}"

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

    fun dayNumber(date: LocalDate): Int = date.dayOfMonth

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
}
