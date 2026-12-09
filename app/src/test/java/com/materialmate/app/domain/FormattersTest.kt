package com.materialmate.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Formatters 回归测试。
 *
 * 重点保护「克 → 千克」「分 → 元」两个高频格式化的边界取值：
 * 这两处已由 BigDecimal 改为整数运算，输出必须与改造前逐字符一致，
 * 否则库存页、入库页与各类对话框上的数字会悄悄变形。
 */
class FormattersTest {

    @Test
    fun gramsToKg_coversIntegralFractionalAndNegative() {
        assertEquals("0", Formatters.gramsToKg(0))
        assertEquals("1", Formatters.gramsToKg(1000))
        assertEquals("2", Formatters.gramsToKg(2000))
        assertEquals("15", Formatters.gramsToKg(15000))
        assertEquals("0.5", Formatters.gramsToKg(500))
        assertEquals("0.25", Formatters.gramsToKg(250))
        assertEquals("0.1", Formatters.gramsToKg(100))
        assertEquals("1.5", Formatters.gramsToKg(1500))
        assertEquals("1.234", Formatters.gramsToKg(1234))
        assertEquals("0.001", Formatters.gramsToKg(1))
        assertEquals("0.999", Formatters.gramsToKg(999))
        assertEquals("-0.5", Formatters.gramsToKg(-500))
        assertEquals("-1", Formatters.gramsToKg(-1000))
    }

    @Test
    fun centsToYuan_alwaysTwoDecimals() {
        assertEquals("0.00", Formatters.centsToYuan(0))
        assertEquals("0.05", Formatters.centsToYuan(5))
        assertEquals("0.10", Formatters.centsToYuan(10))
        assertEquals("1.00", Formatters.centsToYuan(100))
        assertEquals("15.00", Formatters.centsToYuan(1500))
        assertEquals("208.96", Formatters.centsToYuan(20896))
        assertEquals("-0.05", Formatters.centsToYuan(-5))
        assertEquals("¥15.00", Formatters.centsToYuanWithSymbol(1500))
        assertEquals("¥208.96", Formatters.centsToYuanWithSymbol(20896L))
    }

    @Test
    fun remainingPercent_roundsAndClamps() {
        assertEquals(100, Formatters.remainingPercent(2000, 2000))
        assertEquals(52, Formatters.remainingPercent(517, 1000))
        assertEquals(94, Formatters.remainingPercent(24415, 26000))
        assertEquals(0, Formatters.remainingPercent(0, 1000))
        assertEquals(0, Formatters.remainingPercent(100, 0))
    }
}
