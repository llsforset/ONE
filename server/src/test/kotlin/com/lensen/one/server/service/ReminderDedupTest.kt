package com.lensen.one.server.service

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class ReminderDedupTest {

    @Test
    fun `相差不超过一分钟算同一次提醒`() {
        val occur = LocalDateTime.of(2026, 12, 10, 10, 0)
        assertTrue(remindersNearlySimultaneous(occur, occur))
        assertTrue(remindersNearlySimultaneous(occur.plusSeconds(60), occur))
        assertTrue(remindersNearlySimultaneous(occur.minusSeconds(30), occur))
    }

    @Test
    fun `差超过一分钟、或者还在未来很久，就要各推各的`() {
        val occur = LocalDateTime.of(2026, 12, 10, 10, 0)
        assertFalse(remindersNearlySimultaneous(occur.plusSeconds(61), occur))
        assertFalse(remindersNearlySimultaneous(occur.plusHours(2), occur))
        assertFalse(remindersNearlySimultaneous(null, occur))
    }
}
