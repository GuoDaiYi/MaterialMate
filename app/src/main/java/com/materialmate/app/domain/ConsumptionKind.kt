package com.materialmate.app.domain

/**
 * 库存变更流水的事件类型。
 *
 * 只有 [CONSUME] 与「手动调低的 ADJUST」计入消耗；[DISCARD] 计入损耗，
 * [REMOVE] 表示删除耗材时库存直接减少，不参与消耗统计。
 */
enum class ConsumptionKind(val storageValue: String) {
    CONSUME("CONSUME"),
    ADJUST("ADJUST"),
    DISCARD("DISCARD"),
    REMOVE("REMOVE"),
    RESTORE("RESTORE");

    companion object {
        fun fromStorage(value: String): ConsumptionKind =
            entries.firstOrNull { it.storageValue == value } ?: ADJUST
    }
}
