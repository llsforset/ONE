package com.lensen.one.server.entity

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

/** 管理员直接添加的账单（没走过审核）怎么认：见 [addedDirectly]。已审核列表靠它把这种筛掉 */
class RecordDirectAddTest {

    private val created = LocalDateTime.of(2026, 12, 11, 10, 0, 0)

    private fun bill(
        status: RecordStatus = RecordStatus.APPROVED,
        submitter: Long = 8,
        approver: Long? = 8,
        approvedAt: LocalDateTime? = created,
        createdAt: LocalDateTime = created,
    ) = Record().apply {
        type = RecordType.BILL
        memberId = submitter
        this.status = status
        approvedBy = approver
        this.approvedAt = approvedAt
        this.createdAt = createdAt
    }

    @Test
    fun `直接添加：提交人和审批人是同一个，审批时间就是建的时间`() {
        assertTrue(bill().addedDirectly())
    }

    @Test
    fun `写库比记审批时间晚了不到两秒（跨过了一个秒的边界）也算`() {
        assertTrue(bill(approvedAt = created.minusSeconds(1)).addedDirectly())
        assertTrue(bill(approvedAt = created.minusSeconds(2)).addedDirectly())
    }

    @Test
    fun `成员提交、管理员审过的：审批人是别人`() {
        assertFalse(bill(submitter = 10, approver = 8).addedDirectly())
    }

    @Test
    fun `管理员自己提交、过一会儿自己去审的：算走过审核`() {
        assertFalse(bill(approvedAt = created.plusSeconds(3)).addedDirectly())
        assertFalse(bill(approvedAt = created.plusMinutes(5)).addedDirectly())
    }

    @Test
    fun `被驳回的、还没审的、报销单都不算直接添加`() {
        assertFalse(bill(status = RecordStatus.REJECTED, approver = null, approvedAt = null).addedDirectly())
        assertFalse(bill(status = RecordStatus.PENDING, approver = null, approvedAt = null).addedDirectly())
        val expense = bill().apply { type = RecordType.EXPENSE }
        assertFalse(expense.addedDirectly())
    }

    @Test
    fun `缺了审批人、审批时间、建的时间的：认不出来，不当作直接添加`() {
        assertFalse(bill(approver = null, approvedAt = null).addedDirectly())
        assertFalse(bill(approvedAt = null).addedDirectly())
        assertFalse(bill().apply { createdAt = null }.addedDirectly())
    }
}
