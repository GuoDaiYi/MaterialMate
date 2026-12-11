package com.materialmate.app.domain

import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OriginalSpoolTypeTest {

    private fun brand(name: String, code: String) = BrandEntity(name = name, code = code, sortOrder = 0)

    private fun spoolType(name: String, code: String) =
        SpoolTypeEntity(name = name, code = code, detachableByDefault = true)

    @Test
    fun find_prefersMatchingCode() {
        val types = listOf(
            spoolType("自行打印", "DIY"),
            spoolType("拓竹原厂", "BAM")
        )
        assertEquals("拓竹原厂", OriginalSpoolType.find(brand("拓竹", "BAM"), types)?.name)
    }

    @Test
    fun find_matchesNameWithSpacesAndCase() {
        val types = listOf(spoolType("GEEK 原厂", "GEK"))
        assertEquals("GEEK 原厂", OriginalSpoolType.find(brand("geek", "GEX"), types)?.name)
    }

    @Test
    fun find_ignoresUnrelatedTypes() {
        val types = listOf(spoolType("自行打印", "DIY"), spoolType("三绿原厂", "SUN"))
        assertNull(OriginalSpoolType.find(brand("爱乐酷", "ELE"), types))
    }

    @Test
    fun defaultName_usesBrandNameAndStaysWithinLimit() {
        assertEquals("拓竹原厂", OriginalSpoolType.defaultName(" 拓竹 "))
        val longName = "超长品牌名称".repeat(6)
        assertEquals(30, OriginalSpoolType.defaultName(longName).length)
        assertEquals("原厂", OriginalSpoolType.defaultName(""))
    }
}
