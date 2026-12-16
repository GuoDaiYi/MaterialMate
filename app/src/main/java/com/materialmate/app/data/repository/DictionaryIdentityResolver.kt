package com.materialmate.app.data.repository

import com.materialmate.app.data.local.dao.DictionaryDao
import com.materialmate.app.data.local.entity.InventoryItemEntity

/**
 * Stable dictionary primary keys carried by one inventory / ledger / purchase
 * snapshot (schema v15). Any field may be null: custom names and names whose
 * dictionary row was deleted stay readable through the snapshot text only.
 */
data class DictionaryIdentity(
    val brandId: Long? = null,
    val typeId: Long? = null,
    val subtypeId: Long? = null
)

/**
 * Single write-side resolver from display names to dictionary primary keys.
 *
 * Callers invoke it inside the same Room transaction as the write, so the
 * resolved id can never refer to a dictionary state different from the one
 * being committed. Matching trims surrounding whitespace and uses SQLite
 * `NOCASE` (the collation of the unique dictionary name indexes); the stored
 * snapshot text keeps the caller's spelling.
 *
 * - Unknown / custom names resolve to null. Nothing is fabricated and a
 *   missing dictionary row never fails a write.
 * - A blank subtype resolves to null; brand / type are also null when blank.
 */
class DictionaryIdentityResolver(private val dictionaryDao: DictionaryDao) {

    suspend fun resolve(brandName: String, typeName: String, subtypeName: String): DictionaryIdentity {
        val brand = brandName.trim()
        val type = typeName.trim()
        val subtype = subtypeName.trim()
        return DictionaryIdentity(
            brandId = brand.takeIf { it.isNotEmpty() }?.let { dictionaryDao.findBrandIdByName(it) },
            typeId = type.takeIf { it.isNotEmpty() }?.let { dictionaryDao.findTypeIdByName(it) },
            subtypeId = subtype.takeIf { it.isNotEmpty() }?.let { dictionaryDao.findSubtypeIdByName(it) }
        )
    }

    /**
     * Identity carried by a ledger row written from [item].
     *
     * The item's own ids are authoritative when present (they were resolved at
     * inventory write time and are kept in sync by the dictionary repositories).
     * Rows created through legacy / direct-SQL fixtures with null ids fall back
     * to resolving the snapshot names now; unknown names stay null.
     */
    suspend fun resolveForItem(item: InventoryItemEntity): DictionaryIdentity {
        if (item.brandId != null && item.typeId != null) {
            return DictionaryIdentity(item.brandId, item.typeId, item.subtypeId)
        }
        val resolved = resolve(item.brandName, item.typeName, item.subtypeName)
        return DictionaryIdentity(
            brandId = item.brandId ?: resolved.brandId,
            typeId = item.typeId ?: resolved.typeId,
            subtypeId = item.subtypeId ?: resolved.subtypeId
        )
    }
}
