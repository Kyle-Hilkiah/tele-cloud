package com.telesync.wifi.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.telesync.wifi.MainActivity
import com.telesync.wifi.R
import com.telesync.wifi.TeleSyncApp
import com.telesync.wifi.telegram.FileUploadResult
import com.telesync.wifi.telegram.TelegramAuthState
import com.telesync.wifi.ui.formatBytes
import com.telesync.wifi.ui.formatSpeed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class SyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val CHANNEL_ID = "telesync_upload_channel"
        const val NOTIFICATION_ID = 4201
        const val KEY_BYPASS_AUTO_TOGGLE = "bypass_auto_toggle"
        const val KEY_ALLOW_ANY_WIFI_SESSION = "allow_any_wifi_session"
        private const val MAX_CONSECUTIVE_FILE_FAILURES = 3
        private const val MAX_AUTO_RETRIES_PER_FILE = 3
    }

    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override suspend fun doWork(): Result {
        val app = applicationContext as TeleSyncApp
        val settings = app.settingsRepository.getSettings()
        val bypassAutoToggle = inputData.getBoolean(KEY_BYPASS_AUTO_TOGGLE, false)
        val allowAnyWifiSession = inputData.getBoolean(KEY_ALLOW_ANY_WIFI_SESSION, false)

        val isConfiguredForRun = if (allowAnyWifiSession) {
            settings.hasTelegramApiCredentials && settings.targetChannelId != 0L
        } else {
            settings.isFullyConfigured
        }
        if (!isConfiguredForRun) {
            SyncStateHolder.update {
                it.copy(
                    phase = SyncPhase.STOPPED_WITH_ERROR,
                    statusDetail = "Setup incomplete",
                    lastError = "Complete Setup first (Telegram login, target channel, and trusted Wi-Fi)."
                )
            }
            return Result.success()
        }
        if (!bypassAutoToggle && !settings.autoSyncEnabled) {
            return Result.success()
        }

        var liveTrustedSsids = settings.allTrustedSsids
        var liveSendAsDocument = settings.sendAsOriginalDocument

        fun isWifiAllowedNow(state: com.telesync.wifi.wifi.WifiState): Boolean {
            if (!state.isConnectedToWifi) return false
            return allowAnyWifiSession || state.matchesAnyTrustedSsid(liveTrustedSsids)
        }

        // Strict Wi-Fi-only guard (never uses mobile data, even in manual session override)
        val wifiState = app.wifiMonitor.refresh()
        if (!isWifiAllowedNow(wifiState)) {
            SyncStateHolder.update {
                it.copy(
                    phase = SyncPhase.PAUSED_WRONG_WIFI,
                    statusDetail = "Waiting for ${settings.primarySsidLabel}",
                    currentFileName = null
                )
            }
            return Result.success()
        }
        val activeTrustedSsid = wifiState.matchedTrustedSsid(liveTrustedSsids)
            ?: wifiState.currentSsid
            ?: "Current Wi-Fi"

        ensureNotificationChannel()
        val dao = app.database.uploadItemDao()

        return coroutineScope {
            // Keep trusted Wi-Fi list & format preference live so removing a Wi-Fi stops sync immediately
            val settingsWatcher = launch {
                app.settingsRepository.settingsFlow.collect { latest ->
                    liveTrustedSsids = latest.allTrustedSsids
                    liveSendAsDocument = latest.sendAsOriginalDocument
                }
            }

            try {
            // 1. Connect to Telegram & refresh TDLib Wi-Fi socket
            SyncStateHolder.update {
                it.copy(
                    phase = SyncPhase.CONNECTING_TELEGRAM,
                    statusDetail = "Connecting to Telegram...",
                    lastError = null
                )
            }
            setForeground(createForegroundInfo("Connecting to Telegram...", 0, 0))

            app.telegramClientManager.ensureStarted()
            app.telegramClientManager.notifyNetworkChanged(true)
            val ready = withTimeoutOrNull(20_000L) {
                while (app.telegramClientManager.authState.value != TelegramAuthState.Ready) {
                    delay(350L)
                }
                true
            } ?: false

            if (!ready) {
                val msg = "Could not connect to Telegram. Check internet access on $activeTrustedSsid or sign in again in Setup."
                reportFatalStop(msg)
                return@coroutineScope Result.success()
            }

            // 2. Verify target channel BEFORE touching any file in the queue
            SyncStateHolder.update {
                it.copy(
                    phase = SyncPhase.VERIFYING_CHANNEL,
                    statusDetail = "Verifying channel ${settings.targetChannelTitle}..."
                )
            }
            setForeground(createForegroundInfo("Verifying target channel...", 0, 0))

            val verifyResult = app.telegramClientManager.verifyTargetChannel(settings.targetChannelId)
            val verifiedTitle = verifyResult.getOrElse { err ->
                reportFatalStop(err.message ?: "Target channel verification failed.")
                return@coroutineScope Result.success()
            }
            if (verifiedTitle != settings.targetChannelTitle) {
                app.settingsRepository.saveTargetChannel(settings.targetChannelId, verifiedTitle)
            }

            // 3. Fast folder scan (skip redundant rescan if queue already has items & folders scanned < 5m ago)
            dao.resetStuckUploads()
            dao.requeueRetryableFailed(MAX_AUTO_RETRIES_PER_FILE)
            val alreadyQueued = dao.getPendingIds()
            val staleWindowMs = if (alreadyQueued.isNotEmpty()) 5 * 60 * 1000L else 0L

            SyncStateHolder.update {
                it.copy(
                    phase = SyncPhase.SCANNING_FOLDERS,
                    verifiedChannelTitle = verifiedTitle,
                    statusDetail = "Checking watched folders..."
                )
            }
            setForeground(createForegroundInfo("Checking watched folders...", 0, 0))

            val minLastModified = if (settings.onlyBackupNewFiles) settings.backupSinceTimestamp else 0L
            app.folderScanner.scanAllWatchedFolders(
                minLastModified = minLastModified,
                skipIfScannedWithinMs = staleWindowMs
            ) { folderName, found ->
                SyncStateHolder.update {
                    it.copy(statusDetail = "Checking $folderName ($found new)...")
                }
            }

            // 4. Fetch pending IDs (newest first, manual picks first)
            val pendingIds = dao.getPendingIds()
            if (pendingIds.isEmpty()) {
                SyncStateHolder.update {
                    it.copy(
                        phase = SyncPhase.IDLE,
                        verifiedChannelTitle = verifiedTitle,
                        statusDetail = "All caught up on $verifiedTitle",
                        currentFileName = null,
                        sessionUploadedCount = 0,
                        sessionTotalCount = 0,
                        lastError = null
                    )
                }
                return@coroutineScope Result.success()
            }

            var uploadedCount = 0
            var uploadedSessionBytes = 0L
            var consecutiveFileErrors = 0
            val totalInSession = pendingIds.size

            SyncStateHolder.update {
                it.copy(
                    phase = SyncPhase.UPLOADING,
                    verifiedChannelTitle = verifiedTitle,
                    sessionUploadedCount = 0,
                    sessionTotalCount = totalInSession,
                    currentSpeedBytesPerSec = 0L,
                    rateLimitSecondsRemaining = 0,
                    rateLimitTotalSeconds = 0,
                    statusDetail = "Uploading to $verifiedTitle"
                )
            }
            TeleSyncTileService.requestRefresh(applicationContext)

            for (itemId in pendingIds) {
                if (isStopped) break

                // Re-verify Wi-Fi before each file
                if (!isWifiAllowedNow(app.wifiMonitor.readCurrentWifiState())) {
                    SyncStateHolder.update {
                        it.copy(
                            phase = SyncPhase.PAUSED_WRONG_WIFI,
                            statusDetail = "Paused — left $activeTrustedSsid",
                            currentFileName = null
                        )
                    }
                    break
                }

                val item = dao.getById(itemId) ?: continue
                if (item.status.name != "QUEUED" && item.status.name != "PAUSED_WRONG_WIFI") {
                    continue
                }

                // Upload with clean FloodWait & stalled-socket reconnect retry handling
                var keepTryingItem = true
                var stallRetriesForItem = 0
                while (keepTryingItem && !isStopped) {
                    keepTryingItem = false
                    dao.markUploading(item.id)

                    SyncStateHolder.update {
                        it.copy(
                            phase = SyncPhase.UPLOADING,
                            currentFileName = item.displayName,
                            currentUploadedBytes = 0L,
                            currentTotalBytes = item.sizeBytes,
                            sessionUploadedCount = uploadedCount,
                            sessionTotalCount = totalInSession,
                            statusDetail = "Uploading to $verifiedTitle (${uploadedCount + 1}/$totalInSession)"
                        )
                    }
                    setForeground(
                        createForegroundInfo(
                            title = "→ $verifiedTitle (${uploadedCount + 1}/$totalInSession): ${item.displayName}",
                            progress = 0,
                            max = 100
                        )
                    )

                    var lastNotifiedPct = -1
                    var lastDbProgressMs = 0L
                    var lastSpeedSampleMs = System.currentTimeMillis()
                    var lastSpeedSampleBytes = 0L
                    var smoothedSpeedBps = 0L

                    val result = app.telegramClientManager.uploadFile(
                        chatId = settings.targetChannelId,
                        sourceUri = Uri.parse(item.uriString),
                        fileName = item.displayName,
                        mimeType = item.mimeType,
                        sendAsOriginalDocument = liveSendAsDocument,
                        shouldContinue = {
                            !isStopped && isWifiAllowedNow(app.wifiMonitor.readCurrentWifiState())
                        },
                        onProgress = { uploadedBytes, totalBytes ->
                            val now = System.currentTimeMillis()
                            val elapsedMs = now - lastSpeedSampleMs
                            if (elapsedMs >= 500L && uploadedBytes >= lastSpeedSampleBytes) {
                                val deltaBytes = uploadedBytes - lastSpeedSampleBytes
                                val instantBps = (deltaBytes * 1000L) / elapsedMs.coerceAtLeast(1L)
                                smoothedSpeedBps = if (smoothedSpeedBps == 0L) {
                                    instantBps
                                } else {
                                    ((smoothedSpeedBps * 7L) + (instantBps * 3L)) / 10L
                                }
                                lastSpeedSampleMs = now
                                lastSpeedSampleBytes = uploadedBytes
                            }
                            val resolvedTotal = totalBytes.coerceAtLeast(item.sizeBytes)
                            if (now - lastDbProgressMs >= 400L || uploadedBytes >= resolvedTotal) {
                                lastDbProgressMs = now
                                dao.updateUploadedBytes(item.id, uploadedBytes)
                                SyncStateHolder.update {
                                    it.copy(
                                        currentUploadedBytes = uploadedBytes,
                                        currentTotalBytes = resolvedTotal,
                                        currentSpeedBytesPerSec = smoothedSpeedBps
                                    )
                                }
                            }
                            val pct = if (resolvedTotal > 0L) ((uploadedBytes * 100) / resolvedTotal).toInt().coerceIn(0, 100) else 0
                            if (pct != lastNotifiedPct && (pct == 100 || pct - lastNotifiedPct >= 4)) {
                                lastNotifiedPct = pct
                                val speedSuffix = if (smoothedSpeedBps > 0L) " · ${formatSpeed(smoothedSpeedBps)}" else ""
                                setForeground(
                                    createForegroundInfo(
                                        title = "Backing up to $verifiedTitle (${uploadedCount + 1} of $totalInSession)",
                                        detail = "${item.displayName} · ${formatBytes(uploadedBytes)} / ${formatBytes(resolvedTotal)}$speedSuffix",
                                        progress = pct,
                                        max = 100
                                    )
                                )
                                TeleSyncTileService.requestRefresh(applicationContext)
                            }
                        }
                    )

                    when (result) {
                        is FileUploadResult.Success -> {
                            dao.markCompleted(item.id, result.messageId)
                            uploadedCount++
                            uploadedSessionBytes += item.sizeBytes
                            consecutiveFileErrors = 0
                            SyncStateHolder.update {
                                it.copy(
                                    sessionUploadedCount = uploadedCount,
                                    currentUploadedBytes = item.sizeBytes,
                                    lastSyncedTimestamp = System.currentTimeMillis(),
                                    lastSyncedSsid = activeTrustedSsid
                                )
                            }
                        }

                        is FileUploadResult.PausedWrongWifi -> {
                            dao.markPaused(item.id, "Paused: left $activeTrustedSsid")
                            SyncStateHolder.update {
                                it.copy(
                                    phase = SyncPhase.PAUSED_WRONG_WIFI,
                                    statusDetail = "Paused — left $activeTrustedSsid",
                                    currentFileName = null,
                                    currentSpeedBytesPerSec = 0L
                                )
                            }
                            TeleSyncTileService.requestRefresh(applicationContext)
                            return@coroutineScope Result.success()
                        }

                        is FileUploadResult.NetworkStalled -> {
                            dao.markQueued(item.id, "Reconnecting Telegram socket...")
                            if (stallRetriesForItem < 1 && isWifiAllowedNow(app.wifiMonitor.readCurrentWifiState())) {
                                stallRetriesForItem++
                                SyncStateHolder.update {
                                    it.copy(
                                        phase = SyncPhase.CONNECTING_TELEGRAM,
                                        statusDetail = "Reconnecting Telegram on $activeTrustedSsid...",
                                        currentSpeedBytesPerSec = 0L
                                    )
                                }
                                // Force TDLib to drop the stale TCP socket and open a fresh Wi-Fi socket
                                app.telegramClientManager.notifyNetworkChanged(false)
                                delay(1000L)
                                app.telegramClientManager.notifyNetworkChanged(true)
                                delay(1500L)
                                keepTryingItem = true
                            } else {
                                reportFatalStop(result.reason)
                                return@coroutineScope Result.success()
                            }
                        }

                        is FileUploadResult.RateLimited -> {
                            dao.markQueued(item.id, "Telegram rate limit — waiting ${result.retryAfterSeconds}s")
                            val waitSec = result.retryAfterSeconds + 1
                            for (remaining in waitSec downTo 1) {
                                if (isStopped || !isWifiAllowedNow(app.wifiMonitor.readCurrentWifiState())) {
                                    return@coroutineScope Result.success()
                                }
                                SyncStateHolder.update {
                                    it.copy(
                                        phase = SyncPhase.RATE_LIMITED,
                                        currentSpeedBytesPerSec = 0L,
                                        rateLimitSecondsRemaining = remaining,
                                        rateLimitTotalSeconds = waitSec,
                                        statusDetail = "Telegram rate limit (FLOOD_WAIT) — resuming in ${remaining}s"
                                    )
                                }
                                if (remaining == waitSec || remaining % 5 == 0) {
                                    setForeground(
                                        createForegroundInfo(
                                            title = "Telegram rate limit (FLOOD_WAIT)",
                                            detail = "Auto-resuming in ${remaining}s on $activeTrustedSsid",
                                            progress = waitSec - remaining,
                                            max = waitSec
                                        )
                                    )
                                }
                                delay(1000L)
                            }
                            SyncStateHolder.update {
                                it.copy(rateLimitSecondsRemaining = 0, rateLimitTotalSeconds = 0)
                            }
                            keepTryingItem = true
                        }

                        is FileUploadResult.FatalError -> {
                            // Put this file back as QUEUED and STOP the entire batch immediately
                            dao.markQueued(item.id, result.reason)
                            reportFatalStop(result.reason)
                            return@coroutineScope Result.success()
                        }

                        is FileUploadResult.FileFailure -> {
                            dao.markFailed(item.id, result.reason)
                            consecutiveFileErrors++
                            if (consecutiveFileErrors >= MAX_CONSECUTIVE_FILE_FAILURES) {
                                reportFatalStop(
                                    "Stopped after $MAX_CONSECUTIVE_FILE_FAILURES consecutive failures. Last error: ${result.reason}"
                                )
                                return@coroutineScope Result.success()
                            }
                        }
                    }
                }
            }

            if (uploadedCount > 0) {
                showCompletionNotification(uploadedCount, uploadedSessionBytes, activeTrustedSsid, verifiedTitle)
            }

            SyncStateHolder.update {
                it.copy(
                    phase = SyncPhase.IDLE,
                    verifiedChannelTitle = verifiedTitle,
                    statusDetail = if (uploadedCount > 0) "Uploaded $uploadedCount file(s) to $verifiedTitle" else "Ready",
                    currentFileName = null,
                    currentUploadedBytes = 0L,
                    currentTotalBytes = 0L,
                    currentSpeedBytesPerSec = 0L,
                    rateLimitSecondsRemaining = 0,
                    rateLimitTotalSeconds = 0,
                    lastSyncedTimestamp = if (uploadedCount > 0) System.currentTimeMillis() else it.lastSyncedTimestamp,
                    lastSyncedSsid = if (uploadedCount > 0) activeTrustedSsid else it.lastSyncedSsid
                )
            }
            TeleSyncTileService.requestRefresh(applicationContext)
            Result.success()
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                dao.resetStuckUploads()
                SyncStateHolder.update {
                    it.copy(
                        phase = SyncPhase.IDLE,
                        statusDetail = "Sync stopped",
                        currentFileName = null,
                        currentUploadedBytes = 0L,
                        currentTotalBytes = 0L,
                        currentSpeedBytesPerSec = 0L,
                        rateLimitSecondsRemaining = 0,
                        rateLimitTotalSeconds = 0
                    )
                }
                TeleSyncTileService.requestRefresh(applicationContext)
            }
            throw ce
        } finally {
            settingsWatcher.cancel()
        }
        }
    }

    private fun reportFatalStop(reason: String) {
        SyncStateHolder.update {
            it.copy(
                phase = SyncPhase.STOPPED_WITH_ERROR,
                statusDetail = "Sync stopped — action needed",
                currentFileName = null,
                currentUploadedBytes = 0L,
                currentTotalBytes = 0L,
                lastError = reason
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_telesync)
            .setContentTitle("Tele Cloud paused")
            .setContentText(reason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            .setAutoCancel(true)
            .build()
        notificationManager.notify(NOTIFICATION_ID + 2, notification)
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Telegram Wi-Fi Uploads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows real-time upload progress on your school Wi-Fi"
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun createForegroundInfo(
        title: String,
        progress: Int,
        max: Int,
        detail: String? = null
    ): ForegroundInfo {
        val openQueueIntent = PendingIntent.getActivity(
            applicationContext,
            101,
            Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_INITIAL_TAB, 1)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pauseIntent = PendingIntent.getBroadcast(
            applicationContext,
            102,
            Intent(applicationContext, SyncNotificationActionReceiver::class.java).apply {
                action = SyncNotificationActionReceiver.ACTION_PAUSE_SYNC
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentTitle = if (detail != null) title else "Tele Cloud"
        val contentText = detail ?: title

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_telesync)
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setContentIntent(openQueueIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(max, progress, max == 0)
            .addAction(0, "Pause sync", pauseIntent)
            .addAction(0, "Open queue", openQueueIntent)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun showCompletionNotification(
        count: Int,
        totalBytes: Long,
        ssid: String,
        channelTitle: String
    ) {
        val label = channelTitle.ifBlank { "Telegram channel" }
        val openHomeIntent = PendingIntent.getActivity(
            applicationContext,
            103,
            Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val sizePart = if (totalBytes > 0L) " (${formatBytes(totalBytes)})" else ""
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_telesync)
            .setContentTitle("Backup complete on ${ssid.ifBlank { "Wi-Fi" }}")
            .setContentText("$count file${if (count == 1) "" else "s"}$sizePart archived to Private Channel: $label.")
            .setContentIntent(openHomeIntent)
            .setSilent(true)
            .setAutoCancel(true)
            .build()
        notificationManager.notify(NOTIFICATION_ID + 1, notification)
    }
}
