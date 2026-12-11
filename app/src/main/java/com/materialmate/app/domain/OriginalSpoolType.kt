package com.materialmate.app.domain

import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.SpoolTypeEntity

/**
 * 品牌与「原厂料盘种类」的对应关系。
 *
 * 料盘种类表没有单独的品牌外键，沿用现有命名约定识别：
 * 1. 料盘种类代号与品牌字母标识相同（如拓竹 BAM ↔ 拓竹原厂 BAM）；
 * 2. 忽略空格与大小写后，名称为「品牌名 + 原厂」（如 GEEK ↔ GEEK 原厂）。
 */
object OriginalSpoolType {

    private const val SUFFIX = "原厂"
    private const val MAX_NAME_LENGTH = 30

    fun defaultName(brandName: String): String {
        val prefix = brandName.trim().take(MAX_NAME_LENGTH - SUFFIX.length)
        return prefix + SUFFIX
    }

    fun find(brand: BrandEntity, types: List<SpoolTypeEntity>): SpoolTypeEntity? {
        val brandCode = brand.code.trim()
        if (brandCode.isNotEmpty()) {
            types.firstOrNull { it.code.equals(brandCode, ignoreCase = true) }?.let { return it }
        }
        val expectedName = compact(defaultName(brand.name))
        return types.firstOrNull { compact(it.name) == expectedName }
    }

    private fun compact(value: String): String =
        value.filterNot { it.isWhitespace() }.lowercase()
}
