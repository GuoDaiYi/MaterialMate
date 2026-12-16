package com.materialmate.app.di

import android.content.Context
import com.materialmate.app.data.backup.BackupManager
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.repository.ConsumeQueryRepository
import com.materialmate.app.data.repository.ConsumptionRepository
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.InboundQueryRepository
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.data.repository.StatsRepository
import com.materialmate.app.data.settings.SettingsRepository

class AppContainer(context: Context) {

    /** Application context kept for components that outlive an Activity (e.g. backup files). */
    private val applicationContext: Context = context.applicationContext

    private val database: AppDatabase = AppDatabase.build(context)

    val settingsRepository: SettingsRepository = SettingsRepository(context)

    val spoolRepository = SpoolRepository(database)

    val consumptionRepository = ConsumptionRepository(database.consumptionLogDao())

    val statsRepository = StatsRepository(database.statsDao())

    /** Bounded SQL read model for the consume page (no full inventory/spool/log loads). */
    val consumeQueryRepository = ConsumeQueryRepository(database)

    /** Bounded SQL read model for the inbound page's available-spool picker. */
    val inboundQueryRepository = InboundQueryRepository(database)

    val inventoryRepository: InventoryRepository =
        InventoryRepository(
            inventoryDao = database.inventoryDao(),
            consumptionLogDao = database.consumptionLogDao(),
            database = database,
            spoolRepository = spoolRepository
        )

    val dictionaryRepository: DictionaryRepository =
        DictionaryRepository(
            database.dictionaryDao(),
            database.inventoryDao(),
            database.spoolDao(),
            database
        )

    /** Local password-encrypted backup/restore; owns no Activity/UI references. */
    val backupManager: BackupManager = BackupManager(applicationContext, database)
}
