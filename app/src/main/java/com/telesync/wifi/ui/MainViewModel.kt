package com.telesync.wifi.ui
import android.provider.DocumentsContract
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.telesync.wifi.TeleSyncApp
import com.telesync.wifi.data.db.QueueCounts
import com.telesync.wifi.data.db.UploadItemEntity
import com.telesync.wifi.data.db.WatchedFolderEntity
import com.telesync.wifi.data.prefs.AppSettings
import com.telesync.wifi.data.prefs.AppThemeMode
import com.telesync.wifi.sync.SyncLiveState
import com.telesync.wifi.sync.SyncStateHolder
import com.telesync.wifi.sync.SyncWorkScheduler
import com.telesync.wifi.telegram.TelegramAccountProfile
import com.telesync.wifi.telegram.TelegramAuthState
import com.telesync.wifi.telegram.TelegramChannel
import com.telesync.wifi.telegram.TestMessageReceipt
import com.telesync.wifi.wifi.WifiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as TeleSyncApp

    fun browse(tab: Int, term: String, limit: Int) =
        app.database.uploadItemDao().browse(tab, term.trim(), limit)

    fun reviewFolder(tree: Uri) {
        reviewJob?.cancel()
        _review.value = Review(false)
        reviewJob = viewModelScope.launch {
            try {
                val files = withContext(Dispatchers.IO) {
                    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                    val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_MIME_TYPE)
                    buildList {
                        app.contentResolver.query(children, columns, null, null, null)?.use { cursor ->
                            while (cursor.moveToNext()) {
                                if (cursor.getString(1) != DocumentsContract.Document.MIME_TYPE_DIR)
                                    add(DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)))
                            }
                        }
                    }
                }
                val items = app.folderScanner.preview(files, false, maxBytes)
                _review.value = Review(false, loading = false, items = items, excluded = files.size - items.size)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _review.value = null
                _statusBanner.value = "Unable to read this folder."
            }
        }
    }

    val settings: StateFlow<AppSettings> = app.settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val wifiState: StateFlow<WifiState> = app.wifiMonitor.wifiState
    val authState: StateFlow<TelegramAuthState> = app.telegramClientManager.authState
    val authError: StateFlow<String?> = app.telegramClientManager.authError
    val accountProfile: StateFlow<TelegramAccountProfile?> = app.telegramClientManager.accountProfile
    val syncState: StateFlow<SyncLiveState> = SyncStateHolder.state

    val counts: StateFlow<QueueCounts> = app.database.uploadItemDao()
        .observeCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), QueueCounts())

    val pendingItems: StateFlow<List<UploadItemEntity>> = app.database.uploadItemDao()
        .observePending()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val completedItems: StateFlow<List<UploadItemEntity>> = app.database.uploadItemDao()
        .observeCompleted()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val failedItems: StateFlow<List<UploadItemEntity>> = app.database.uploadItemDao()
        .observeFailed()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val watchedFolders: StateFlow<List<WatchedFolderEntity>> = app.database.watchedFolderDao()
        .observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _channels = MutableStateFlow<List<TelegramChannel>>(emptyList())
    val channels: StateFlow<List<TelegramChannel>> = _channels.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _lastTestReceipt = MutableStateFlow<TestMessageReceipt?>(null)
    val lastTestReceipt: StateFlow<TestMessageReceipt?> = _lastTestReceipt.asStateFlow()

    fun isBatteryOptimizationIgnored(): Boolean {
        val pm = app.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(app.packageName)
    }

    fun openCaptivePortalLogin() {
        val opened = app.wifiMonitor.openCaptivePortalLogin()
        if (!opened) {
            _statusBanner.value = "Open your browser to complete campus Wi-Fi sign-in."
        }
    }

    fun refreshWifi() {
        app.wifiMonitor.refresh()
    }

    fun pullToRefreshDashboard() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                // Force Android 12-14 callback re-check so newly joined Wi-Fi / enabled GPS appears right away
                app.wifiMonitor.reregisterCallbackIfNeeded()
                val wifi = app.wifiMonitor.refresh()
                val s = app.settingsRepository.getSettings()
                if (s.hasTelegramApiCredentials) {
                    withTimeoutOrNull(3_000L) {
                        app.telegramClientManager.ensureStarted()
                    }
                }
                // Give NetworkCallback a brief moment to deliver SSID if re-registered
                delay(350L)
                val updatedWifi = app.wifiMonitor.refresh()
                if (s.autoSyncEnabled && s.isFullyConfigured && updatedWifi.matchesAnyTrustedSsid(s.allTrustedSsids)) {
                    SyncWorkScheduler.enqueueImmediateSync(app, bypassAutoToggle = true)
                } else if (!updatedWifi.isConnectedToWifi) {
                    _statusBanner.value = "Not connected to Wi-Fi."
                } else if (updatedWifi.currentSsid == null && (!updatedWifi.locationPermissionGranted || !updatedWifi.isLocationEnabled)) {
                    _statusBanner.value = "Turn on Location (GPS) to read your Wi-Fi name, or tap Upload on this Wi-Fi."
                } else if (wifi.currentSsid != null) {
                    _statusBanner.value = "Connected to ${wifi.currentSsid}."
                }
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun pullToRefreshFolders() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                val s = app.settingsRepository.getSettings()
                val minLastMod = if (s.onlyBackupNewFiles) s.backupSinceTimestamp else 0L
                val found = app.folderScanner.scanAllWatchedFolders(minLastModified = minLastMod)
                _statusBanner.value = if (found > 0) "Found $found new file(s)." else "Folders up to date."
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun dismissSyncError() {
        SyncStateHolder.clearError()
    }

    // --- Telegram Setup & Auth ---

    fun saveApiCredentials(apiIdRaw: String, apiHash: String) {
        val parsedId = apiIdRaw.trim().toIntOrNull()
        if (parsedId == null || parsedId <= 0 || apiHash.isBlank()) {
            _statusBanner.value = "Enter a valid numeric API ID and non-empty API Hash."
            return
        }
        viewModelScope.launch {
            app.settingsRepository.saveTelegramCredentials(parsedId, apiHash)
            app.telegramClientManager.ensureStarted()
            _statusBanner.value = "API credentials saved. Connecting to Telegram..."
        }
    }

    fun submitPhoneNumber(phone: String) {
        viewModelScope.launch {
            _isBusy.value = true
            app.telegramClientManager.submitPhoneNumber(phone)
            _isBusy.value = false
        }
    }

    fun submitAuthCode(code: String) {
        viewModelScope.launch {
            _isBusy.value = true
            app.telegramClientManager.submitAuthCode(code)
            _isBusy.value = false
        }
    }

    fun submitPassword(password: String) {
        viewModelScope.launch {
            _isBusy.value = true
            app.telegramClientManager.submitPassword(password)
            _isBusy.value = false
        }
    }

    fun logoutTelegram() {
        viewModelScope.launch {
            SyncWorkScheduler.stopImmediateSync(app)
            app.telegramClientManager.logout()
            _channels.value = emptyList()
            _statusBanner.value = "Signed out of Telegram."
        }
    }

    fun loadMyChannels() {
        viewModelScope.launch {
            _isBusy.value = true
            val result = app.telegramClientManager.loadUserChannels()
            result.onSuccess { list ->
                _channels.value = list
                if (list.isEmpty()) {
                    _statusBanner.value = "No channels found yet. Send a message in your channel on Telegram and tap again."
                }
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "Failed to load channels"
            }
            _isBusy.value = false
        }
    }

    fun selectChannel(channel: TelegramChannel) {
        if (!channel.canPost) {
            _statusBanner.value = "You don't have permission to post in \"${channel.title}\"."
            return
        }
        viewModelScope.launch {
            app.settingsRepository.saveTargetChannel(channel.chatId, channel.title)
            SyncStateHolder.clearError()
            _statusBanner.value = "Target channel set to \"${channel.title}\"."
            rescheduleIfReady()
        }
    }

    fun saveManualChannelId(channelIdRaw: String) {
        val parsed = channelIdRaw.trim().toLongOrNull()
        if (parsed == null || parsed == 0L) {
            _statusBanner.value = "Enter a valid numeric Channel ID (e.g. -1001234567890)."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            val verified = app.telegramClientManager.verifyTargetChannel(parsed)
            verified.onSuccess { resolvedTitle ->
                app.settingsRepository.saveTargetChannel(parsed, resolvedTitle)
                SyncStateHolder.clearError()
                _statusBanner.value = "Verified & saved channel: \"$resolvedTitle\"."
                rescheduleIfReady()
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "Could not verify channel ID $parsed"
            }
            _isBusy.value = false
        }
    }

    fun sendTestMessageToChannel() {
        viewModelScope.launch {
            val s = app.settingsRepository.getSettings()
            if (s.targetChannelId == 0L) {
                _statusBanner.value = "Select a target channel first."
                return@launch
            }
            _isBusy.value = true
            val res = app.telegramClientManager.sendTestMessage(s.targetChannelId)
            res.onSuccess { receipt ->
                app.settingsRepository.saveTargetChannel(s.targetChannelId, receipt.channelTitle)
                _lastTestReceipt.value = receipt
                SyncStateHolder.clearError()
                _statusBanner.value = "Delivered test to \"${receipt.channelTitle}\" (msg #${receipt.messageId})."
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "Test message failed"
            }
            _isBusy.value = false
        }
    }

    // --- Wi-Fi & Sync Settings ---

    fun saveTargetSsid(ssid: String) {
        addTrustedSsid(ssid)
    }

    fun addTrustedSsid(ssid: String) {
        val cleaned = ssid.trim().removeSurrounding("\"")
        if (cleaned.isBlank()) {
            _statusBanner.value = "Wi-Fi name (SSID) cannot be empty."
            return
        }
        viewModelScope.launch {
            app.settingsRepository.addTrustedSsid(cleaned)
            _statusBanner.value = "Added \"$cleaned\" to trusted Wi-Fi networks."
            rescheduleIfReady()
            val s = app.settingsRepository.getSettings()
            if (s.autoSyncEnabled && s.isFullyConfigured && app.wifiMonitor.refresh().matchesAnyTrustedSsid(s.allTrustedSsids)) {
                SyncWorkScheduler.enqueueImmediateSync(app)
            }
        }
    }

    fun addCurrentWifiToTrusted() {
        app.wifiMonitor.reregisterCallbackIfNeeded()
        val wifi = app.wifiMonitor.refresh()
        val cur = wifi.currentSsid
        when {
            !wifi.isConnectedToWifi -> _statusBanner.value = "Connect to a Wi-Fi network first."
            cur.isNullOrBlank() && !wifi.locationPermissionGranted ->
                _statusBanner.value = "Grant Location permission on Home so Android can read your Wi-Fi name."
            cur.isNullOrBlank() && !wifi.isLocationEnabled ->
                _statusBanner.value = "Turn on Location (GPS) so Android can read your Wi-Fi name."
            cur.isNullOrBlank() ->
                _statusBanner.value = "Wi-Fi name hidden by Android — type it manually or tap Upload on this Wi-Fi on Home."
            else -> addTrustedSsid(cur)
        }
    }

    fun removeTrustedSsid(ssid: String) {
        viewModelScope.launch {
            app.settingsRepository.removeTrustedSsid(ssid)
            val s = app.settingsRepository.getSettings()
            val wifi = app.wifiMonitor.refresh()
            if (!wifi.matchesAnyTrustedSsid(s.allTrustedSsids) && SyncStateHolder.state.value.isActive) {
                SyncWorkScheduler.stopImmediateSync(app)
                app.database.uploadItemDao().resetStuckUploads()
                SyncStateHolder.update {
                    it.copy(
                        phase = com.telesync.wifi.sync.SyncPhase.PAUSED_WRONG_WIFI,
                        statusDetail = "Paused — removed \"$ssid\" from trusted Wi-Fi",
                        currentFileName = null,
                        currentSpeedBytesPerSec = 0L
                    )
                }
                _statusBanner.value = "Removed \"$ssid\" — upload stopped immediately."
            } else {
                _statusBanner.value = "Removed \"$ssid\" from trusted Wi-Fi."
            }
        }
    }

    fun setAutoSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            app.settingsRepository.setAutoSyncEnabled(enabled)
            if (enabled) {
                rescheduleIfReady()
            } else {
                SyncWorkScheduler.cancelPeriodicSync(app)
            }
        }
    }

    fun setSendAsOriginalDocument(enabled: Boolean) {
        viewModelScope.launch {
            app.settingsRepository.setSendAsOriginalDocument(enabled)
        }
    }

    fun setOnlyBackupNewFiles(enabled: Boolean) {
        viewModelScope.launch {
            app.settingsRepository.setOnlyBackupNewFiles(enabled)
            _statusBanner.value = if (enabled) {
                "Only files created or modified from now on will be auto-queued."
            } else {
                "All files in watched folders will be backed up."
            }
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            app.settingsRepository.setThemeMode(mode)
        }
    }

    private suspend fun rescheduleIfReady() {
        val s = app.settingsRepository.getSettings()
        if (s.autoSyncEnabled && s.isFullyConfigured) {
            SyncWorkScheduler.schedulePeriodicSync(app, s.syncIntervalMinutes)
        }
    }

    // --- Watched Folders ---

    fun addWatchedFolder(treeUri: Uri, recursive: Boolean) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                app.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val doc = DocumentFile.fromTreeUri(app, treeUri)
                if (doc == null || !doc.canRead()) {
                    _statusBanner.value = "Folder unavailable. Please choose it again."
                    return@launch
                }
                val label = doc.name ?: "Selected folder"
                val id = app.database.watchedFolderDao().insertIgnore(WatchedFolderEntity(
                    treeUriString = treeUri.toString(), displayName = label, includeSubfolders = recursive))
                _statusBanner.value = if (id == -1L) "$label is already in watched folders." else "Watching $label."
                if (id != -1L) scanFoldersNow(setOf(id))
            } catch (_: Exception) {
                _statusBanner.value = "Could not save folder access. Please select the folder again."
            }
        }
    }

    fun addDirectoryPath(dir: File, displayName: String = dir.name.ifBlank { dir.absolutePath }) {
        viewModelScope.launch {
            val uriString = Uri.fromFile(dir).toString()
            app.database.watchedFolderDao().insertIgnore(
                WatchedFolderEntity(
                    treeUriString = uriString,
                    displayName = displayName,
                    includeSubfolders = true,
                    enabled = true
                )
            )
            _statusBanner.value = "Watching folder \"$displayName\"."
        }
    }

    fun toggleQuickFolder(dir: File, displayName: String) {
        viewModelScope.launch {
            val uriString = Uri.fromFile(dir).toString()
            val existing = watchedFolders.value.firstOrNull { it.treeUriString == uriString }
            if (existing != null) {
                app.database.watchedFolderDao().deleteById(existing.id)
            } else {
                app.database.watchedFolderDao().insertIgnore(
                    WatchedFolderEntity(
                        treeUriString = uriString,
                        displayName = displayName,
                        includeSubfolders = true,
                        enabled = true
                    )
                )
            }
        }
    }

    fun toggleFolderEnabled(folder: WatchedFolderEntity) {
        viewModelScope.launch {
            app.database.watchedFolderDao().setEnabled(folder.id, !folder.enabled)
        }
    }

    fun setFoldersEnabled(folders: List<WatchedFolderEntity>, enabled: Boolean) {
        if (folders.isEmpty()) return
        viewModelScope.launch {
            app.database.watchedFolderDao().setEnabledForIds(folders.map { it.id }, enabled)
        }
    }

    fun toggleFolderSubfolders(folder: WatchedFolderEntity) {
        viewModelScope.launch {
            app.database.watchedFolderDao().setIncludeSubfolders(folder.id, !folder.includeSubfolders)
        }
    }

    fun removeFolder(folder: WatchedFolderEntity) {
        viewModelScope.launch {
            app.database.watchedFolderDao().deleteById(folder.id)
        }
    }

    // --- Queue & Sync Controls ---

    data class Review(val downloads: Boolean, val loading: Boolean = true, val busy: Boolean = false,
        val items: List<com.telesync.wifi.scanner.FolderScanner.Pick> = emptyList(), val excluded: Int = 0) {
        val unverified get() = items.count { it.unknownPath }
    }
    private val _review = MutableStateFlow<Review?>(null)
    val review = _review.asStateFlow()
    private var reviewJob: kotlinx.coroutines.Job? = null
    private val maxBytes get() = TELEGRAM_STANDARD_LIMIT_BYTES * if (accountProfile.value?.isPremium == true) 2L else 1L

    fun reviewFiles(uris: List<Uri>, downloads: Boolean = false) {
        if (uris.isEmpty() || _review.value?.busy == true) return
        reviewJob?.cancel()
        _review.value = Review(downloads)
        reviewJob = viewModelScope.launch {
            try {
                val items = app.folderScanner.preview(uris, downloads, maxBytes)
                _review.value = Review(downloads, loading = false, items = items, excluded = uris.size - items.size)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _review.value = null
                _statusBanner.value = "Could not read selection. Please try again."
            }
        }
    }

    fun cancelReview() {
        if (_review.value?.busy == true) return
        reviewJob?.cancel()
        _review.value = null
    }

    fun acceptReview(uris: List<Uri>, onAdded: () -> Unit) {
        val current = _review.value ?: return
        if (current.busy || current.loading) return
        _review.value = current.copy(busy = true)
        viewModelScope.launch {
            try {
                val added = app.folderScanner.enqueueManualUris(uris, maxBytes)
                val missed = uris.size - added
                _statusBanner.value = "Added $added to queue." + if (missed > 0) " $missed skipped or unavailable." else ""
                if (added > 0) {
                    onAdded()
                    val s = app.settingsRepository.getSettings()
                    if (s.isFullyConfigured && app.wifiMonitor.refresh().matchesAnyTrustedSsid(s.allTrustedSsids))
                        SyncWorkScheduler.enqueueImmediateSync(app, bypassAutoToggle = true)
                }
            } catch (_: Exception) {
                _statusBanner.value = "Import interrupted. Check the queue before trying again."
            } finally {
                _review.value = null
            }
        }
    }

    fun scanFoldersNow(folderIds: Set<Long>? = null) {
        viewModelScope.launch {
            _isBusy.value = true
            val s = app.settingsRepository.getSettings()
            val minLastMod = if (s.onlyBackupNewFiles) s.backupSinceTimestamp else 0L
            val count = app.folderScanner.scanAllWatchedFolders(minLastModified = minLastMod, folderIds = folderIds)
            _isBusy.value = false
            _statusBanner.value = if (count > 0) {
                "Scan complete: $count new file(s) queued."
            } else {
                "Scan complete: no new files found."
            }
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            val s = app.settingsRepository.getSettings()
            val wifi = app.wifiMonitor.refresh()
            val matchedSsid = wifi.matchedTrustedSsid(s.allTrustedSsids)
            when {
                !s.isFullyConfigured -> {
                    _statusBanner.value = "Finish Setup first (Telegram login, channel, and trusted Wi-Fi)."
                }
                matchedSsid == null -> {
                    val current = wifi.currentSsid ?: "Not on Wi-Fi"
                    _statusBanner.value = "Waiting for ${s.primarySsidLabel} (currently: $current)."
                }
                else -> {
                    SyncStateHolder.clearError()
                    app.database.uploadItemDao().requeueAllFailed()
                    SyncWorkScheduler.enqueueImmediateSync(
                        context = app,
                        bypassAutoToggle = true,
                        replaceExisting = true
                    )
                    _statusBanner.value = "Starting sync on \"$matchedSsid\" → ${s.targetChannelTitle}..."
                }
            }
        }
    }

    /**
     * Immediately uploads on whichever Wi-Fi the phone is currently connected to.
     * Optionally saves the current Wi-Fi SSID as a trusted network for automatic uploads too.
     * Strictly Wi-Fi only — never runs on mobile data.
     */
    fun useCurrentWifiAndUploadNow(saveAsTrusted: Boolean) {
        viewModelScope.launch {
            val s = app.settingsRepository.getSettings()
            val wifi = app.wifiMonitor.refresh()
            when {
                !s.hasTelegramApiCredentials || s.targetChannelId == 0L -> {
                    _statusBanner.value = "Finish Telegram login & pick a target channel in Setup first."
                }
                !wifi.isConnectedToWifi -> {
                    _statusBanner.value = "Connect to Wi-Fi first. Uploads never use mobile data."
                }
                else -> {
                    val ssid = wifi.currentSsid
                    if (saveAsTrusted && !ssid.isNullOrBlank()) {
                        app.settingsRepository.addTrustedSsid(ssid)
                        rescheduleIfReady()
                    }
                    SyncStateHolder.clearError()
                    app.database.uploadItemDao().requeueAllFailed()
                    SyncWorkScheduler.enqueueImmediateSync(
                        context = app,
                        bypassAutoToggle = true,
                        replaceExisting = true,
                        allowAnyWifiThisSession = !saveAsTrusted || ssid.isNullOrBlank()
                    )
                    val label = ssid ?: "Current Wi-Fi"
                    _statusBanner.value = if (saveAsTrusted && !ssid.isNullOrBlank()) {
                        "Trusted \"$label\" & starting upload → ${s.targetChannelTitle}..."
                    } else {
                        "Starting upload on $label → ${s.targetChannelTitle}..."
                    }
                }
            }
        }
    }

    fun stopSync() {
        SyncWorkScheduler.stopImmediateSync(app)
        viewModelScope.launch {
            app.database.uploadItemDao().resetStuckUploads()
        }
        _statusBanner.value = "Stopping sync..."
    }

    fun retryFailed() {
        viewModelScope.launch {
            app.database.uploadItemDao().requeueAllFailed()
            syncNow()
        }
    }

    fun retrySingleItem(id: Long) {
        viewModelScope.launch {
            app.database.uploadItemDao().markQueued(id, null)
            syncNow()
        }
    }

    fun skipQueueItem(id: Long) {
        viewModelScope.launch {
            app.database.uploadItemDao().skipItem(id)
        }
    }

    fun skipSelectedItems(ids: Set<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val count = ids.chunked(400).sumOf { app.database.uploadItemDao().skipItems(it) }
            _statusBanner.value = "Skipped $count selected file${if (count == 1) "" else "s"}."
        }
    }

    fun syncSelectedNow(ids: Set<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            ids.chunked(400).forEach { app.database.uploadItemDao().prioritizeItems(it) }
            syncNow()
        }
    }

    fun skipAllPending() {
        viewModelScope.launch {
            SyncWorkScheduler.stopImmediateSync(app)
            val skipped = app.database.uploadItemDao().skipAllPending()
            _statusBanner.value = "Marked $skipped pending/failed file(s) as skipped. Only new files will be backed up."
        }
    }

    fun restoreSkipped() {
        viewModelScope.launch {
            val restored = app.database.uploadItemDao().restoreSkipped()
            _statusBanner.value = "Restored $restored skipped file(s) back to queue."
        }
    }

    fun hideCompletedHistory() {
        viewModelScope.launch {
            app.database.uploadItemDao().hideCompleted()
            _statusBanner.value = "Cleared upload history list (already-uploaded files still won't re-upload)."
        }
    }
}
