package com.materialmate.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorSpecTest {

    @Test
    fun `多色名称与代号按顺序拼接`() {
        val spec = ColorSpec(
            names = listOf("红", "金"),
            hexes = listOf("#E53935", "#D4AF37")
        )
        assertEquals("红/金", spec.displayName)
        assertEquals("RDGD", spec.joinedCodes)
        assertEquals("#E53935|#D4AF37", spec.joinedHexes)
        assertEquals("#E53935", spec.primaryHex)
    }

    @Test
    fun `三色单号代号拼接为六位`() {
        val spec = ColorSpec(
            names = listOf("蓝", "紫", "青"),
            hexes = listOf("#2F6FED", "#8E24AA", "#26C6DA")
        )
        assertEquals("BUVTTQ", spec.joinedCodes)
    }

    @Test
    fun `自定义色用 HEX 作名称并取末两位作代号`() {
        val spec = ColorSpec.of("#8E24AA", "#8E24AA")
        assertEquals("#8E24AA", spec.displayName)
        assertEquals("AA", spec.joinedCodes)
    }

    @Test
    fun `历史单色数据可还原`() {
        val spec = ColorSpec.fromItem(colorName = "红", colorHexes = "", colorHex = "#E53935")
        assertEquals(listOf("红"), spec.names)
        assertEquals(listOf("#E53935"), spec.hexes)
        assertEquals("RD", spec.joinedCodes)
    }

    @Test
    fun `名称与色值数量不一致时按最长一侧补齐`() {
        val spec = ColorSpec.fromItem(colorName = "红/金", colorHexes = "", colorHex = "#E53935")
        assertEquals(2, spec.names.size)
        assertEquals(2, spec.hexes.size)
        assertEquals("#E53935", spec.hexes[1])
    }

    @Test
    fun `丝绸料最多三色其余子项一色`() {
        assertTrue(MaterialRules.allowsMultipleColors("Silk"))
        assertEquals(3, MaterialRules.maxColors("Silk"))
        assertEquals(1, MaterialRules.maxColors("Basic"))
        assertEquals(1, MaterialRules.maxColors(""))
    }
}
