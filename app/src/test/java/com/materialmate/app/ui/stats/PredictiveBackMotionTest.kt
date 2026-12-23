package com.materialmate.app.ui.stats

import org.junit.Assert.assertEquals
import org.junit.Test

class PredictiveBackMotionTest {

    @Test
    fun scaleInterpolatesFromFullToNinetyPercentAndClamps() {
        assertEquals(1.0f, predictiveBackScale(0f), 0.0001f)
        assertEquals(0.95f, predictiveBackScale(0.5f), 0.0001f)
        assertEquals(0.90f, predictiveBackScale(1f), 0.0001f)
        assertEquals(1.0f, predictiveBackScale(-0.2f), 0.0001f)
        assertEquals(0.90f, predictiveBackScale(1.5f), 0.0001f)
    }

    @Test
    fun cornerRadiusAndTranslationFollowSwipeEdge() {
        assertEquals(0f, predictiveBackCornerDp(0f), 0.0001f)
        assertEquals(24f, predictiveBackCornerDp(1f), 0.0001f)

        assertEquals(0.05f, predictiveBackTranslationFactor(1f, swipeFromLeft = true), 0.0001f)
        assertEquals(-0.05f, predictiveBackTranslationFactor(1f, swipeFromLeft = false), 0.0001f)
        assertEquals(0f, predictiveBackTranslationFactor(0f, swipeFromLeft = true), 0.0001f)
    }
}
