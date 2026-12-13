package com.materialmate.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 入库页「自定义单卷重量」解析的回归测试。
 *
 * 输入以千克为单位、最多 3 位小数（精确到克），允许区间 0.05–20 kg。
 * 这里保护的是「入库表单里保存不进去的边界值」——太轻 / 太重 / 小数过多 / 非数字，
 * 任何一项解析错都会让库存里出现无法用字典表达的重量。
 */
class WeightInputTest {

    @Test
    fun parseGrams_acceptsPresetsAndCustomValues() {
        assertEquals(1000, WeightInput.parseGrams("1"))
        assertEquals(500, WeightInput.parseGrams("0.5"))
        assertEquals(750, WeightInput.parseGrams("0.75"))
        assertEquals(1234, WeightInput.parseGrams("1.234"))
        assertEquals(50, WeightInput.parseGrams("0.05"))
        assertEquals(20000, WeightInput.parseGrams("20"))
        // 前后空格可忽略：键盘 / 输入法偶尔会带入
        assertEquals(250, WeightInput.parseGrams(" 0.25 "))
    }

    @Test
    fun parseGrams_rejectsOutOfRange() {
        assertNull(WeightInput.parseGrams("0"))
        assertNull(WeightInput.parseGrams("0.049"))
        assertNull(WeightInput.parseGrams("20.001"))
        assertNull(WeightInput.parseGrams("100"))
    }

    @Test
    fun parseGrams_rejectsMalformedInput() {
        assertNull(WeightInput.parseGrams(""))
        assertNull(WeightInput.parseGrams("   "))
        assertNull(WeightInput.parseGrams("abc"))
        assertNull(WeightInput.parseGrams("-1"))
        assertNull(WeightInput.parseGrams("1."))
        assertNull(WeightInput.parseGrams(".5"))
        assertNull(WeightInput.parseGrams("1.2345"))
        assertNull(WeightInput.parseGrams("1,5"))
    }

    @Test
    fun isAllowed_matchesParseRange() {
        assertEquals(true, WeightInput.isAllowed(50))
        assertEquals(true, WeightInput.isAllowed(20000))
        assertEquals(false, WeightInput.isAllowed(49))
        assertEquals(false, WeightInput.isAllowed(20001))
    }
}
