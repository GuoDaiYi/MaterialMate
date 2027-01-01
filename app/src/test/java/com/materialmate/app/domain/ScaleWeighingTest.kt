package com.materialmate.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScaleWeighingTest {

    @Test
    fun parseWeightPacket_validAndStable() {
        val stable = ScaleProtocol.parseWeightPacket("W:940,1\n")
        assertNotNull(stable)
        assertEquals(940, stable?.grossGrams)
        assertTrue(stable!!.stable)

        val settling = ScaleProtocol.parseWeightPacket("W:-12,0")
        assertNotNull(settling)
        assertEquals(-12, settling?.grossGrams)
        assertFalse(settling!!.stable)
    }

    @Test
    fun parseWeightPacket_rejectsMalformedAndOutOfRange() {
        assertNull(ScaleProtocol.parseWeightPacket(""))
        assertNull(ScaleProtocol.parseWeightPacket("X:500,1"))
        assertNull(ScaleProtocol.parseWeightPacket("W:500"))
        assertNull(ScaleProtocol.parseWeightPacket("W:abc,1"))
        assertNull(ScaleProtocol.parseWeightPacket("W:500,2"))
        assertNull(ScaleProtocol.parseWeightPacket("W:25000,1"))
        assertNull(ScaleProtocol.parseWeightPacket("W:-5000,1"))
    }

    @Test
    fun parseInfoPacket_validAndMalformed() {
        val info = ScaleProtocol.parseInfoPacket("I:1.0.0,420.50,83812\n")
        assertNotNull(info)
        assertEquals("1.0.0", info?.firmwareVersion)
        assertEquals(420.50, info!!.calibrationFactor, 0.001)
        assertEquals(83812L, info.zeroOffset)

        assertNull(ScaleProtocol.parseInfoPacket("I:1.0.0,0,100"))
        assertNull(ScaleProtocol.parseInfoPacket("I:1.0.0,420"))
        assertNull(ScaleProtocol.parseInfoPacket("W:100,1"))
    }

    @Test
    fun commands_formatProperly() {
        assertEquals("TARE", ScaleProtocol.tareCommand())
        assertEquals("CAL:500", ScaleProtocol.calibrateCommand(500))
        assertEquals("RESET_CAL", ScaleProtocol.resetCalCommand())
    }

    @Test(expected = IllegalArgumentException::class)
    fun calibrateCommand_rejectsZero() {
        ScaleProtocol.calibrateCommand(0)
    }

    @Test
    fun computeWeighDiff_consumeMode() {
        val diff = ScaleWeightMath.computeWeighDiff(
            grossGrams = 940,
            tareGrams = 250,
            currentRemainingGrams = 850,
            unitWeightGrams = 1000
        )
        assertEquals(690, diff.netGrams)
        assertEquals(-160, diff.deltaFromBookGrams)
        assertEquals(160, diff.consumedGrams)
        assertEquals(ScaleSyncMode.CONSUME, diff.mode)
        assertFalse(diff.clampedToUnitWeight)
    }

    @Test
    fun computeWeighDiff_markEmptyWhenGrossAtOrBelowTare() {
        val diff = ScaleWeightMath.computeWeighDiff(
            grossGrams = 240,
            tareGrams = 250,
            currentRemainingGrams = 120,
            unitWeightGrams = 1000
        )
        assertEquals(0, diff.netGrams)
        assertEquals(-120, diff.deltaFromBookGrams)
        assertEquals(120, diff.consumedGrams)
        assertEquals(ScaleSyncMode.MARK_EMPTY, diff.mode)
    }

    @Test
    fun computeWeighDiff_calibrateUpAndClampToUnitWeight() {
        val up = ScaleWeightMath.computeWeighDiff(
            grossGrams = 1120,
            tareGrams = 250,
            currentRemainingGrams = 700,
            unitWeightGrams = 1000
        )
        assertEquals(870, up.netGrams)
        assertEquals(170, up.deltaFromBookGrams)
        assertEquals(0, up.consumedGrams)
        assertEquals(ScaleSyncMode.CALIBRATE_UP, up.mode)
        assertFalse(up.clampedToUnitWeight)

        val clamped = ScaleWeightMath.computeWeighDiff(
            grossGrams = 1400,
            tareGrams = 250,
            currentRemainingGrams = 800,
            unitWeightGrams = 1000
        )
        assertEquals(1000, clamped.netGrams)
        assertTrue(clamped.clampedToUnitWeight)
        assertEquals(ScaleSyncMode.CALIBRATE_UP, clamped.mode)
    }

    @Test
    fun computeWeighDiff_noChange() {
        val diff = ScaleWeightMath.computeWeighDiff(
            grossGrams = 750,
            tareGrams = 250,
            currentRemainingGrams = 500,
            unitWeightGrams = 1000
        )
        assertEquals(500, diff.netGrams)
        assertEquals(0, diff.deltaFromBookGrams)
        assertEquals(0, diff.consumedGrams)
        assertEquals(ScaleSyncMode.NO_CHANGE, diff.mode)
    }

    @Test
    fun computeInboundGross_derivesExactTareAndFeedsConsumeLoop() {
        // Step 1: Check-in full new roll (filament + spool) at 1248 g for a 1000 g nominal spool
        val inbound = ScaleWeightMath.computeInboundGross(grossGrams = 1248, nominalNetGrams = 1000)
        assertTrue(inbound.valid)
        assertEquals(248, inbound.derivedTareGrams)
        assertEquals(1000, inbound.nominalNetGrams)

        // Step 2: Later after printing, place roll back on scale reading 1088 g gross
        val consumeDiff = ScaleWeightMath.computeWeighDiff(
            grossGrams = 1088,
            tareGrams = inbound.derivedTareGrams,
            currentRemainingGrams = inbound.nominalNetGrams,
            unitWeightGrams = inbound.nominalNetGrams
        )
        assertEquals(840, consumeDiff.netGrams)
        assertEquals(160, consumeDiff.consumedGrams)
        assertEquals(ScaleSyncMode.CONSUME, consumeDiff.mode)
    }

    @Test
    fun computeInboundGross_rejectsGrossBelowNetOrExcessiveTare() {
        val tooLow = ScaleWeightMath.computeInboundGross(grossGrams = 950, nominalNetGrams = 1000)
        assertFalse(tooLow.valid)

        val tooHeavySpool = ScaleWeightMath.computeInboundGross(grossGrams = 3500, nominalNetGrams = 1000)
        assertFalse(tooHeavySpool.valid)

        val exactNet = ScaleWeightMath.computeInboundGross(grossGrams = 1000, nominalNetGrams = 1000)
        assertTrue(exactNet.valid)
        assertEquals(0, exactNet.derivedTareGrams)
    }
}
