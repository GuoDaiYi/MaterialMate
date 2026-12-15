package com.materialmate.app.ui.consume

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ConsumeInputTest {

    @Test
    fun sanitizeKeepsDigitOrderAndLimitsSixDigits() {
        assertEquals("123456", sanitizeConsumeInput("1a2b34567"))
        assertEquals("", sanitizeConsumeInput("abc"))
    }

    @Test
    fun normalDigitEditingIsReturnedUnchanged() {
        val value = TextFieldValue(text = "123", selection = TextRange(1))
        assertSame(value, sanitizeConsumeField(value))
        val another = TextFieldValue(text = "12", selection = TextRange(1))
        assertSame(another, sanitizeConsumeField(another))
    }

    @Test
    fun filteringNonDigitsKeepsCursorBeforeSameDigit() {
        val value = TextFieldValue(text = "12g34", selection = TextRange(3))
        val sanitized = sanitizeConsumeField(value)
        assertEquals("1234", sanitized.text)
        assertEquals(TextRange(2), sanitized.selection)
    }

    @Test
    fun truncatingToSixDigitsClampsCursorToEnd() {
        val value = TextFieldValue(text = "1234567", selection = TextRange(7))
        val sanitized = sanitizeConsumeField(value)
        assertEquals("123456", sanitized.text)
        assertEquals(TextRange(6), sanitized.selection)
    }

    @Test
    fun searchLimitPreservesCursorWithinLimit() {
        val value = TextFieldValue(text = "a".repeat(MAX_SEARCH_LENGTH + 5), selection = TextRange(10))
        val limited = limitSearchField(value)
        assertEquals(MAX_SEARCH_LENGTH, limited.text.length)
        assertEquals(TextRange(10), limited.selection)
    }
}
