package com.materialmate.app.di

import android.content.Context
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.data.settings.SettingsRepository

class AppContainer(context: Context) {

    private val database: AppDatabase = AppDatabase.build(context)

    val settingsRepository: SettingsRepository = SettingsRepository(context)

    val spoolRepository = SpoolRepository(database)

    val inventoryRepository: InventoryRepository =
        InventoryRepository(database.inventoryDao(), database, spoolRepository)

    val dictionaryRepository: DictionaryRepository =
        DictionaryRepository(
            database.dictionaryDao(),
            database.inventoryDao(),
            database.spoolDao(),
            database
        )
}
