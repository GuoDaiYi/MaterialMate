package com.materialmate.app.di

import android.content.Context
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.repository.ConsumptionRepository
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.data.settings.SettingsRepository

class AppContainer(context: Context) {

    private val database: AppDatabase = AppDatabase.build(context)

    val settingsRepository: SettingsRepository = SettingsRepository(context)

    val spoolRepository = SpoolRepository(database)

    val consumptionRepository = ConsumptionRepository(database.consumptionLogDao())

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
}
