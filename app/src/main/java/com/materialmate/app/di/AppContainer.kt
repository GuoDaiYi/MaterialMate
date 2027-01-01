package com.materialmate.app.di

import android.content.Context
import com.materialmate.app.data.ai.AiAgentEngine
import com.materialmate.app.data.ai.AiClient
import com.materialmate.app.data.ai.AiConfigRepository
import com.materialmate.app.data.ai.AiSecretStore
import com.materialmate.app.data.ai.AiWarehouseToolbox
import com.materialmate.app.data.ai.AndroidKeystoreSecretCipher
import com.materialmate.app.data.ai.OpenAiCompatibleClient
import com.materialmate.app.data.backup.BackupManager
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.repository.ConsumeQueryRepository
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.InboundQueryRepository
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.data.repository.StatsRepository
import com.materialmate.app.data.scale.AndroidBleScaleClient
import com.materialmate.app.data.scale.ScaleClient
import com.materialmate.app.data.scale.ScalePreferencesRepository
import com.materialmate.app.data.settings.SettingsRepository
import com.materialmate.app.data.update.AndroidAppVersionProvider
import com.materialmate.app.data.update.AndroidUpdateInstaller
import com.materialmate.app.data.update.AndroidUpdateNetworkChecker
import com.materialmate.app.data.update.AndroidUpdateVerifier
import com.materialmate.app.data.update.GitHubUpdateSource
import com.materialmate.app.data.update.HttpUpdateDownloader
import com.materialmate.app.data.update.UpdateManager
import java.io.File

class AppContainer(context: Context) {

    /** Application context kept for components that outlive an Activity (e.g. backup files). */
    private val applicationContext: Context = context.applicationContext

    private val database: AppDatabase = AppDatabase.build(context)

    val settingsRepository: SettingsRepository = SettingsRepository(context)

    val spoolRepository = SpoolRepository(database)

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

    /** Persistent pairing metadata and per-spool-type tare weights (DataStore, outside Room). */
    val scalePreferencesRepository: ScalePreferencesRepository = ScalePreferencesRepository(applicationContext)

    /** Shared BLE GATT client & Demo Simulator for the MaterialMate Smart Filament Scale. */
    val scaleClient: ScaleClient = AndroidBleScaleClient(applicationContext)

    /**
     * Encrypted API key store in app-private storage (AndroidKeyStore AES-256-GCM).
     * Never persisted in Room DB, `.mmbak` backups, or cloud backups.
     */
    val aiSecretStore: AiSecretStore = AiSecretStore(
        secretFile = File(applicationContext.filesDir, "ai_secret.bin"),
        cipher = AndroidKeystoreSecretCipher()
    )

    val aiConfigRepository: AiConfigRepository = AiConfigRepository(
        context = applicationContext,
        secretStore = aiSecretStore
    )

    val aiClient: AiClient = OpenAiCompatibleClient()

    val aiWarehouseToolbox: AiWarehouseToolbox = AiWarehouseToolbox(
        database = database,
        inventoryRepository = inventoryRepository,
        spoolRepository = spoolRepository,
        dictionaryRepository = dictionaryRepository,
        statsRepository = statsRepository,
        consumeQueryRepository = consumeQueryRepository
    )

    val aiAgentEngine: AiAgentEngine = AiAgentEngine(
        aiClient = aiClient,
        toolbox = aiWarehouseToolbox
    )

    /**
     * GitHub Releases updater. Kept on the application container so automatic
     * checks/downloads continue across tab switches and are cancelled when the
     * user turns the opt-in switch off.
     */
    val updateManager: UpdateManager = UpdateManager(
        source = GitHubUpdateSource(),
        downloader = HttpUpdateDownloader(),
        verifier = AndroidUpdateVerifier(applicationContext),
        installer = AndroidUpdateInstaller(applicationContext),
        preferences = settingsRepository,
        appVersionProvider = AndroidAppVersionProvider(applicationContext),
        updateDirectory = File(applicationContext.cacheDir, "updates"),
        networkChecker = AndroidUpdateNetworkChecker(applicationContext)
    )
}
