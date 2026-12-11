package com.lensen.one.server.entity

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** 一笔账的多张材料：第一张在 imagePath（旧版 App 只认它），其余在 imagePaths；只有一张的账单 imagePaths 为空 */
class RecordMaterialsTest {

    @Test
    fun `老数据只有一张：imagePaths 是空的，按 imagePath 算`() {
        val record = Record().apply { imagePath = "202612/a.png" }
        assertEquals(listOf("202612/a.png"), record.materials())
    }

    @Test
    fun `没有材料就是空清单`() {
        assertEquals(emptyList<String>(), Record().materials())
    }

    @Test
    fun `写进多张之后：第一张在 imagePath，全部读得出来，顺序不变`() {
        val record = Record().apply { setMaterials(listOf("202612/a.png", "202612/b.jpg", "202612/c.png")) }
        assertEquals("202612/a.png", record.imagePath)
        assertEquals("202612/a.png,202612/b.jpg,202612/c.png", record.imagePaths)
        assertEquals(listOf("202612/a.png", "202612/b.jpg", "202612/c.png"), record.materials())
    }

    @Test
    fun `从多张减到一张或者全删掉：imagePaths 变回空，不留旧值`() {
        val record = Record().apply { setMaterials(listOf("202612/a.png", "202612/b.jpg")) }
        record.setMaterials(listOf("202612/b.jpg"))
        assertEquals("202612/b.jpg", record.imagePath)
        assertNull(record.imagePaths)
        record.setMaterials(emptyList())
        assertNull(record.imagePath)
        assertNull(record.imagePaths)
        assertEquals(emptyList<String>(), record.materials())
    }

    @Test
    fun `请求里的清单：去空白、去空的、重复的只算一次；没传就是没传`() {
        assertEquals(listOf("a.png", "b.png"), RecordMaterials.normalize(listOf(" a.png ", "", "b.png", "a.png")))
        assertEquals(emptyList<String>(), RecordMaterials.normalize(listOf(" ", "")))
        assertNull(RecordMaterials.normalize(null))
    }
}
