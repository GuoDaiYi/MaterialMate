package com.materialmate.app.domain

/**
 * 单卷耗材的状态。
 *
 * [storageValue] 为写入数据库的稳定值，[label] 为界面展示文案。
 */
enum class MaterialStatus(
    val storageValue: String,
    val label: String,
    val description: String
) {
    UNOPENED("UNOPENED", "未拆封", "整卷未拆封，剩余为整卷重量"),
    IN_USE("IN_USE", "已使用", "已拆封使用，剩余不足整卷"),
    USED_UP("USED_UP", "已用尽", "剩余 0 g，已用完"),
    DISCARDED("DISCARDED", "已废弃", "不再使用，需要填写废弃理由"),
    LOOSE("LOOSE", "散盘", "耗材处于散盘状态，未绑定料盘");

    companion object {
        // v1.12 及更早版本用 IN_STOCK 表示「已入库」，统一按已使用处理（库内迁移会按克数细分）
        private const val LEGACY_IN_STOCK = "IN_STOCK"

        fun fromStorage(value: String): MaterialStatus = when (value) {
            UNOPENED.storageValue -> UNOPENED
            IN_USE.storageValue -> IN_USE
            USED_UP.storageValue -> USED_UP
            DISCARDED.storageValue -> DISCARDED
            LOOSE.storageValue -> LOOSE
            LEGACY_IN_STOCK -> IN_USE
            else -> IN_USE
        }
    }
}
