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
    fun gramsToKgUpToTwoDecimals_trimsTrailingZerosAfterRoundingToHundredths() {
        assertEquals("0", Formatters.gramsToKgUpToTwoDecimals(0))
        assertEquals("0", Formatters.gramsToKgUpToTwoDecimals(4))
        assertEquals("0.01", Formatters.gramsToKgUpToTwoDecimals(5))
        // 只有一位有效小数：保留一位，不补 0。
        assertEquals("0.1", Formatters.gramsToKgUpToTwoDecimals(100))
        assertEquals("0.6", Formatters.gramsToKgUpToTwoDecimals(600))
        assertEquals("1.2", Formatters.gramsToKgUpToTwoDecimals(1200))
        // 整数：完全不带小数点。
        assertEquals("1", Formatters.gramsToKgUpToTwoDecimals(1000))
        assertEquals("2", Formatters.gramsToKgUpToTwoDecimals(2000))
        // 两位小数：保留百分位（0.08 不能变成 0.8），五入边界也要进位。
        assertEquals("0.08", Formatters.gramsToKgUpToTwoDecimals(75))
        assertEquals("0.05", Formatters.gramsToKgUpToTwoDecimals(50))
        assertEquals("1.23", Formatters.gramsToKgUpToTwoDecimals(1234))
        assertEquals("1.24", Formatters.gramsToKgUpToTwoDecimals(1235))
        assertEquals("12.35", Formatters.gramsToKgUpToTwoDecimals(12345))
        // 先四舍五入到两位小数，再按有效小数位去尾零。
        assertEquals("1", Formatters.gramsToKgUpToTwoDecimals(999))
        assertEquals("1.5", Formatters.gramsToKgUpToTwoDecimals(1499))
        // 带单位与负数边界。
        assertEquals("1.5 kg", Formatters.gramsToKgUpToTwoDecimalsWithUnit(1500))
        assertEquals("1 kg", Formatters.gramsToKgUpToTwoDecimalsWithUnit(1000L))
        assertEquals("0.6 kg", Formatters.gramsToKgUpToTwoDecimalsWithUnit(600))
        assertEquals("0.2 kg", Formatters.gramsToKgUpToTwoDecimalsWithUnit(200))
        assertEquals("0.08 kg", Formatters.gramsToKgUpToTwoDecimalsWithUnit(75))
        assertEquals("-1.24 kg", Formatters.gramsToKgUpToTwoDecimalsWithUnit(-1235))
        assertEquals("0 kg", Formatters.gramsToKgUpToTwoDecimalsWithUnit(-4))
        // 旧格式仍保持去尾零，避免影响库存 / 入库等其它页面。
        assertEquals("0.6", Formatters.gramsToKg(600))
        assertEquals("1", Formatters.gramsToKg(1000))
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
