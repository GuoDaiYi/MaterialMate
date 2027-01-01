package com.materialmate.app.domain

import java.util.UUID
import kotlin.math.abs

/**
 * BLE GATT protocol constants and parsers shared verbatim with
 * `hardware/firmware/PROTOCOL.md` (ESP32-C3 SuperMini + HX711 Smart Scale).
 */
object ScaleProtocol {
    const val DEVICE_NAME_PREFIX = "MM-Scale"

    val SERVICE_UUID: UUID = UUID.fromString("6d617465-7269-616c-7363-616c65000001")
    val WEIGHT_CHAR_UUID: UUID = UUID.fromString("6d617465-7269-616c-7363-616c65000002")
    val COMMAND_CHAR_UUID: UUID = UUID.fromString("6d617465-7269-616c-7363-616c65000003")
    val INFO_CHAR_UUID: UUID = UUID.fromString("6d617465-7269-616c-7363-616c65000004")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val MIN_VALID_GRAMS = -1000
    const val MAX_VALID_GRAMS = 10_000

    data class ScaleReading(
        val grossGrams: Int,
        val stable: Boolean
    )

    data class ScaleDeviceInfo(
        val firmwareVersion: String,
        val calibrationFactor: Double,
        val zeroOffset: Long
    )

    /**
     * Parses a compact UTF-8 packet formatted as `W:<grossGrams>,<stable:0|1>\n`.
     * Returns null for malformed or out-of-range frames so noise never corrupts state.
     */
    fun parseWeightPacket(raw: String): ScaleReading? {
        val text = raw.trim()
        if (!text.startsWith("W:")) return null
        val payload = text.removePrefix("W:")
        val comma = payload.indexOf(',')
        if (comma <= 0 || comma >= payload.lastIndex) return null
        val grams = payload.substring(0, comma).trim().toIntOrNull() ?: return null
        if (grams !in MIN_VALID_GRAMS..MAX_VALID_GRAMS) return null
        val stableToken = payload.substring(comma + 1).trim()
        val stable = when (stableToken) {
            "1" -> true
            "0" -> false
            else -> return null
        }
        return ScaleReading(grossGrams = grams, stable = stable)
    }

    /**
     * Parses a device metadata packet formatted as `I:<fwVer>,<calFactor>,<zeroOffset>\n`.
     */
    fun parseInfoPacket(raw: String): ScaleDeviceInfo? {
        val text = raw.trim()
        if (!text.startsWith("I:")) return null
        val parts = text.removePrefix("I:").split(',')
        if (parts.size != 3) return null
        val fw = parts[0].trim().ifEmpty { return null }
        val factor = parts[1].trim().toDoubleOrNull()?.takeIf { it.isFinite() && abs(it) > 0.0 } ?: return null
        val offset = parts[2].trim().toLongOrNull() ?: return null
        return ScaleDeviceInfo(
            firmwareVersion = fw,
            calibrationFactor = factor,
            zeroOffset = offset
        )
    }

    fun tareCommand(): String = "TARE"

    fun calibrateCommand(knownGrams: Int): String {
        require(knownGrams in 1..5000) { "校准砝码需在 1–5000 g 之间" }
        return "CAL:$knownGrams"
    }

    fun resetCalCommand(): String = "RESET_CAL"
}

enum class ScaleSyncMode {
    CONSUME,
    MARK_EMPTY,
    CALIBRATE_UP,
    NO_CHANGE
}

data class ScaleWeighDiff(
    val grossGrams: Int,
    val tareGrams: Int,
    val netGrams: Int,
    val clampedToUnitWeight: Boolean,
    val currentRemainingGrams: Int,
    val deltaFromBookGrams: Int,
    val mode: ScaleSyncMode
) {
    /** Positive grams consumed when [mode] is [ScaleSyncMode.CONSUME] or [ScaleSyncMode.MARK_EMPTY]. */
    val consumedGrams: Int get() = (-deltaFromBookGrams).coerceAtLeast(0)
}

data class InboundGrossWeighResult(
    val grossGrams: Int,
    val nominalNetGrams: Int,
    val derivedTareGrams: Int,
    val valid: Boolean
)

object ScaleWeightMath {
    val DEFAULT_TARE_PRESETS: List<Int> = listOf(0, 140, 180, 200, 250)
    const val DEFAULT_TARE_GRAMS = 250
    const val MAX_TARE_GRAMS = 2000

    /**
     * Derives the exact empty-spool tare weight from a new roll's gross check-in weight
     * (`filament + spool`) and its nominal net filament weight (e.g. 1000 g).
     *
     * When the user checks in a roll with gross weight `1248 g` and net `1000 g`,
     * `derivedTareGrams = 248 g` is saved for that roll (and its spool type), so later
     * placing the roll back on the scale during consumption automatically computes
     * `remainingNet = currentGross - 248 g` and `consumed = 1248 - currentGross`.
     */
    fun computeInboundGross(
        grossGrams: Int,
        nominalNetGrams: Int
    ): InboundGrossWeighResult {
        val safeNet = nominalNetGrams.coerceAtLeast(1)
        val rawTare = grossGrams - safeNet
        val valid = grossGrams >= safeNet && rawTare in 0..MAX_TARE_GRAMS
        return InboundGrossWeighResult(
            grossGrams = grossGrams,
            nominalNetGrams = safeNet,
            derivedTareGrams = rawTare.coerceIn(0, MAX_TARE_GRAMS),
            valid = valid
        )
    }

    /**
     * Converts a live gross scale reading and spool tare weight into a bounded net
     * filament weight and compares it against the roll's current book remaining grams.
     *
     * - `netGrams` is clamped to `0..unitWeightGrams`.
     * - Lower net than book => `CONSUME` (or `MARK_EMPTY` when `netGrams == 0`).
     * - Higher net than book => `CALIBRATE_UP` (recorded as `ADJUST` so stats never count negative usage).
     * - Equal => `NO_CHANGE`.
     */
    fun computeWeighDiff(
        grossGrams: Int,
        tareGrams: Int,
        currentRemainingGrams: Int,
        unitWeightGrams: Int
    ): ScaleWeighDiff {
        val safeTare = tareGrams.coerceAtLeast(0)
        val safeUnit = unitWeightGrams.coerceAtLeast(1)
        val safeCurrent = currentRemainingGrams.coerceIn(0, safeUnit)
        val rawNet = (grossGrams - safeTare).coerceAtLeast(0)
        val clamped = rawNet > safeUnit
        val netGrams = rawNet.coerceAtMost(safeUnit)
        val delta = netGrams - safeCurrent
        val mode = when {
            delta < 0 && netGrams == 0 -> ScaleSyncMode.MARK_EMPTY
            delta < 0 -> ScaleSyncMode.CONSUME
            delta > 0 -> ScaleSyncMode.CALIBRATE_UP
            else -> ScaleSyncMode.NO_CHANGE
        }
        return ScaleWeighDiff(
            grossGrams = grossGrams,
            tareGrams = safeTare,
            netGrams = netGrams,
            clampedToUnitWeight = clamped,
            currentRemainingGrams = safeCurrent,
            deltaFromBookGrams = delta,
            mode = mode
        )
    }
}
