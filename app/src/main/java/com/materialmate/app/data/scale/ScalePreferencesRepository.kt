package com.materialmate.app.data.scale

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.materialmate.app.domain.ScaleWeightMath
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.scaleDataStore by preferencesDataStore(name = "materialmate_scale")

data class ScalePreferences(
    val lastDeviceAddress: String? = null,
    val lastDeviceName: String? = null,
    val defaultTareGrams: Int = ScaleWeightMath.DEFAULT_TARE_GRAMS,
    val spoolTypeTareMap: Map<Long, Int> = emptyMap(),
    /** Per-roll check-in gross weight (`filament + spool`, grams) keyed by `InventoryItemEntity.id`. */
    val rollInitialGrossMap: Map<String, Int> = emptyMap(),
    /** Per-roll exact tare weight (grams) derived at check-in or tuned on the scale, keyed by item id. */
    val rollTareMap: Map<String, Int> = emptyMap()
) {
    fun tareForSpoolType(typeId: Long?): Int {
        if (typeId != null) {
            spoolTypeTareMap[typeId]?.let { return it }
        }
        return defaultTareGrams
    }

    /**
     * Resolves the best tare weight for a roll:
     * 1) Dedicated per-roll tare captured at check-in (`gross - nominalNet`) or saved for this roll;
     * 2) Saved tare for the bound spool type;
     * 3) Global default tare.
     */
    fun tareForRoll(itemId: String?, spoolTypeId: Long?): Int {
        if (!itemId.isNullOrBlank()) {
            rollTareMap[itemId]?.let { return it }
        }
        return tareForSpoolType(spoolTypeId)
    }

    fun initialGrossForRoll(itemId: String?): Int? =
        if (!itemId.isNullOrBlank()) rollInitialGrossMap[itemId] else null

    fun hasDedicatedRollTare(itemId: String?): Boolean =
        !itemId.isNullOrBlank() && rollTareMap.containsKey(itemId)
}

/**
 * Persists BLE scale pairing metadata, per-spool-type remembered tare weights, and
 * end-to-end per-roll check-in gross/tare records inside a dedicated DataStore file
 * so Room schema v16 and `.mmbak` backups remain untouched.
 */
class ScalePreferencesRepository(private val context: Context) {

    private val lastAddressKey = stringPreferencesKey("last_device_address")
    private val lastNameKey = stringPreferencesKey("last_device_name")
    private val defaultTareKey = intPreferencesKey("default_tare_grams")
    private val spoolTypeTareKey = stringPreferencesKey("spool_type_tare_map")
    private val rollInitialGrossKey = stringPreferencesKey("roll_initial_gross_map")
    private val rollTareKey = stringPreferencesKey("roll_tare_map")

    private val safePreferences = context.scaleDataStore.data.catch { error ->
        if (error is IOException) {
            emit(emptyPreferences())
        } else {
            throw error
        }
    }

    val preferences: Flow<ScalePreferences> = safePreferences.map { prefs ->
        ScalePreferences(
            lastDeviceAddress = prefs[lastAddressKey]?.takeIf { it.isNotBlank() },
            lastDeviceName = prefs[lastNameKey]?.takeIf { it.isNotBlank() },
            defaultTareGrams = (prefs[defaultTareKey] ?: ScaleWeightMath.DEFAULT_TARE_GRAMS)
                .coerceIn(0, ScaleWeightMath.MAX_TARE_GRAMS),
            spoolTypeTareMap = decodeTareMap(prefs[spoolTypeTareKey].orEmpty()),
            rollInitialGrossMap = decodeStringIntMap(prefs[rollInitialGrossKey].orEmpty(), maxValue = 25_000),
            rollTareMap = decodeStringIntMap(prefs[rollTareKey].orEmpty(), maxValue = ScaleWeightMath.MAX_TARE_GRAMS)
        )
    }.distinctUntilChanged()

    suspend fun saveLastDevice(address: String, name: String) {
        context.scaleDataStore.edit { prefs ->
            prefs[lastAddressKey] = address
            prefs[lastNameKey] = name
        }
    }

    suspend fun setDefaultTare(grams: Int) {
        val safe = grams.coerceIn(0, ScaleWeightMath.MAX_TARE_GRAMS)
        context.scaleDataStore.edit { prefs ->
            prefs[defaultTareKey] = safe
        }
    }

    suspend fun setSpoolTypeTare(typeId: Long, grams: Int) {
        val safe = grams.coerceIn(0, ScaleWeightMath.MAX_TARE_GRAMS)
        context.scaleDataStore.edit { prefs ->
            val current = decodeTareMap(prefs[spoolTypeTareKey].orEmpty()).toMutableMap()
            current[typeId] = safe
            prefs[spoolTypeTareKey] = encodeTareMap(current)
        }
    }

