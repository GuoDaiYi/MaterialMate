package com.materialmate.app.data.local

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * SQLite-enforced append-only guarantee for the schema v16 `stock_event` table.
 *
 * `RevisionSchema.ensure` (called from `AppDatabase`'s onCreate / onOpen, and
 * itself invoking [ensure]) installs two BEFORE triggers:
 * - `trg_stock_event_no_update` aborts any UPDATE,
 * - `trg_stock_event_no_delete` aborts any DELETE,
 * both via `RAISE(ABORT, ...)`. INSERT stays allowed and is the only mutation.
 * Because these are real triggers, they also apply to raw SQL / adb / a future
 * buggy DAO, not just to Room's generated code.
 *
 * The guards are intentionally idempotent (`IF NOT EXISTS`) so onOpen can
 * repair a database that somehow lost them. The ONLY supported way to clear
 * the ledger is `LogicalBackup.restore`, which runs inside one transaction:
 * [dropGuards] → delete old rows → insert the backup rows (explicit ids kept)
 * → [ensure]. SQLite DDL is transactional, so a failure anywhere rolls back
 * the drops, the deletes, the inserts and the recreations together, leaving
 * both the previous ledger and the original guards in place.
 */
internal object StockEventSchema {

    const val NO_UPDATE_TRIGGER = "trg_stock_event_no_update"
    const val NO_DELETE_TRIGGER = "trg_stock_event_no_delete"

    /** The two append-only guards, in creation order. */
    val GUARD_TRIGGERS: List<String> = listOf(NO_UPDATE_TRIGGER, NO_DELETE_TRIGGER)

    /** Installs both guards if missing. Safe to call on every open and after restore. */
    fun ensure(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS `$NO_UPDATE_TRIGGER` BEFORE UPDATE ON `stock_event` " +
                "BEGIN SELECT RAISE(ABORT, 'stock_event is append-only: UPDATE is forbidden'); END"
        )
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS `$NO_DELETE_TRIGGER` BEFORE DELETE ON `stock_event` " +
                "BEGIN SELECT RAISE(ABORT, 'stock_event is append-only: DELETE is forbidden'); END"
        )
    }

    /**
     * Drops both guards. ONLY for `LogicalBackup.restore` inside its restore
     * transaction immediately before clearing the old ledger; callers must call
     * [ensure] again before committing.
     */
    fun dropGuards(db: SupportSQLiteDatabase) {
        for (trigger in GUARD_TRIGGERS) db.execSQL("DROP TRIGGER IF EXISTS `$trigger`")
    }
}
