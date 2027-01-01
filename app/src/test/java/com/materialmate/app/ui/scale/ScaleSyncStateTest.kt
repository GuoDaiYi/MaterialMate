package com.materialmate.app.ui.scale

import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.scale.ScaleConnectionState
import com.materialmate.app.data.scale.ScaleLiveState
import com.materialmate.app.data.scale.ScalePreferences
import com.materialmate.app.data.scale.ScalePreferencesRepository
import com.materialmate.app.domain.ScaleSyncMode
import com.materialmate.app.ui.consume.ConsumableRoll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScaleSyncStateTest {

    @Test
    fun tareMapCodec_roundTripsAndSkipsCorruptEntries() {
        val encoded = ScalePreferencesRepository.encodeTareMap(mapOf(3L to 250, 1L to 140, 2L to 200))
        assertEquals("1:140;2:200;3:250", encoded)

        val decoded = ScalePreferencesRepository.decodeTareMap("1:140;bad;2:9999;3:250;x:100;")
        assertEquals(mapOf(1L to 140, 3L to 250), decoded)
    }

    @Test
    fun scalePreferences_fallsBackToDefaultTare() {
        val prefs = ScalePreferences(defaultTareGrams = 220, spoolTypeTareMap = mapOf(5L to 140))
        assertEquals(140, prefs.tareForSpoolType(5L))
        assertEquals(220, prefs.tareForSpoolType(99L))
        assertEquals(220, prefs.tareForSpoolType(null))
    }

    @Test
    fun stringIntMapCodec_roundTripsAndFiltersInvalidEntries() {
        val encoded = ScalePreferencesRepository.encodeStringIntMap(
            linkedMapOf("roll-b" to 1250, "roll-a" to 248),
            maxValue = 50000
        )
        assertEquals("roll-b:1250;roll-a:248", encoded)

        val decoded = ScalePreferencesRepository.decodeStringIntMap(
            raw = "roll-a:248;bad;roll-c:-5;roll-d:99999;roll-b:1250;",
            maxValue = 50000
        )
        assertEquals(mapOf("roll-a" to 248, "roll-b" to 1250), decoded)
    }

    @Test
    fun scalePreferences_tareForRoll_prioritizesRollThenSpoolTypeThenDefault() {
        val prefs = ScalePreferences(
            defaultTareGrams = 220,
            spoolTypeTareMap = mapOf(5L to 140),
            rollInitialGrossMap = mapOf("r1" to 1248),
            rollTareMap = mapOf("r1" to 248)
        )

        assertEquals(248, prefs.tareForRoll("r1", 5L))
        assertEquals(1248, prefs.initialGrossForRoll("r1"))
        assertTrue(prefs.hasDedicatedRollTare("r1"))

        assertEquals(140, prefs.tareForRoll("r2", 5L))
        assertEquals(null, prefs.initialGrossForRoll("r2"))
        assertFalse(prefs.hasDedicatedRollTare("r2"))

        assertEquals(220, prefs.tareForRoll("r2", 99L))
        assertEquals(220, prefs.tareForRoll(null, null))
    }

    @Test
    fun uiState_canSyncOnlyWhenLiveRollSelectedAndChanged() {
        val roll = ConsumableRoll(
            item = InventoryItemEntity(
                id = "r1",
                ticketNo = "261229-BAM-WH-PLA-Basic-01",
                brandName = "拓竹",
                typeName = "PLA",
                subtypeName = "Basic",
                colorName = "白",
                colorHex = "#FFFFFF",
                colorHexes = "#FFFFFF",
                unitWeightGrams = 1000,
                remainingGrams = 850,
                unitPriceCents = 5900,
                inboundDate = "2026-12-29",
                note = "",
                status = "IN_USE",
                createdAt = 1L
            )
        )

        val offline = ScaleSyncUiState(
            live = ScaleLiveState(connection = ScaleConnectionState.DISCONNECTED, grossGrams = 940),
            selectedRoll = roll,
            tareInput = "250"
        )
        assertFalse(offline.canSync)

        val sameWeight = offline.copy(
            live = ScaleLiveState(connection = ScaleConnectionState.DEMO, grossGrams = 1100, stable = true)
        )
        assertEquals(ScaleSyncMode.NO_CHANGE, sameWeight.diff?.mode)
        assertFalse(sameWeight.canSync)

        val ready = offline.copy(
            live = ScaleLiveState(connection = ScaleConnectionState.DEMO, grossGrams = 940, stable = true)
        )
        assertEquals(690, ready.netGramsPreview)
        assertEquals(ScaleSyncMode.CONSUME, ready.diff?.mode)
        assertEquals(160, ready.diff?.consumedGrams)
        assertTrue(ready.canSync)
    }
}