    suspend fun setRollTare(itemId: String, grams: Int) {
        if (itemId.isBlank()) return
        val safe = grams.coerceIn(0, ScaleWeightMath.MAX_TARE_GRAMS)
        context.scaleDataStore.edit { prefs ->
            val current = decodeStringIntMap(prefs[rollTareKey].orEmpty(), ScaleWeightMath.MAX_TARE_GRAMS).toMutableMap()
            current[itemId] = safe
            prefs[rollTareKey] = encodeStringIntMap(trimOldEntries(current), ScaleWeightMath.MAX_TARE_GRAMS)
        }
    }

    /**
     * Records check-in gross weight (`filament + spool`) and derived empty-spool tare weight
     * for all newly created rolls in a batch, and also remembers the tare for any bound spool types.
     */
    suspend fun recordInboundGrossForRolls(
        itemIds: List<String>,
        grossGrams: Int,
        derivedTareGrams: Int,
        spoolTypeIds: Set<Long> = emptySet()
    ) {
        if (itemIds.isEmpty()) return
        val safeGross = grossGrams.coerceIn(1, 25_000)
        val safeTare = derivedTareGrams.coerceIn(0, ScaleWeightMath.MAX_TARE_GRAMS)
        context.scaleDataStore.edit { prefs ->
            val grossMap = decodeStringIntMap(prefs[rollInitialGrossKey].orEmpty(), 25_000).toMutableMap()
            val tareMap = decodeStringIntMap(prefs[rollTareKey].orEmpty(), ScaleWeightMath.MAX_TARE_GRAMS).toMutableMap()
            itemIds.filter { it.isNotBlank() }.forEach { id ->
                grossMap[id] = safeGross
                tareMap[id] = safeTare
            }
            prefs[rollInitialGrossKey] = encodeStringIntMap(trimOldEntries(grossMap), 25_000)
            prefs[rollTareKey] = encodeStringIntMap(trimOldEntries(tareMap), ScaleWeightMath.MAX_TARE_GRAMS)

            if (spoolTypeIds.isNotEmpty()) {
                val typeTares = decodeTareMap(prefs[spoolTypeTareKey].orEmpty()).toMutableMap()
                spoolTypeIds.forEach { typeId -> typeTares[typeId] = safeTare }
                prefs[spoolTypeTareKey] = encodeTareMap(typeTares)
            }
        }
    }

    companion object {
        private const val MAX_TRACKED_ROLLS = 600

        private fun trimOldEntries(map: MutableMap<String, Int>): Map<String, Int> {
            if (map.size <= MAX_TRACKED_ROLLS) return map
            val excess = map.size - MAX_TRACKED_ROLLS
            val it = map.entries.iterator()
            var removed = 0
            while (it.hasNext() && removed < excess) {
                it.next()
                it.remove()
                removed++
            }
            return map
        }

        /** Encodes `typeId -> tareGrams` compactly without pulling external JSON libraries. */
        fun encodeTareMap(map: Map<Long, Int>): String =
            map.entries
                .sortedBy { it.key }
                .joinToString(";") { (id, grams) -> "$id:${grams.coerceIn(0, ScaleWeightMath.MAX_TARE_GRAMS)}" }

        /** Parses compact `id:grams;...` strings, ignoring any corrupted tokens safely. */
        fun decodeTareMap(raw: String): Map<Long, Int> {
            if (raw.isBlank()) return emptyMap()
            val result = linkedMapOf<Long, Int>()
            raw.split(';').forEach { entry ->
                val sep = entry.indexOf(':')
                if (sep <= 0 || sep >= entry.lastIndex) return@forEach
                val id = entry.substring(0, sep).trim().toLongOrNull() ?: return@forEach
                val grams = entry.substring(sep + 1).trim().toIntOrNull() ?: return@forEach
                if (grams in 0..ScaleWeightMath.MAX_TARE_GRAMS) {
                    result[id] = grams
                }
            }
            return result
        }

        /** Encodes `itemId -> grams` preserving insertion order for bounded retention. */
        fun encodeStringIntMap(map: Map<String, Int>, maxValue: Int = 25_000): String =
            map.entries.joinToString(";") { (id, grams) ->
                val cleanId = id.replace(";", "").replace(":", "").trim()
                "$cleanId:${grams.coerceIn(0, maxValue)}"
            }

        /** Parses compact `itemId:grams;...` strings safely. */
        fun decodeStringIntMap(raw: String, maxValue: Int = 25_000): Map<String, Int> {
            if (raw.isBlank()) return emptyMap()
            val result = linkedMapOf<String, Int>()
            raw.split(';').forEach { entry ->
                val sep = entry.indexOf(':')
                if (sep <= 0 || sep >= entry.lastIndex) return@forEach
                val id = entry.substring(0, sep).trim()
                if (id.isEmpty()) return@forEach
                val grams = entry.substring(sep + 1).trim().toIntOrNull() ?: return@forEach
                if (grams in 0..maxValue) {
                    result[id] = grams
                }
            }
            return result
        }
    }
}
