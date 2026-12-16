package com.materialmate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.MaterialSubtypeEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.data.local.entity.WeightPresetEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DictionaryDao {

    @Query("SELECT * FROM brand ORDER BY sortOrder ASC, id ASC")
    fun observeBrands(): Flow<List<BrandEntity>>

    @Query("SELECT * FROM brand ORDER BY sortOrder ASC, id ASC")
    suspend fun getBrands(): List<BrandEntity>

    @Insert
    suspend fun insertBrand(brand: BrandEntity): Long

    @Query("UPDATE brand SET name = :name, code = :code WHERE id = :id")
    suspend fun updateBrand(id: Long, name: String, code: String)

    @Query("DELETE FROM brand WHERE id = :id")
    suspend fun deleteBrand(id: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM brand WHERE LOWER(name) = LOWER(:name))")
    suspend fun brandExists(name: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM brand WHERE LOWER(name) = LOWER(:name) AND id <> :id)")
    suspend fun brandExistsExcept(name: String, id: Long): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM brand WHERE LOWER(code) = LOWER(:code))")
    suspend fun brandCodeExists(code: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM brand WHERE LOWER(code) = LOWER(:code) AND id <> :id)")
    suspend fun brandCodeExistsExcept(code: String, id: Long): Boolean

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM brand")
    suspend fun nextBrandSortOrder(): Int

    /**
     * Schema v15 stable dictionary lookup: the primary key of the row whose
     * name matches after trimming and ASCII case folding (`NOCASE`, the same
     * collation as the unique name index). Returns null for custom/unknown
     * names so writers never invent a dictionary row.
     */
    @Query("SELECT id FROM brand WHERE name = :name COLLATE NOCASE ORDER BY id ASC LIMIT 1")
    suspend fun findBrandIdByName(name: String): Long?

    @Query("SELECT * FROM material_type ORDER BY sortOrder ASC, id ASC")
    fun observeTypes(): Flow<List<MaterialTypeEntity>>

    @Query("SELECT * FROM material_type ORDER BY sortOrder ASC, id ASC")
    suspend fun getTypes(): List<MaterialTypeEntity>

    @Insert
    suspend fun insertType(type: MaterialTypeEntity): Long

    @Query("UPDATE material_type SET name = :name WHERE id = :id")
    suspend fun updateTypeName(id: Long, name: String)

    @Query("DELETE FROM material_type WHERE id = :id")
    suspend fun deleteType(id: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM material_type WHERE LOWER(name) = LOWER(:name))")
    suspend fun typeExists(name: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM material_type WHERE LOWER(name) = LOWER(:name) AND id <> :id)")
    suspend fun typeExistsExcept(name: String, id: Long): Boolean

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM material_type")
    suspend fun nextTypeSortOrder(): Int

    @Query("SELECT id FROM material_type WHERE name = :name COLLATE NOCASE ORDER BY id ASC LIMIT 1")
    suspend fun findTypeIdByName(name: String): Long?

    @Query("SELECT * FROM material_subtype ORDER BY sortOrder ASC, id ASC")
    fun observeSubtypes(): Flow<List<MaterialSubtypeEntity>>

    @Query("SELECT * FROM material_subtype ORDER BY sortOrder ASC, id ASC")
    suspend fun getSubtypes(): List<MaterialSubtypeEntity>

    @Insert
    suspend fun insertSubtype(subtype: MaterialSubtypeEntity): Long

    @Query("UPDATE material_subtype SET name = :name WHERE id = :id")
    suspend fun updateSubtypeName(id: Long, name: String)

    @Query("DELETE FROM material_subtype WHERE id = :id")
    suspend fun deleteSubtype(id: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM material_subtype WHERE LOWER(name) = LOWER(:name))")
    suspend fun subtypeExists(name: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM material_subtype WHERE LOWER(name) = LOWER(:name) AND id <> :id)")
    suspend fun subtypeExistsExcept(name: String, id: Long): Boolean

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM material_subtype")
    suspend fun nextSubtypeSortOrder(): Int

    @Query("SELECT id FROM material_subtype WHERE name = :name COLLATE NOCASE ORDER BY id ASC LIMIT 1")
    suspend fun findSubtypeIdByName(name: String): Long?

    @Query("SELECT * FROM color_label ORDER BY sortOrder ASC, id ASC")
    fun observeColors(): Flow<List<ColorLabelEntity>>

    @Query("SELECT * FROM color_label ORDER BY sortOrder ASC, id ASC")
    suspend fun getColors(): List<ColorLabelEntity>

    @Insert
    suspend fun insertColor(color: ColorLabelEntity): Long

    @Query("UPDATE color_label SET name = :name, hex = :hex, code = :code WHERE id = :id")
    suspend fun updateColor(id: Long, name: String, hex: String, code: String)

    @Query("DELETE FROM color_label WHERE id = :id")
    suspend fun deleteColor(id: Long)

    @Query("SELECT EXISTS(SELECT 1 FROM color_label WHERE LOWER(name) = LOWER(:name))")
    suspend fun colorExists(name: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM color_label WHERE LOWER(name) = LOWER(:name) AND id <> :id)")
    suspend fun colorExistsExcept(name: String, id: Long): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM color_label WHERE LOWER(code) = LOWER(:code))")
    suspend fun colorCodeExists(code: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM color_label WHERE LOWER(code) = LOWER(:code) AND id <> :id)")
    suspend fun colorCodeExistsExcept(code: String, id: Long): Boolean

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM color_label")
    suspend fun nextColorSortOrder(): Int

    @Query("SELECT * FROM weight_preset ORDER BY sortOrder ASC, id ASC")
    fun observeWeights(): Flow<List<WeightPresetEntity>>

    @Query("SELECT * FROM weight_preset ORDER BY sortOrder ASC, id ASC")
    suspend fun getWeights(): List<WeightPresetEntity>

}
