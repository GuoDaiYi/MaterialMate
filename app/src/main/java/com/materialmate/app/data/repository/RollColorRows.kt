package com.materialmate.app.data.repository

import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.RollColorEntity
import com.materialmate.app.domain.ColorSpec
import java.util.Locale

/**
 * Pure mapping between the legacy colour snapshot columns
 * (`colorName` / `colorHexes` / `colorHex`) and the normalised `roll_color`
 * rows. Kept free of Android/Room types so JVM tests can cover the mapping.
 */
internal object RollColorRows {

    /**
     * Canonical form of the legacy snapshot columns. `colorName` is the `/`
     * joined component list, `colorHexes` is the `|` joined hex list and
     * `colorHex` is the first component hex (ColorSpec's primary hex).
     */
    data class CanonicalColor(
        val name: String,
        val hex: String,
        val hexes: String,
        val hexCount: Int
    )

    fun canonical(colorName: String, colorHexes: String, colorHex: String): CanonicalColor {
        val spec = ColorSpec.fromItem(colorName, colorHexes, colorHex)
        return CanonicalColor(
            name = spec.displayName,
            hex = spec.primaryHex.ifEmpty { colorHex.trim() },
            hexes = spec.joinedHexes,
            hexCount = spec.size
        )
    }

    /**
     * Case-insensitive dictionary lookup by name. ColorLabelEntity.name is
     * declared NOCASE in SQLite, so matching is trimmed + lowercase on both
     * sides of the map.
     */
    fun labelIdsByLowerName(colors: List<ColorLabelEntity>): Map<String, Long> =
        colors.associate { it.name.trim().lowercase(Locale.ROOT) to it.id }

    /**
     * One row per colour component of the roll, position starting at 0, using
     * exactly the [ColorSpec] parse of the snapshot columns. Unknown/custom
     * colours get `colorLabelId = null`; the name and hex are still stored.
     */
    fun build(
        itemId: String,
        colorName: String,
        colorHexes: String,
        colorHex: String,
        labelIds: Map<String, Long>
    ): List<RollColorEntity> {
        val spec = ColorSpec.fromItem(colorName, colorHexes, colorHex)
        return spec.names.mapIndexed { position, name ->
            RollColorEntity(
                itemId = itemId,
                position = position,
                name = name,
                hex = spec.hexes.getOrElse(position) { colorHex.trim() },
                colorLabelId = labelIds[name.trim().lowercase(Locale.ROOT)]
            )
        }
    }

    /** Rebuilds the legacy snapshot strings from already stored rows in position order. */
    fun snapshotOf(rows: List<RollColorEntity>): CanonicalColor {
        val ordered = rows.sortedBy { it.position }
        return CanonicalColor(
            name = ordered.joinToString("/") { it.name },
            hex = ordered.firstOrNull()?.hex.orEmpty(),
            hexes = ordered.joinToString("|") { it.hex },
            hexCount = ordered.size
        )
    }
}
