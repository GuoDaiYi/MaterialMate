package com.materialmate.app.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveLayoutTest {

    @Test
    fun windowWidthClassFollowsOfficialAndroidBreakpoints() {
        assertEquals(WindowWidthClass.COMPACT, WindowWidthClass.fromWidthDp(360))
        assertEquals(WindowWidthClass.COMPACT, WindowWidthClass.fromWidthDp(599))
        assertEquals(WindowWidthClass.MEDIUM, WindowWidthClass.fromWidthDp(600))
        assertEquals(WindowWidthClass.MEDIUM, WindowWidthClass.fromWidthDp(839))
        assertEquals(WindowWidthClass.EXPANDED, WindowWidthClass.fromWidthDp(840))
        assertEquals(WindowWidthClass.EXPANDED, WindowWidthClass.fromWidthDp(1280))
    }

    @Test
    fun navigationRailActivatesOnlyAtMediumAndExpandedWidths() {
        assertFalse(WindowWidthClass.COMPACT.useNavigationRail)
        assertTrue(WindowWidthClass.MEDIUM.useNavigationRail)
        assertTrue(WindowWidthClass.EXPANDED.useNavigationRail)
    }

    @Test
    fun maxWidthCapsLargeScreensAndLeavesCompactUnconstrained() {
        assertEquals(Dp.Unspecified, adaptiveContentMaxWidth(WindowWidthClass.COMPACT, isFormOrSettings = true))
        assertEquals(Dp.Unspecified, adaptiveContentMaxWidth(WindowWidthClass.COMPACT, isFormOrSettings = false))
        assertEquals(640.dp, adaptiveContentMaxWidth(WindowWidthClass.MEDIUM, isFormOrSettings = true))
        assertEquals(720.dp, adaptiveContentMaxWidth(WindowWidthClass.MEDIUM, isFormOrSettings = false))
        assertEquals(680.dp, adaptiveContentMaxWidth(WindowWidthClass.EXPANDED, isFormOrSettings = true))
        assertEquals(840.dp, adaptiveContentMaxWidth(WindowWidthClass.EXPANDED, isFormOrSettings = false))
    }
}
