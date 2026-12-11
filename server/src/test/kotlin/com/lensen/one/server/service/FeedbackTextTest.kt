package com.lensen.one.server.service

import com.lensen.one.server.service.FeedbackText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class FeedbackTextTest {

    @Test
    fun `去掉首尾空白`() {
        assertEquals("记账页点开详情会闪退", FeedbackText.normalize("  记账页点开详情会闪退\n "))
    }

    @Test
    fun `只有空白算没填`() {
        assertNull(FeedbackText.normalize(""))
        assertNull(FeedbackText.normalize("   \n\t "))
    }

    @Test
    fun `超过上限的截到上限`() {
        val long = "字".repeat(FeedbackText.MAX + 50)
        assertEquals(FeedbackText.MAX, FeedbackText.normalize(long)!!.length)
        // 正好等于上限的不动
        assertEquals(FeedbackText.MAX, FeedbackText.normalize("字".repeat(FeedbackText.MAX))!!.length)
    }
}
