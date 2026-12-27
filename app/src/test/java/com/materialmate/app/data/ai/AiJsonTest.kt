package com.materialmate.app.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiJsonTest {

    @Test
    fun roundTripsNestedObjectsArraysAndPrimitives() {
        val input = linkedMapOf<String, Any?>(
            "model" to "deepseek-chat",
            "temperature" to 0.3,
            "count" to 42L,
            "enabled" to true,
            "disabled" to false,
            "missing" to null,
            "note" to "Line 1\nLine \"2\" \\ \t 中文\u2605",
            "list" to listOf("a", 1, mapOf("nested" to "ok"))
        )
        val json = AiJson.stringify(input)
        val parsed = AiJson.parseObject(json)

        assertEquals("deepseek-chat", parsed.str("model"))
        assertEquals(0.3, parsed.double("temperature")!!, 1e-6)
        assertEquals(42, parsed.int("count"))
        assertEquals(42L, parsed.long("count"))
        assertEquals(true, parsed.bool("enabled"))
        assertEquals(false, parsed.bool("disabled"))
        assertNull(parsed["missing"])
        assertEquals("Line 1\nLine \"2\" \\ \t 中文\u2605", parsed.str("note"))

        val list = parsed.arr("list")!!
        assertEquals(3, list.size)
        assertEquals("a", list[0])
        assertEquals(1L, list[1])
        assertEquals("ok", (list[2] as Map<*, *>).str("nested"))
    }

    @Test
    fun parsesUnicodeEscapes() {
        val parsed = AiJson.parseObject("""{"msg":"\u4f60\u597d","val":1e2}""")
        assertEquals("你好", parsed.str("msg"))
        assertEquals(100.0, parsed.double("val")!!, 1e-6)
    }

    @Test(expected = AiJson.FormatException::class)
    fun rejectsMalformedJson() {
        AiJson.parseObject("""{"broken": [1, 2}""")
    }

    @Test(expected = AiJson.FormatException::class)
    fun rejectsTrailingGarbage() {
        AiJson.parseObject("""{"ok":true} extra""")
    }

    @Test
    fun sanitizesNonFiniteNumbersAsNull() {
        val json = AiJson.stringify(mapOf("nan" to Double.NaN, "inf" to Double.POSITIVE_INFINITY))
        val parsed = AiJson.parseObject(json)
        assertTrue(parsed.containsKey("nan"))
        assertNull(parsed["nan"])
        assertNull(parsed["inf"])
    }
}
