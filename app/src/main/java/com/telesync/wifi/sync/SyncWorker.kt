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
import com.telesync.wifi.data.db.UploadSource
import com.telesync.wifi.telegram.FileUploadResult
import com.telesync.wifi.telegram.StageResult
import com.telesync.wifi.telegram.StagedUploadFile
import com.telesync.wifi.telegram.TelegramAuthState
import com.telesync.wifi.ui.formatBytes
import com.telesync.wifi.ui.formatSpeed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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
        private const val LARGE_FILE_THRESHOLD_BYTES = 25L * 1024L * 1024L
        private const val MAX_PARALLEL_UPLOADS = 3

        private val syncExecutionMutex = Mutex()
        private val pauseRequested = AtomicBoolean(false)

        @Volatile
        private var activeSyncJob: Job? = null

        /**
         * Immediately cancels whichever SyncWorker run is active (whether triggered manually,
         * immediately on Wi-Fi connect, or via periodic background sync).
         */
        fun cancelActiveRun() {
            pauseRequested.set(true)
            activeSyncJob?.cancel()
        }
    }

    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override suspend fun doWork(): Result {
        if (!syncExecutionMutex.tryLock()) {
            return Result.success()
        }
        pauseRequested.set(false)

        try {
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
                        activeItemUploadedBytes = emptyMap(),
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
                        currentFileName = null,
                        activeItemUploadedBytes = emptyMap()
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
                activeSyncJob = coroutineContext[Job]
                // Keep trusted Wi-Fi list & format preference live so removing a Wi-Fi stops sync immediately
                val settingsWatcher = launch {
                    app.settingsRepository.settingsFlow.collect { latest ->
                        liveTrustedSsids = latest.allTrustedSsids
                        liveSendAsDocument = latest.sendAsOriginalDocument
                    }
                }

                try {
                    app.telegramClientManager.cleanupOrphanedStagingFiles()

                    // 1. Connect to Telegram & refresh TDLib Wi-Fi socket
                    SyncStateHolder.update {
                        it.copy(
                            phase = SyncPhase.CONNECTING_TELEGRAM,
                            statusDetail = "Connecting to Telegram...",
                            activeItemUploadedBytes = emptyMap(),
                            lastError = null
                        )
                    }
                    safeSetForeground(createForegroundInfo("Connecting to Telegram...", 0, 0))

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
                    safeSetForeground(createForegroundInfo("Verifying target channel...", 0, 0))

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
                    safeSetForeground(createForegroundInfo("Checking watched folders...", 0, 0))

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
                                activeItemUploadedBytes = emptyMap(),
                                sessionUploadedCount = 0,
                                sessionTotalCount = 0,
                                lastError = null
                            )
                        }
                        return@coroutineScope Result.success()
                    }

                    val uploadedCount = AtomicInteger(0)
                    val uploadedSessionBytes = AtomicLong(0L)
                    val completedInFlightBytes = AtomicLong(0L)
                    val consecutiveFileErrors = AtomicInteger(0)
                    val totalInSession = pendingIds.size

                    val uploadSlots = Semaphore(MAX_PARALLEL_UPLOADS)
                    val stagingSlots = Semaphore(2)
                    val rateLimitMutex = Mutex()
                    val rateLimitedThisSession = AtomicBoolean(false)
                    val stopBatch = AtomicBoolean(false)

                    val activeProgress = ConcurrentHashMap<Long, Pair<Long, Long>>()
                    val activeNames = ConcurrentHashMap<Long, String>()

                    val speedLock = Any()
                    var lastSpeedSampleMs = System.currentTimeMillis()
                    var lastSpeedSampleBytes = 0L
                    var smoothedSpeedBps = 0L

                    val lastUiUpdateMs = AtomicLong(0L)
                    val lastNotifUpdateMs = AtomicLong(0L)
                    val lastTileUpdateMs = AtomicLong(0L)

                    suspend fun publishLiveProgress(force: Boolean = false) {
                        if (stopBatch.get() || isStopped || pauseRequested.get()) return
                        val now = System.currentTimeMillis()
                        if (!force && now - lastUiUpdateMs.get() < 250L) return
                        lastUiUpdateMs.set(now)

                        var sumActiveUp = 0L
                        var sumActiveTotal = 0L
                        val perItemMap = HashMap<Long, Long>(activeProgress.size)
                        for ((id, pair) in activeProgress) {
                            sumActiveUp += pair.first
                            sumActiveTotal += pair.second
                            perItemMap[id] = pair.first
                        }

                        val totalProgressBytes = completedInFlightBytes.get() + sumActiveUp
                        val currentSpeed = synchronized(speedLock) {
                            val elapsedMs = now - lastSpeedSampleMs
                            if (elapsedMs >= 500L && totalProgressBytes >= lastSpeedSampleBytes) {
                                val deltaBytes = totalProgressBytes - lastSpeedSampleBytes
                                val instantBps = (deltaBytes * 1000L) / elapsedMs.coerceAtLeast(1L)
                                smoothedSpeedBps = if (smoothedSpeedBps == 0L) {
                                    instantBps
                                } else {
                                    ((smoothedSpeedBps * 7L) + (instantBps * 3L)) / 10L
                                }
                                lastSpeedSampleMs = now
                                lastSpeedSampleBytes = totalProgressBytes
                            }
                            smoothedSpeedBps
                        }

                        val activeNameList = activeNames.values.toList()
                        val displayName = when {
                            activeNameList.isEmpty() -> null
                            activeNameList.size == 1 -> activeNameList.first()
                            else -> "${activeNameList.first()} (+${activeNameList.size - 1} more)"
                        }
                        val doneCount = uploadedCount.get()

                        SyncStateHolder.update {
                            it.copy(
                                phase = SyncPhase.UPLOADING,
                                verifiedChannelTitle = verifiedTitle,
                                currentFileName = displayName,
                                currentUploadedBytes = sumActiveUp,
                                currentTotalBytes = sumActiveTotal,
                                currentSpeedBytesPerSec = currentSpeed,
                                activeItemUploadedBytes = perItemMap,
                                sessionUploadedCount = doneCount,
                                sessionTotalCount = totalInSession,
                                statusDetail = "Uploading to $verifiedTitle (${(doneCount + 1).coerceAtMost(totalInSession)}/$totalInSession)"
                            )
                        }

                        if (displayName != null && sumActiveTotal > 0L &&
                            (force || now - lastNotifUpdateMs.get() >= 800L)
                        ) {
                            lastNotifUpdateMs.set(now)
                            val pct = ((sumActiveUp * 100L) / sumActiveTotal).toInt().coerceIn(0, 100)
                            val speedSuffix = if (currentSpeed > 0L) " · ${formatSpeed(currentSpeed)}" else ""
                            safeSetForeground(
                                createForegroundInfo(
                                    title = "Backing up to $verifiedTitle (${(doneCount + 1).coerceAtMost(totalInSession)} of $totalInSession)",
                                    detail = "$displayName · ${formatBytes(sumActiveUp)} / ${formatBytes(sumActiveTotal)}$speedSuffix",
                                    progress = pct,
                                    max = 100
                                )
                            )
                        }

                        if (now - lastTileUpdateMs.get() >= 4_000L) {
                            lastTileUpdateMs.set(now)
                            TeleSyncTileService.requestRefresh(applicationContext)
                        }
                    }

                    SyncStateHolder.update {
                        it.copy(
                            phase = SyncPhase.UPLOADING,
                            verifiedChannelTitle = verifiedTitle,
                            sessionUploadedCount = 0,
                            sessionTotalCount = totalInSession,
                            currentSpeedBytesPerSec = 0L,
                            activeItemUploadedBytes = emptyMap(),
                            rateLimitSecondsRemaining = 0,
                            rateLimitTotalSeconds = 0,
                            statusDetail = "Uploading to $verifiedTitle"
                        )
                    }
                    TeleSyncTileService.requestRefresh(applicationContext)

                    val manualDirPath = File(applicationContext.filesDir, "manual_uploads").absolutePath
                    val itemJobs = ArrayList<Job>(pendingIds.size)

                    for (itemId in pendingIds) {
                        if (isStopped || pauseRequested.get() || stopBatch.get()) break

                        if (!isWifiAllowedNow(app.wifiMonitor.readCurrentWifiState())) {
                            if (stopBatch.compareAndSet(false, true)) {
                                SyncStateHolder.update {
                                    it.copy(
                                        phase = SyncPhase.PAUSED_WRONG_WIFI,
                                        statusDetail = "Paused — left $activeTrustedSsid",
                                        currentFileName = null,
                                        activeItemUploadedBytes = emptyMap()
                                    )
                                }
                            }
                            break
                        }

                        val item = dao.getById(itemId) ?: continue
                        if (item.status.name != "QUEUED" && item.status.name != "PAUSED_WRONG_WIFI") {
                            continue
                        }

                        val permits = if (rateLimitedThisSession.get() || item.sizeBytes > LARGE_FILE_THRESHOLD_BYTES) {
                            MAX_PARALLEL_UPLOADS
                        } else {
                            1
                        }

                        var acquired = 0
                        try {
                            while (acquired < permits) {
                                uploadSlots.acquire()
                                acquired++
                            }
                        } catch (t: Throwable) {
                            repeat(acquired) { uploadSlots.release() }
                            throw t
                        }

                        if (isStopped || pauseRequested.get() || stopBatch.get()) {
                            repeat(acquired) { uploadSlots.release() }
                            break
                        }

                        val job = launch {
                            try {
                                // If another item hit FLOOD_WAIT, pause here until cooldown finishes
                                rateLimitMutex.withLock { }
                                if (isStopped || pauseRequested.get() || stopBatch.get()) return@launch

                                dao.markUploading(item.id)
                                activeNames[item.id] = item.displayName
                                activeProgress[item.id] = 0L to item.sizeBytes
                                publishLiveProgress(force = true)

                                val sourceUri = Uri.parse(item.uriString)
                                var currentStaged: StagedUploadFile? = null

                                var keepTryingItem = true
                                var stallRetriesForItem = 0
                                while (keepTryingItem && !isStopped && !pauseRequested.get() && !stopBatch.get()) {
                                    keepTryingItem = false

                                    if (currentStaged == null) {
                                        when (val stageRes = stagingSlots.withPermit {
                                            app.telegramClientManager.stageForUpload(sourceUri, item.displayName)
                                        }) {
                                            is StageResult.Ready -> currentStaged = stageRes.staged
                                            is StageResult.Missing -> {
                                                dao.skipItem(item.id)
                                                return@launch
                                            }
                                            is StageResult.Failed -> {
                                                dao.markFailed(item.id, stageRes.reason)
                                                if (consecutiveFileErrors.incrementAndGet() >= MAX_CONSECUTIVE_FILE_FAILURES &&
                                                    stopBatch.compareAndSet(false, true)
                                                ) {
                                                    reportFatalStop(
                                                        "Stopped after $MAX_CONSECUTIVE_FILE_FAILURES consecutive failures. Last error: ${stageRes.reason}"
                                                    )
                                                }
                                                return@launch
                                            }
                                        }
                                    }

                                    val stagedForAttempt = currentStaged
                                    currentStaged = null
                                    activeProgress[item.id] = 0L to item.sizeBytes

                                    val result = app.telegramClientManager.uploadFile(
                                        chatId = settings.targetChannelId,
                                        sourceUri = sourceUri,
                                        fileName = item.displayName,
                                        mimeType = item.mimeType,
                                        sendAsOriginalDocument = liveSendAsDocument,
                                        shouldContinue = {
                                            !isStopped &&
                                                !pauseRequested.get() &&
                                                !stopBatch.get() &&
                                                isWifiAllowedNow(app.wifiMonitor.readCurrentWifiState())
                                        },
                                        onProgress = { uploadedBytes, totalBytes ->
                                            val resolvedTotal = totalBytes.coerceAtLeast(item.sizeBytes)
                                            activeProgress[item.id] = uploadedBytes to resolvedTotal
                                            publishLiveProgress(force = false)
                                        },
                                        preStaged = stagedForAttempt
                                    )

                                    when (result) {
                                        is FileUploadResult.Success -> {
                                            dao.markCompleted(item.id, result.messageId)
                                            completedInFlightBytes.addAndGet(item.sizeBytes)
                                            uploadedCount.incrementAndGet()
                                            uploadedSessionBytes.addAndGet(item.sizeBytes)
                                            consecutiveFileErrors.set(0)

                                            if (item.source == UploadSource.MANUAL && sourceUri.scheme == "file") {
                                                sourceUri.path?.let { p ->
                                                    if (p.startsWith(manualDirPath)) {
                                                        runCatching { File(p).parentFile?.deleteRecursively() }
                                                    }
                                                }
                                            }

                                            SyncStateHolder.update {
                                                it.copy(
                                                    sessionUploadedCount = uploadedCount.get(),
                                                    lastSyncedTimestamp = System.currentTimeMillis(),
                                                    lastSyncedSsid = activeTrustedSsid
                                                )
                                            }
                                        }

                                        is FileUploadResult.FileMissing -> {
                                            dao.skipItem(item.id)
                                        }

                                        is FileUploadResult.PausedWrongWifi -> {
                                            dao.markPaused(item.id, "Paused: left $activeTrustedSsid")
                                            if (stopBatch.compareAndSet(false, true)) {
                                                SyncStateHolder.update {
                                                    it.copy(
                                                        phase = SyncPhase.PAUSED_WRONG_WIFI,
                                                        statusDetail = "Paused — left $activeTrustedSsid",
                                                        currentFileName = null,
                                                        currentSpeedBytesPerSec = 0L,
                                                        activeItemUploadedBytes = emptyMap()
                                                    )
                                                }
                                                TeleSyncTileService.requestRefresh(applicationContext)
                                            }
                                        }

                                        is FileUploadResult.NetworkStalled -> {
                                            dao.markQueued(item.id, "Reconnecting Telegram socket...")
                                            if (stallRetriesForItem < 1 &&
                                                !stopBatch.get() &&
                                                isWifiAllowedNow(app.wifiMonitor.readCurrentWifiState())
                                            ) {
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
                                                dao.markUploading(item.id)
                                                keepTryingItem = true
                                            } else if (stopBatch.compareAndSet(false, true)) {
                                                reportFatalStop(result.reason)
                                            }
                                        }

                                        is FileUploadResult.RateLimited -> {
                                            rateLimitedThisSession.set(true)
                                            dao.markQueued(item.id, "Telegram rate limit — waiting ${result.retryAfterSeconds}s")
                                            rateLimitMutex.withLock {
                                                val waitSec = result.retryAfterSeconds + 1
                                                for (remaining in waitSec downTo 1) {
                                                    if (isStopped ||
                                                        pauseRequested.get() ||
                                                        stopBatch.get() ||
                                                        !isWifiAllowedNow(app.wifiMonitor.readCurrentWifiState())
                                                    ) {
                                                        return@withLock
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
                                                        safeSetForeground(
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
                                            }
                                            if (!isStopped &&
                                                !pauseRequested.get() &&
                                                !stopBatch.get() &&
                                                isWifiAllowedNow(app.wifiMonitor.readCurrentWifiState())
                                            ) {
                                                dao.markUploading(item.id)
                                                keepTryingItem = true
                                            }
                                        }

                                        is FileUploadResult.FatalError -> {
                                            dao.markQueued(item.id, result.reason)
                                            if (stopBatch.compareAndSet(false, true)) {
                                                reportFatalStop(result.reason)
                                            }
                                        }

                                        is FileUploadResult.FileFailure -> {
                                            dao.markFailed(item.id, result.reason)
                                            if (consecutiveFileErrors.incrementAndGet() >= MAX_CONSECUTIVE_FILE_FAILURES &&
                                                stopBatch.compareAndSet(false, true)
                                            ) {
                                                reportFatalStop(
                                                    "Stopped after $MAX_CONSECUTIVE_FILE_FAILURES consecutive failures. Last error: ${result.reason}"
                                                )
                                            }
                                        }
                                    }
                                }
                            } finally {
                                activeProgress.remove(item.id)
                                activeNames.remove(item.id)
                                repeat(permits) { uploadSlots.release() }
                            }
                        }
                        itemJobs.add(job)
                    }

                    itemJobs.joinAll()

                    val finalUploadedCount = uploadedCount.get()
                    val finalUploadedBytes = uploadedSessionBytes.get()
                    if (!stopBatch.get() && !isStopped && !pauseRequested.get()) {
                        if (finalUploadedCount > 0) {
                            showCompletionNotification(finalUploadedCount, finalUploadedBytes, activeTrustedSsid, verifiedTitle)
                        }
                        SyncStateHolder.update {
                            it.copy(
                                phase = SyncPhase.IDLE,
                                verifiedChannelTitle = verifiedTitle,
                                statusDetail = if (finalUploadedCount > 0) "Uploaded $finalUploadedCount file(s) to $verifiedTitle" else "Ready",
                                currentFileName = null,
                                currentUploadedBytes = 0L,
                                currentTotalBytes = 0L,
                                currentSpeedBytesPerSec = 0L,
                                activeItemUploadedBytes = emptyMap(),
                                rateLimitSecondsRemaining = 0,
                                rateLimitTotalSeconds = 0,
                                lastSyncedTimestamp = if (finalUploadedCount > 0) System.currentTimeMillis() else it.lastSyncedTimestamp,
                                lastSyncedSsid = if (finalUploadedCount > 0) activeTrustedSsid else it.lastSyncedSsid
                            )
                        }
                    } else {
                        SyncStateHolder.update {
                            it.copy(
                                currentFileName = null,
                                currentUploadedBytes = 0L,
                                currentTotalBytes = 0L,
                                currentSpeedBytesPerSec = 0L,
                                activeItemUploadedBytes = emptyMap(),
                                rateLimitSecondsRemaining = 0,
                                rateLimitTotalSeconds = 0
                            )
                        }
                    }
                    TeleSyncTileService.requestRefresh(applicationContext)
                    Result.success()
                } catch (ce: CancellationException) {
                    withContext(NonCancellable) {
                        dao.resetStuckUploads()
                        SyncStateHolder.update {
                            it.copy(
                                phase = SyncPhase.IDLE,
                                statusDetail = if (pauseRequested.get()) "Sync paused" else "Sync stopped",
                                currentFileName = null,
                                currentUploadedBytes = 0L,
                                currentTotalBytes = 0L,
                                currentSpeedBytesPerSec = 0L,
                                activeItemUploadedBytes = emptyMap(),
                                rateLimitSecondsRemaining = 0,
                                rateLimitTotalSeconds = 0
                            )
                        }
                        TeleSyncTileService.requestRefresh(applicationContext)
                    }
                    if (pauseRequested.get() && !isStopped) {
                        Result.success()
                    } else {
                        throw ce
                    }
                } finally {
                    settingsWatcher.cancel()
                }
            }
        } finally {
            activeSyncJob = null
            runCatching { notificationManager.cancel(NOTIFICATION_ID) }
            syncExecutionMutex.unlock()
        }
    }

    private suspend fun safeSetForeground(info: ForegroundInfo) {
        try {
            setForeground(info)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            runCatching { notificationManager.notify(NOTIFICATION_ID, info.notification) }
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
                currentSpeedBytesPerSec = 0L,
                activeItemUploadedBytes = emptyMap(),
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
                description = "Shows real-time upload progress on your trusted Wi-Fi"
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
