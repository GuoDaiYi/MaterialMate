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
    IN_STOCK("IN_STOCK", "已入库", "正常在库，可继续使用"),
    USED_UP("USED_UP", "已用尽", "剩余 0 g，已用完"),
    DISCARDED("DISCARDED", "已废弃", "不再使用，需要填写废弃理由");

    companion object {
        fun fromStorage(value: String): MaterialStatus =
            entries.firstOrNull { it.storageValue == value } ?: IN_STOCK
    }
}
