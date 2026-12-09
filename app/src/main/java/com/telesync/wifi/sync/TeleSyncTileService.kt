package com.telesync.wifi.sync

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.telesync.wifi.TeleSyncApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Android Quick Settings Tile ("TeleSync · ACITY · 68%") shown in the Android 14 / XOS 14 shade.
 * Tapping toggles immediate sync on/off when on the configured school Wi-Fi.
 */
class TeleSyncTileService : TileService() {

    private var tileScope: CoroutineScope? = null

    override fun onStartListening() {
        super.onStartListening()
        tileScope?.cancel()
        tileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scope ->
            scope.launch { refreshTile() }
        }
    }

    override fun onStopListening() {
        super.onStopListening()
        tileScope?.cancel()
        tileScope = null
    }

    override fun onClick() {
        super.onClick()
        val app = applicationContext as? TeleSyncApp ?: return
        val live = SyncStateHolder.state.value
        if (live.isActive) {
            SyncWorkScheduler.stopImmediateSync(app)
            updateTileDisplay(active = false, subtitle = "Stopping…")
            return
        }
        val scope = tileScope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            val settings = app.settingsRepository.getSettings()
            val wifi = app.wifiMonitor.refresh()
            val matched = wifi.matchedTrustedSsid(settings.allTrustedSsids)
            if (settings.isFullyConfigured && matched != null) {
                SyncStateHolder.clearError()
                SyncWorkScheduler.enqueueImmediateSync(app, bypassAutoToggle = true, replaceExisting = true)
                updateTileDisplay(active = true, subtitle = "$matched · Starting")
            } else {
                refreshTile()
            }
        }
    }

    private suspend fun refreshTile() {
        val app = applicationContext as? TeleSyncApp ?: return
        val settings = app.settingsRepository.getSettings()
        val wifi = app.wifiMonitor.readCurrentWifiState()
        val live = SyncStateHolder.state.value
        val matched = wifi.matchedTrustedSsid(settings.allTrustedSsids)
        val target = matched ?: settings.primarySsidLabel
        val onTarget = matched != null

        when {
            live.isActive && live.currentTotalBytes > 0L -> {
                val pct = ((live.currentUploadedBytes * 100L) / live.currentTotalBytes).toInt().coerceIn(0, 100)
                updateTileDisplay(active = true, subtitle = "$target · $pct%")
            }
            live.isActive -> {
                updateTileDisplay(active = true, subtitle = "$target · Syncing")
            }
            onTarget && settings.isFullyConfigured -> {
                updateTileDisplay(active = true, subtitle = "$target · Ready")
            }
            else -> {
                updateTileDisplay(active = false, subtitle = "Waiting · $target")
            }
        }
    }

    private fun updateTileDisplay(active: Boolean, subtitle: String) {
        val tile = qsTile ?: return
        tile.label = "Tele Cloud"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = subtitle
        }
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    companion object {
        fun requestRefresh(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, TeleSyncTileService::class.java)
                )
            }
        }
    }
}
