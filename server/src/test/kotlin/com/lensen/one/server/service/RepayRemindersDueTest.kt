package com.lensen.one.server.service

import com.lensen.one.server.entity.Record
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

/** 还款提醒两条各记各的：到还款时间一次，单独设的提醒时间一次 */
class RepayRemindersDueTest {

    private val now = LocalDateTime.of(2026, 12, 4, 12, 0)
    private val yesterday = now.minusDays(1)
    private val tomorrow = now.plusDays(1)

    private fun bill(
        repayAt: LocalDateTime? = tomorrow,
        repayRemindAt: LocalDateTime? = null,
        remindedRepay: Boolean = false,
        remindedRepayCustom: Boolean = false,
    ) = Record().apply {
        this.repayAt = repayAt
        this.repayRemindAt = repayRemindAt
        this.remindedRepay = remindedRepay
        this.remindedRepayCustom = remindedRepayCustom
    }

    private fun assertDue(result: RepayRemindersDue) {
        assertTrue(result.due, "到还款时间的提醒应该发")
        assertFalse(result.custom, "单独设的提醒不该再发")
    }

    private fun assertCustom(result: RepayRemindersDue) {
        assertFalse(result.due, "到还款时间的提醒不该发")
        assertTrue(result.custom, "单独设的提醒应该发")
    }

    private fun assertNothing(result: RepayRemindersDue) {
        assertFalse(result.due, "到还款时间的提醒不该发")
        assertFalse(result.custom, "单独设的提醒不该发")
    }

    @Test
    fun `没单独设提醒：到还款时间提醒一次`() {
        assertNothing(repayRemindersDue(bill(repayAt = now.plusMinutes(1)), now))
        assertDue(repayRemindersDue(bill(repayAt = now), now))
        assertNothing(repayRemindersDue(bill(repayAt = yesterday, remindedRepay = true), now))
    }

    @Test
    fun `单独设的提醒先发，到还款时间还会再提醒一次`() {
        // 还款时间之前：只发单独设的那条
        assertCustom(repayRemindersDue(bill(repayRemindAt = yesterday), now))
        // 单独设的发过了，之后还款时间到了：照常再发一条
        assertDue(repayRemindersDue(bill(repayAt = now, repayRemindAt = yesterday, remindedRepayCustom = true), now))
        // 两条都发过就都不发
        assertNothing(
            repayRemindersDue(bill(repayAt = now, repayRemindAt = yesterday, remindedRepay = true, remindedRepayCustom = true), now)
        )
    }

    @Test
    fun `两个时间一起到点只发一条`() {
        // 服务停过一阵：两个时间都过去了，只发「已到还款时间」，单独那条算发过
        assertDue(repayRemindersDue(bill(repayAt = yesterday, repayRemindAt = yesterday), now))
        // 两个时间设得一样
        assertDue(repayRemindersDue(bill(repayAt = now, repayRemindAt = now), now))
    }

    @Test
    fun `提醒推后到还款时间之后：到点先提醒，推后的时间再提醒一次`() {
        val later = tomorrow
        val early = now.minusHours(2)
        // 还款时间刚到，推后的还没到
        assertDue(repayRemindersDue(bill(repayAt = early, repayRemindAt = later), now))
        // 到点那条发过了，推后的时间到了再发一条
        assertCustom(repayRemindersDue(bill(repayAt = early, repayRemindAt = later, remindedRepay = true), later))
        // 推后的时间还没到就都不发
        assertNothing(repayRemindersDue(bill(repayAt = early, repayRemindAt = later, remindedRepay = true), now))
    }

    @Test
    fun `写回标记：还款日先到点时绝不吞掉推后到之后的单独提醒`() {
        val later = tomorrow
        val early = now.minusHours(2)
        val b = bill(repayAt = early, repayRemindAt = later)
        val flags = repayRemindersDue(b, now)
        val (markDue, markCustom) = repayFlagsToMark(b, flags, now)
        assertTrue(markDue)
        assertFalse(markCustom, "推后到未来的单独提醒不能提前置为已发")

        val bothDue = bill(repayAt = yesterday, repayRemindAt = yesterday)
        val bothFlags = repayRemindersDue(bothDue, now)
        val (markDue2, markCustom2) = repayFlagsToMark(bothDue, bothFlags, now)
        assertTrue(markDue2)
        assertTrue(markCustom2, "已经一起过期的单独提醒应同步标记为已发")
    }
}
