package com.materialmate.app.domain

/**
 * Schema v16 append-only stock ledger (`stock_event`) event taxonomy.
 *
 * The ledger is the authoritative audit / quantity source for a roll; the
 * `inventory_item.remainingGrams` column is the synchronous projection that is
 * updated in the same Room transaction as the event that describes it.
 *
 * Quantities:
 * - `INBOUND`: opening balance of a roll, `deltaGrams = +unitWeightGrams`,
 *   `remainingAfter = unitWeightGrams`, `statusAfter = "UNOPENED"`.
 * - `MIGRATED_OPENING`: one-time opening balance written by the in-place
 *   v12/v13/v14/v15 → v16 schema migration for each roll that existed before
 *   the append-only ledger was introduced. `deltaGrams = remainingGrams`,
 *   `remainingAfter = remainingGrams`, `statusAfter` is the migrated status;
 *   later writes append normally (`INBOUND` remains the only event a fresh
 *   repository `addBatch` writes for a brand-new roll). Rolls that were
 *   already deleted before the migration have only historical consumption
 *   logs and deliberately receive no fabricated active opening event.
 * - `CONSUME`: a real consumption entry (`deltaGrams < 0`), written by
 *   `InventoryRepository.updateRoll(logKind = CONSUME)`.
 * - `ADJUST`: every other signed quantity change — manual adjustments, a
 *   correction of an already-registered consume (`adjustConsume`, carrying the
 *   adjusted log id in `referenceLogId`), an upward consume-shaped write, or a
 *   `RESTORE` / delete that also moves grams. Its delta is always the real
 *   projection change, never a virtual stat-only amount.
 * - `UNDO_CONSUME`: an undone or deleted consume; `deltaGrams = +restored grams`
 *   and `referenceLogId` is the deleted `consumption_log.id`. Written by both
 *   `undoConsume` (the snackbar's 「撤回」) and `deleteConsume` (deleting any
 *   consume row from the list); the latter's `detail` names the deleted
 *   record's grams. Deleting a record whose roll is already deleted / discarded
 *   / loose is record-only and appends no event.
 * - `DISCARD`: `updateStatus(..., DISCARDED)` / spool release to discarded.
 *   `inventory_item.remainingGrams` deliberately keeps its value when a roll
 *   is discarded (the row is still present), so this event has
 *   `deltaGrams = 0` and `statusAfter = "DISCARDED"`; the terminal `DELETE`
 *   event is the one that brings the roll's delta sum to zero.
 * - `RESTORE`: a roll leaves the discarded state. Its delta is the real
 *   remaining change of the target status (e.g. restoring to UNOPENED refills
 *   the projection to the roll weight; restoring to LOOSE keeps the grams and
 *   therefore records delta 0).
 * - `STATUS_CHANGE`: any other status transition (`IN_USE`, `USED_UP`,
 *   `UNOPENED`, `LOOSE`). `deltaGrams` is again the real projection change.
 * - `EDIT_SPEC`: `updateMaterial` (weight / price / colour / brand / type /
 *   note / date edits). Delta is the real remaining change (0 when the edit
 *   does not move grams, negative when lowering the roll weight clamps it).
 * - `DELETE`: terminal event of one deleted roll; `deltaGrams =
 *   -remainingBefore`, `remainingAfter = 0`, `statusAfter = "DELETED"`.
 *   Every roll, including a discarded or already-empty one, gets exactly one.
 * - `NOTE`: a zero-delta `updateRoll` audit row (note edit or a no-op write)
 *   that must not be mistaken for a quantity transaction.
 * - `SPOOL_BIND` / `SPOOL_UNBIND`: user-facing spool operations that touch the
 *   inventory row (bind, release, reactivate, spool deletion). Their delta is
 *   the real remaining change (0 unless the same operation also refills /
 *   empties the projection); the spool action itself is described in `detail`.
 *
 * Dictionary-driven snapshot backfills (`DictionaryRepository.rename*` /
 * colour write-back) and `markLoose` (always part of an `updateStatus` that
 * appends the status event) intentionally do not append events of their own.
 */
enum class StockEventType(val storageValue: String) {
    INBOUND("INBOUND"),
    MIGRATED_OPENING("MIGRATED_OPENING"),
    CONSUME("CONSUME"),
    ADJUST("ADJUST"),
    UNDO_CONSUME("UNDO_CONSUME"),
    DISCARD("DISCARD"),
    RESTORE("RESTORE"),
    STATUS_CHANGE("STATUS_CHANGE"),
    EDIT_SPEC("EDIT_SPEC"),
    DELETE("DELETE"),
    NOTE("NOTE"),
    SPOOL_BIND("SPOOL_BIND"),
    SPOOL_UNBIND("SPOOL_UNBIND");

    companion object {
        fun fromStorage(value: String): StockEventType? =
            entries.firstOrNull { it.storageValue == value }
    }
}

/**
 * `statusAfter` of the terminal `DELETE` event. [MaterialStatus] deliberately
 * has no DELETED member: a deleted roll no longer exists in `inventory_item`;
 * this value only lives in the append-only history.
 */
const val STOCK_EVENT_STATUS_DELETED: String = "DELETED"
