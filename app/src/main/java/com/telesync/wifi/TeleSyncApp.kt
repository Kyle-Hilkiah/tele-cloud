package com.telesync.wifi

import android.app.Application
import com.telesync.wifi.data.db.AppDatabase
import com.telesync.wifi.data.prefs.AppSettingsRepository
import com.telesync.wifi.scanner.FolderScanner
import com.telesync.wifi.sync.SyncWorkScheduler
import com.telesync.wifi.telegram.TelegramClientManager
import com.telesync.wifi.wifi.WifiMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TeleSyncApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: AppDatabase
        private set
    lateinit var settingsRepository: AppSettingsRepository
        private set
    lateinit var wifiMonitor: WifiMonitor
        private set
    lateinit var folderScanner: FolderScanner
        private set
    lateinit var telegramClientManager: TelegramClientManager
        private set

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getInstance(this)
        settingsRepository = AppSettingsRepository(this)
        folderScanner = FolderScanner(
            context = this,
            uploadItemDao = database.uploadItemDao(),
            watchedFolderDao = database.watchedFolderDao()
        )
        telegramClientManager = TelegramClientManager(
            context = this,
            settingsRepository = settingsRepository
        )

        wifiMonitor = WifiMonitor(this) { wifiState ->
            appScope.launch {
                // Immediately inform TDLib of Wi-Fi changes so stale TCP sockets reset cleanly
                telegramClientManager.notifyNetworkChanged(wifiState.isConnectedToWifi)
                val settings = settingsRepository.getSettings()
                if (settings.autoSyncEnabled &&
                    settings.isFullyConfigured &&
                    wifiState.matchesAnyTrustedSsid(settings.allTrustedSsids)
                ) {
                    SyncWorkScheduler.enqueueImmediateSync(this@TeleSyncApp)
                }
            }
        }
        wifiMonitor.startMonitoring()

        appScope.launch {
            telegramClientManager.cleanupOrphanedStagingFiles()
            val settings = settingsRepository.getSettings()
            if (settings.hasTelegramApiCredentials) {
                telegramClientManager.ensureStarted()
            }
            if (settings.autoSyncEnabled && settings.isFullyConfigured) {
                SyncWorkScheduler.schedulePeriodicSync(this@TeleSyncApp, settings.syncIntervalMinutes)
            }
        }
    }
}
