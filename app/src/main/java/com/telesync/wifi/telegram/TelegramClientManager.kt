package com.telesync.wifi.telegram

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.documentfile.provider.DocumentFile
import com.telesync.wifi.BuildConfig
import com.telesync.wifi.data.prefs.AppSettingsRepository
import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.AuthorizationStateClosed
import dev.g000sha256.tdl.dto.AuthorizationStateClosing
import dev.g000sha256.tdl.dto.AuthorizationStateLoggingOut
import dev.g000sha256.tdl.dto.AuthorizationStateReady
import dev.g000sha256.tdl.dto.AuthorizationStateWaitCode
import dev.g000sha256.tdl.dto.AuthorizationStateWaitPassword
import dev.g000sha256.tdl.dto.AuthorizationStateWaitPhoneNumber
import dev.g000sha256.tdl.dto.AuthorizationStateWaitTdlibParameters
import dev.g000sha256.tdl.dto.ChatListArchive
import dev.g000sha256.tdl.dto.ChatListMain
import dev.g000sha256.tdl.dto.ChatMemberStatusAdministrator
import dev.g000sha256.tdl.dto.ChatMemberStatusCreator
import dev.g000sha256.tdl.dto.ChatTypeSupergroup
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.InputDocument
import dev.g000sha256.tdl.dto.InputFileLocal
import dev.g000sha256.tdl.dto.InputMessageContent
import dev.g000sha256.tdl.dto.InputMessageDocument
import dev.g000sha256.tdl.dto.InputMessagePhoto
import dev.g000sha256.tdl.dto.InputMessageText
import dev.g000sha256.tdl.dto.InputMessageVideo
import dev.g000sha256.tdl.dto.InputPhoto
import dev.g000sha256.tdl.dto.InputVideo
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessagePhoto
import dev.g000sha256.tdl.dto.MessageSendingStateFailed
import dev.g000sha256.tdl.dto.MessageVideo
import dev.g000sha256.tdl.dto.NetworkTypeNone
import dev.g000sha256.tdl.dto.NetworkTypeWiFi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

sealed interface TelegramAuthState {
    data object Idle : TelegramAuthState
    data object NeedsApiCredentials : TelegramAuthState
    data object Connecting : TelegramAuthState
    data object WaitPhoneNumber : TelegramAuthState
    data object WaitCode : TelegramAuthState
    data class WaitPassword(val hint: String) : TelegramAuthState
    data object Ready : TelegramAuthState
    data class Error(val message: String) : TelegramAuthState
}

data class TelegramChannel(
    val chatId: Long,
    val title: String,
    val isChannel: Boolean,
    val canPost: Boolean = true,
    val isArchived: Boolean = false
)

data class TestMessageReceipt(
    val channelTitle: String,
    val messageId: Long,
    val sentAt: Long = System.currentTimeMillis()
)

data class TelegramAccountProfile(
    val displayHandle: String,
    val isPremium: Boolean = false
)

sealed interface FileUploadResult {
    data class Success(val messageId: Long) : FileUploadResult
    data object PausedWrongWifi : FileUploadResult
    data class RateLimited(val retryAfterSeconds: Int) : FileUploadResult
    /** Socket stalled (0 B/s after reconnect) — caller can reset TDLib socket and retry once. */
    data class NetworkStalled(val reason: String) : FileUploadResult
    /** Channel/auth/permission problem — caller must stop the entire sync batch immediately. */
    data class FatalError(val reason: String) : FileUploadResult
    /** Local file no longer exists on disk — skip quietly without counting as a batch failure. */
    data class FileMissing(val reason: String) : FileUploadResult
    /** Single-file problem — caller may mark just this file failed. */
    data class FileFailure(val reason: String) : FileUploadResult
}

data class StagedUploadFile(
    val localPath: String,
    val tempFile: File?
)

sealed interface StageResult {
    data class Ready(val staged: StagedUploadFile) : StageResult
    data class Missing(val reason: String) : StageResult
    data class Failed(val reason: String) : StageResult
}

/**
 * Manages the TDLib (MTProto) client for Telegram login, verified channel discovery,
 * test message verification, and safe 2 GB/4 GB uploads with zero race conditions.
 */
class TelegramClientManager(
    private val context: Context,
    private val settingsRepository: AppSettingsRepository
) {
    private val initMutex = Mutex()

    @Volatile
    private var client: TdlClient? = null
    private var collectorScope: CoroutineScope? = null

    private val _authState = MutableStateFlow<TelegramAuthState>(TelegramAuthState.Idle)
    val authState: StateFlow<TelegramAuthState> = _authState.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _accountProfile = MutableStateFlow<TelegramAccountProfile?>(null)
    val accountProfile: StateFlow<TelegramAccountProfile?> = _accountProfile.asStateFlow()

    // Active upload tracking callbacks keyed by BOTH TDLib fileId and local path
    private val progressByPath = mutableMapOf<String, suspend (Long, Long) -> Unit>()
    private val progressByFileId = mutableMapOf<Int, suspend (Long, Long) -> Unit>()
    private val pendingMessageCompletions = mutableMapOf<Long, CompletableDeferred<Result<Long>>>()
    // Buffers completions that arrive before sendMessage() finishes returning (prevents race/hangs)
    private val earlyMessageCompletions = LinkedHashMap<Long, Result<Long>>()
    private val trackingMutex = Mutex()

    suspend fun ensureStarted(): Boolean = initMutex.withLock {
        val settings = settingsRepository.getSettings()
        if (!settings.hasTelegramApiCredentials) {
            _authState.value = TelegramAuthState.NeedsApiCredentials
            return false
        }

        if (client != null && _authState.value !is TelegramAuthState.Idle && _authState.value !is TelegramAuthState.Error) {
            return true
        }

        _authState.value = TelegramAuthState.Connecting
        _authError.value = null

        val newClient = TdlClient.create()
        client = newClient

        collectorScope?.cancel()
        val cScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        collectorScope = cScope

        // Subscribe to TDLib update flows BEFORE issuing any requests (no replay buffer)
        cScope.launch(start = CoroutineStart.UNDISPATCHED) {
            newClient.authorizationStateUpdates.collect { update ->
                when (val state = update.authorizationState) {
                    is AuthorizationStateWaitTdlibParameters -> applyTdlibParameters(newClient)
                    is AuthorizationStateWaitPhoneNumber -> _authState.value = TelegramAuthState.WaitPhoneNumber
                    is AuthorizationStateWaitCode -> _authState.value = TelegramAuthState.WaitCode
                    is AuthorizationStateWaitPassword -> _authState.value = TelegramAuthState.WaitPassword(state.passwordHint)
                    is AuthorizationStateReady -> {
                        _authError.value = null
                        _authState.value = TelegramAuthState.Ready
                        cScope.launch {
                            runCatching {
                                val meRes = newClient.getMe()
                                if (meRes is TdlResult.Success) {
                                    val me = meRes.result
                                    val uname = me.usernames?.editableUsername?.takeIf { it.isNotBlank() }?.let { "@$it" }
                                        ?: listOf(me.firstName, me.lastName).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Telegram user" }
                                    val phoneMasked = me.phoneNumber.takeIf { it.length >= 6 }?.let { p ->
                                        val clean = if (p.startsWith("+")) p else "+$p"
                                        "${clean.take(4)} •••• ${clean.takeLast(4)}"
                                    }
                                    val handle = listOfNotNull(uname, phoneMasked).joinToString(" · ")
                                    _accountProfile.value = TelegramAccountProfile(
                                        displayHandle = handle,
                                        isPremium = me.isPremium
                                    )
                                }
                            }
                        }
                    }
                    is AuthorizationStateLoggingOut,
                    is AuthorizationStateClosing -> {
                        _accountProfile.value = null
                        _authState.value = TelegramAuthState.Connecting
                    }
                    is AuthorizationStateClosed -> {
                        client = null
                        _accountProfile.value = null
                        _authState.value = TelegramAuthState.Idle
                    }
                    else -> Unit
                }
            }
        }

        cScope.launch(start = CoroutineStart.UNDISPATCHED) {
            newClient.fileUpdates.collect { update ->
                val file = update.file
                val uploaded = file.remote.uploadedSize
                val total = file.expectedSize.coerceAtLeast(file.size)
                val callback = trackingMutex.withLock {
                    progressByFileId[file.id] ?: progressByPath[file.local.path]
                }
                if (callback != null && total > 0L) {
                    runCatching { callback(uploaded, total) }
                }
            }
        }

        cScope.launch(start = CoroutineStart.UNDISPATCHED) {
            newClient.messageSendSucceededUpdates.collect { update ->
                completeMessage(update.oldMessageId, Result.success(update.message.id))
            }
        }

        cScope.launch(start = CoroutineStart.UNDISPATCHED) {
            newClient.messageSendFailedUpdates.collect { update ->
                val err = update.error
                val msg = "TDLib error ${err.code}: ${err.message}"
                completeMessage(update.oldMessageId, Result.failure(TdSendException(err.code, msg)))
            }
        }

        newClient.getAuthorizationState()
        return true
    }

    private suspend fun completeMessage(oldMessageId: Long, outcome: Result<Long>) {
        val deferred = trackingMutex.withLock {
            val pending = pendingMessageCompletions.remove(oldMessageId)
            if (pending == null) {
                earlyMessageCompletions[oldMessageId] = outcome
                if (earlyMessageCompletions.size > 128) {
                    val oldestKey = earlyMessageCompletions.keys.firstOrNull()
                    if (oldestKey != null) earlyMessageCompletions.remove(oldestKey)
                }
            }
            pending
        }
        deferred?.complete(outcome)
    }

    private suspend fun applyTdlibParameters(tdClient: TdlClient) {
        val settings = settingsRepository.getSettings()
        if (!settings.hasTelegramApiCredentials) {
            _authState.value = TelegramAuthState.NeedsApiCredentials
            return
        }

        val tdDir = File(context.filesDir, "tdlib").apply { mkdirs() }
        val filesDir = File(tdDir, "files").apply { mkdirs() }

        val res = tdClient.setTdlibParameters(
            useTestDc = false,
            databaseDirectory = tdDir.absolutePath,
            filesDirectory = filesDir.absolutePath,
            databaseEncryptionKey = byteArrayOf(),
            useFileDatabase = true,
            useChatInfoDatabase = true,
            useMessageDatabase = false,
            useSecretChats = false,
            apiId = settings.apiId,
            apiHash = settings.apiHash,
            systemLanguageCode = Locale.getDefault().language.ifBlank { "en" },
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            systemVersion = "Android ${Build.VERSION.RELEASE}",
            applicationVersion = BuildConfig.VERSION_NAME
        )
        if (res is TdlResult.Failure) {
            _authError.value = "Failed to initialize TDLib: ${res.message}"
            _authState.value = TelegramAuthState.Error(res.message)
        }
    }

    suspend fun submitPhoneNumber(phoneNumber: String): Result<Unit> {
        val tdClient = client ?: return Result.failure(IllegalStateException("Client not started"))
        _authError.value = null
        return when (val res = tdClient.setAuthenticationPhoneNumber(
            phoneNumber = phoneNumber.trim(),
            settings = null
        )) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> {
                _authError.value = res.message
                Result.failure(IllegalStateException(res.message))
            }
        }
    }

    suspend fun submitAuthCode(code: String): Result<Unit> {
        val tdClient = client ?: return Result.failure(IllegalStateException("Client not started"))
        _authError.value = null
        return when (val res = tdClient.checkAuthenticationCode(code = code.trim())) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> {
                _authError.value = res.message
                Result.failure(IllegalStateException(res.message))
            }
        }
    }

    suspend fun submitPassword(password: String): Result<Unit> {
        val tdClient = client ?: return Result.failure(IllegalStateException("Client not started"))
        _authError.value = null
        return when (val res = tdClient.checkAuthenticationPassword(password = password)) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> {
                _authError.value = res.message
                Result.failure(IllegalStateException(res.message))
            }
        }
    }

    suspend fun logout() {
        val tdClient = client ?: return
        tdClient.logOut()
    }

    /**
     * Tells TDLib whenever Wi-Fi connects, reconnects, or drops so it immediately resets
     * any stale TCP socket instead of hanging at 0 B/s.
     */
    suspend fun notifyNetworkChanged(isWifiConnected: Boolean) {
        val tdClient = client ?: return
        runCatching {
            tdClient.setNetworkType(if (isWifiConnected) NetworkTypeWiFi() else NetworkTypeNone())
        }
    }

    /**
     * Loads channels and supergroups from Main and Archive lists, checking whether
     * the user actually has permission to post in each channel.
     */
    suspend fun loadUserChannels(): Result<List<TelegramChannel>> = withContext(Dispatchers.IO) {
        val tdClient = client ?: return@withContext Result.failure(
            IllegalStateException("Telegram is not connected")
        )
        if (_authState.value != TelegramAuthState.Ready) {
            return@withContext Result.failure(IllegalStateException("Please sign in to Telegram first"))
        }

        runCatching { tdClient.loadChats(chatList = ChatListMain(), limit = 200) }
        runCatching { tdClient.loadChats(chatList = ChatListArchive(), limit = 200) }

        val mainIds = LinkedHashSet<Long>()
        val mainRes = tdClient.getChats(chatList = ChatListMain(), limit = 200)
        if (mainRes is TdlResult.Success) {
            mainRes.result.chatIds.forEach { mainIds.add(it) }
        }
        val archiveIds = LinkedHashSet<Long>()
        val archiveRes = tdClient.getChats(chatList = ChatListArchive(), limit = 200)
        if (archiveRes is TdlResult.Success) {
            archiveRes.result.chatIds.forEach { if (it !in mainIds) archiveIds.add(it) }
        }

        val channels = mutableListOf<TelegramChannel>()
        suspend fun appendChats(ids: Set<Long>, archived: Boolean) {
            for (chatId in ids) {
                val chatRes = tdClient.getChat(chatId = chatId)
                if (chatRes is TdlResult.Success) {
                    val chat = chatRes.result
                    val supergroup = chat.type as? ChatTypeSupergroup ?: continue
                    val canPost = checkCanPost(tdClient, supergroup)
                    channels.add(
                        TelegramChannel(
                            chatId = chat.id,
                            title = chat.title,
                            isChannel = supergroup.isChannel,
                            canPost = canPost,
                            isArchived = archived
                        )
                    )
                }
            }
        }
        appendChats(mainIds, archived = false)
        appendChats(archiveIds, archived = true)
        // Put channels the user can post to at the top
        channels.sortByDescending { it.canPost }
        Result.success(channels)
    }

    private suspend fun checkCanPost(tdClient: TdlClient, supergroup: ChatTypeSupergroup): Boolean {
        if (!supergroup.isChannel) return true
        val sgRes = tdClient.getSupergroup(supergroupId = supergroup.supergroupId)
        if (sgRes !is TdlResult.Success) return true
        return when (val status = sgRes.result.status) {
            is ChatMemberStatusCreator -> true
            is ChatMemberStatusAdministrator -> status.rights.canPostMessages
            else -> false
        }
    }

    /**
     * Verifies that [chatId] exists in the signed-in Telegram account and the user
     * has permission to post messages/files to it. Returns the verified channel title.
     */
    suspend fun verifyTargetChannel(chatId: Long): Result<String> = withContext(Dispatchers.IO) {
        val tdClient = client ?: return@withContext Result.failure(
            IllegalStateException("Telegram client is not connected.")
        )
        if (_authState.value != TelegramAuthState.Ready) {
            return@withContext Result.failure(IllegalStateException("Telegram account is not signed in."))
        }
        if (chatId == 0L) {
            return@withContext Result.failure(IllegalStateException("No target channel selected."))
        }

        var chatRes = tdClient.getChat(chatId = chatId)
        if (chatRes is TdlResult.Failure) {
            // Load chats into TDLib cache and retry once
            runCatching { tdClient.loadChats(chatList = ChatListMain(), limit = 200) }
            runCatching { tdClient.loadChats(chatList = ChatListArchive(), limit = 200) }
            chatRes = tdClient.getChat(chatId = chatId)
        }

        if (chatRes is TdlResult.Failure) {
            return@withContext Result.failure(
                IllegalStateException(
                    "Channel ID $chatId not found in your Telegram account (${chatRes.message}). " +
                        "Open your channel in Telegram, send a quick message, then tap 'Load My Channels' in Setup."
                )
            )
        }

        val chat = (chatRes as TdlResult.Success).result
        val supergroup = chat.type as? ChatTypeSupergroup
        if (supergroup != null && supergroup.isChannel) {
            val canPost = checkCanPost(tdClient, supergroup)
            if (!canPost) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "Cannot post to \"${chat.title}\" — you are a subscriber, not an owner/admin with posting rights."
                    )
                )
            }
        }
        Result.success(chat.title)
    }

    /**
     * Sends a small confirmation message to [chatId] so the user can verify with 100% certainty
     * that uploads go directly to their exact personal channel.
     */
    suspend fun sendTestMessage(chatId: Long): Result<TestMessageReceipt> = withContext(Dispatchers.IO) {
        val verified = verifyTargetChannel(chatId)
        val title = verified.getOrElse { return@withContext Result.failure(it) }
        val tdClient = client ?: return@withContext Result.failure(IllegalStateException("Not connected"))

        val content = InputMessageText(
            text = FormattedText(
                text = "Tele Cloud verified! Your backed-up files will be uploaded to this channel.",
                entities = emptyArray()
            ),
            linkPreviewOptions = null,
            clearDraft = false
        )
        val sendRes = tdClient.sendMessage(chatId, null, null, null, null, content)
        if (sendRes is TdlResult.Failure) {
            return@withContext Result.failure(IllegalStateException("Test message failed: ${sendRes.message}"))
        }
        val pendingMsg = (sendRes as TdlResult.Success).result
        if (pendingMsg.sendingState == null) {
            return@withContext Result.success(TestMessageReceipt(title, pendingMsg.id))
        }
        if (pendingMsg.sendingState is MessageSendingStateFailed) {
            val err = (pendingMsg.sendingState as MessageSendingStateFailed).error
            return@withContext Result.failure(IllegalStateException("Test message failed (${err.code}): ${err.message}"))
        }

        val completion = registerOrPopCompletion(pendingMsg.id)
        val result = withTimeoutOrNull(20_000L) { completion.await() }
            ?: return@withContext Result.failure(
                IllegalStateException("Timed out waiting for Telegram server. Check that your Wi-Fi has internet access (no captive portal login pending).")
            )
        result.fold(
            onSuccess = { msgId -> Result.success(TestMessageReceipt(title, msgId)) },
            onFailure = { Result.failure(it) }
        )
    }

    private suspend fun registerOrPopCompletion(messageId: Long): CompletableDeferred<Result<Long>> {
        val deferred = CompletableDeferred<Result<Long>>()
        trackingMutex.withLock {
            val early = earlyMessageCompletions.remove(messageId)
            if (early != null) {
                deferred.complete(early)
            } else {
                pendingMessageCompletions[messageId] = deferred
            }
        }
        return deferred
    }

    /**
     * Deletes any leftover staging folders from interrupted or killed upload sessions.
     */
    fun cleanupOrphanedStagingFiles() {
        runCatching {
            val stagingRoot = File(context.cacheDir, "upload_staging")
            if (stagingRoot.exists()) {
                stagingRoot.listFiles()?.forEach { it.deleteRecursively() }
            }
        }
    }

    /**
     * Stages a [sourceUri] for TDLib upload (direct path for `file://`, cached copy for SAF `content://`),
     * distinguishing missing/deleted files from transient read failures.
     */
    suspend fun stageForUpload(sourceUri: Uri, fileName: String): StageResult = withContext(Dispatchers.IO) {
        if (sourceUri.scheme == "file") {
            val directFile = sourceUri.path?.let { File(it) }
            return@withContext when {
                directFile == null || !directFile.exists() ->
                    StageResult.Missing("File no longer exists on device")
                !directFile.canRead() ->
                    StageResult.Failed("File cannot be read")
                else ->
                    StageResult.Ready(StagedUploadFile(directFile.absolutePath, null))
            }
        }

        val docExists = runCatching { DocumentFile.fromSingleUri(context, sourceUri)?.exists() }.getOrNull()
        if (docExists == false) {
            return@withContext StageResult.Missing("File no longer exists on device")
        }

        val jobDir = File(File(context.cacheDir, "upload_staging"), "job_${UUID.randomUUID()}").apply {
            mkdirs()
        }
        val safeName = fileName.replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank { "file.bin" }
        val target = File(jobDir, safeName)

        try {
            val stream = context.contentResolver.openInputStream(sourceUri)
                ?: return@withContext StageResult.Missing("File no longer accessible or deleted")
            stream.use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            StageResult.Ready(StagedUploadFile(target.absolutePath, target))
        } catch (_: FileNotFoundException) {
            runCatching { jobDir.deleteRecursively() }
            StageResult.Missing("File no longer exists on device")
        } catch (t: Throwable) {
            runCatching { jobDir.deleteRecursively() }
            val stillExists = runCatching { DocumentFile.fromSingleUri(context, sourceUri)?.exists() }.getOrNull()
            if (stillExists == false) {
                StageResult.Missing("File no longer exists on device")
            } else {
                StageResult.Failed(t.message ?: "Could not read file from storage")
            }
        }
    }

    private fun deleteStagedTempFile(file: File?) {
        if (file == null) return
        runCatching {
            file.delete()
            file.parentFile?.let { parent ->
                if (parent.name.startsWith("job_")) parent.deleteRecursively()
            }
        }
    }

    /**
     * Uploads a single file (photo, video, or document up to 2 GB / 4 GB) to [chatId].
     * Monitors [shouldContinue] every second and enforces a stall timeout so uploads never
     * hang indefinitely or silently fail in a loop.
     */
    suspend fun uploadFile(
        chatId: Long,
        sourceUri: Uri,
        fileName: String,
        mimeType: String,
        sendAsOriginalDocument: Boolean,
        shouldContinue: () -> Boolean,
        onProgress: suspend (uploadedBytes: Long, totalBytes: Long) -> Unit,
        preStaged: StagedUploadFile? = null
    ): FileUploadResult = withContext(Dispatchers.IO) {
        val tdClient = client
        if (tdClient == null) {
            deleteStagedTempFile(preStaged?.tempFile)
            return@withContext FileUploadResult.FatalError("Telegram client not initialized")
        }

        if (_authState.value != TelegramAuthState.Ready) {
            deleteStagedTempFile(preStaged?.tempFile)
            return@withContext FileUploadResult.FatalError("Telegram account is not signed in")
        }

        if (!shouldContinue()) {
            deleteStagedTempFile(preStaged?.tempFile)
            return@withContext FileUploadResult.PausedWrongWifi
        }

        val staged = if (preStaged != null) {
            preStaged
        } else {
            when (val stageRes = stageForUpload(sourceUri, fileName)) {
                is StageResult.Ready -> stageRes.staged
                is StageResult.Missing -> return@withContext FileUploadResult.FileMissing(stageRes.reason)
                is StageResult.Failed -> return@withContext FileUploadResult.FileFailure(stageRes.reason)
            }
        }
        val tempStagingFile: File? = staged.tempFile
        val localPath: String = staged.localPath

        var tempMessageId: Long? = null
        var trackedFileId: Int? = null
        val lastActivityAt = AtomicLong(System.currentTimeMillis())
        val lastUploadedBytes = AtomicLong(0L)

        val wrappedProgress: suspend (Long, Long) -> Unit = { uploaded, total ->
            if (uploaded > lastUploadedBytes.get()) {
                lastUploadedBytes.set(uploaded)
                lastActivityAt.set(System.currentTimeMillis())
            }
            onProgress(uploaded, total)
        }

        try {
            if (!shouldContinue()) {
                return@withContext FileUploadResult.PausedWrongWifi
            }

            val inputContent = buildInputMessageContent(
                localPath = localPath,
                mimeType = mimeType,
                fileName = fileName,
                sendAsOriginalDocument = sendAsOriginalDocument
            )

            trackingMutex.withLock {
                progressByPath[localPath] = wrappedProgress
            }

            val sendRes = tdClient.sendMessage(
                chatId,
                null,
                null,
                null,
                null,
                inputContent
            )

            if (sendRes is TdlResult.Failure) {
                return@withContext classifyError(sendRes.code, sendRes.message)
            }

            val pendingMsg = (sendRes as TdlResult.Success).result
            tempMessageId = pendingMsg.id

            // Register fileId progress callback too in case TDLib reports a normalized path
            trackedFileId = extractFileId(pendingMsg.content)
            if (trackedFileId != null) {
                trackingMutex.withLock {
                    progressByFileId[trackedFileId] = wrappedProgress
                }
            }

            // Handle instant completion/failure before awaiting updates
            when (val sendingState = pendingMsg.sendingState) {
                null -> return@withContext FileUploadResult.Success(pendingMsg.id)
                is MessageSendingStateFailed -> {
                    return@withContext classifyError(
                        sendingState.error.code,
                        sendingState.error.message
                    )
                }
                else -> Unit
            }

            val completion = registerOrPopCompletion(pendingMsg.id)

            // Guard job: watches Wi-Fi SSID/trust and stalls (45s without any uploaded bytes)
            val guardJob = launch {
                while (isActive && !completion.isCompleted) {
                    delay(1000L)
                    if (!shouldContinue()) {
                        cancelPendingMessage(tdClient, chatId, pendingMsg.id)
                        completion.complete(Result.failure(WifiDisconnectedException()))
                        break
                    }
                    if (System.currentTimeMillis() - lastActivityAt.get() > 45_000L) {
                        cancelPendingMessage(tdClient, chatId, pendingMsg.id)
                        completion.complete(
                            Result.failure(
                                UploadStalledException(
                                    "Upload stalled at 0 B/s for 45 seconds. Check that your Wi-Fi has active internet (sign in to captive portal if required)."
                                )
                            )
                        )
                        break
                    }
                }
            }

            val finalResult = try {
                completion.await()
            } catch (ce: CancellationException) {
                withContext(NonCancellable) {
                    cancelPendingMessage(tdClient, chatId, pendingMsg.id)
                }
                throw ce
            } finally {
                guardJob.cancel()
            }

            return@withContext finalResult.fold(
                onSuccess = { serverMsgId -> FileUploadResult.Success(serverMsgId) },
                onFailure = { err ->
                    when (err) {
                        is WifiDisconnectedException -> FileUploadResult.PausedWrongWifi
                        is UploadStalledException -> FileUploadResult.NetworkStalled(err.message ?: "Upload stalled")
                        is TdSendException -> classifyError(err.code, err.message ?: "Upload failed")
                        else -> FileUploadResult.FileFailure(err.message ?: "Upload failed")
                    }
                }
            )
        } finally {
            withContext(NonCancellable) {
                trackingMutex.withLock {
                    progressByPath.remove(localPath)
                    trackedFileId?.let { progressByFileId.remove(it) }
                    tempMessageId?.let { pendingMessageCompletions.remove(it) }
                }
                deleteStagedTempFile(tempStagingFile)
            }
        }
    }

    private suspend fun cancelPendingMessage(tdClient: TdlClient, chatId: Long, messageId: Long) {
        runCatching {
            tdClient.deleteMessages(
                chatId = chatId,
                messageIds = longArrayOf(messageId),
                revoke = true
            )
        }
    }

    private fun extractFileId(content: Any?): Int? {
        return when (content) {
            is MessageDocument -> content.document.document.id
            is MessageVideo -> content.video.video.id
            is MessagePhoto -> content.photo.sizes.lastOrNull()?.photo?.id
            else -> null
        }
    }

    private fun classifyError(code: Int, message: String): FileUploadResult {
        val lower = message.lowercase(Locale.US)
        // FloodWait / rate limiting
        if (code == 429 || lower.contains("too many requests") || lower.contains("flood_wait")) {
            val match = Regex("retry after (\\d+)", RegexOption.IGNORE_CASE).find(message)
            val waitSec = match?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(3, 300) ?: 15
            return FileUploadResult.RateLimited(waitSec)
        }
        // Fatal channel / auth / permission errors -> stop whole sync batch immediately
        val isFatal = code == 401 || code == 403 ||
            lower.contains("chat not found") ||
            lower.contains("chat_write_forbidden") ||
            lower.contains("channel_private") ||
            lower.contains("have no write access") ||
            lower.contains("not enough rights") ||
            lower.contains("user_deactivated") ||
            lower.contains("auth_key")
        return if (isFatal) {
            FileUploadResult.FatalError("Telegram rejected upload ($code): $message")
        } else {
            FileUploadResult.FileFailure("Error $code: $message")
        }
    }

    private fun buildInputMessageContent(
        localPath: String,
        mimeType: String,
        fileName: String,
        sendAsOriginalDocument: Boolean
    ): InputMessageContent {
        val inputFile = InputFileLocal(path = localPath)
        val caption = FormattedText(text = fileName, entities = emptyArray())
        val file = File(localPath)
        val fileSize = file.length()
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)

        if (sendAsOriginalDocument) {
            return InputMessageDocument(
                document = InputDocument(
                    document = inputFile,
                    thumbnail = null,
                    disableContentTypeDetection = false
                ),
                caption = caption
            )
        }

        // Smart Media Preview mode:
        // - Standard viewable photos (<= 10 MB, valid dimensions & non-extreme aspect ratio) -> Inline Photo
        // - Streamable MP4/MOV videos -> Inline Video with real duration & dimensions
        // - PDFs, ZIPs, RAW/HEIC/GIF/SVG, >10 MB photos, ultra-tall screenshots, MKV/AVI -> Clean File
        val isPreviewablePhoto = (ext in setOf("jpg", "jpeg", "png", "webp") ||
            mimeType in setOf("image/jpeg", "image/png", "image/webp")) &&
            fileSize in 1L..(10L * 1024L * 1024L)

        if (isPreviewablePhoto) {
            val dims = readPhotoDimensions(localPath)
            if (dims != null) {
                val (w, h) = dims
                val aspect = maxOf(w, h).toDouble() / minOf(w, h).coerceAtLeast(1).toDouble()
                if (w > 0 && h > 0 && (w + h) <= 10_000 && aspect <= 18.0) {
                    return InputMessagePhoto(
                        photo = InputPhoto(
                            photo = inputFile,
                            thumbnail = null,
                            video = null,
                            addedStickerFileIds = intArrayOf(),
                            width = w,
                            height = h
                        ),
                        caption = caption,
                        showCaptionAboveMedia = false,
                        selfDestructType = null,
                        hasSpoiler = false
                    )
                }
            }
        }

        val isPreviewableVideo = ext in setOf("mp4", "mov", "m4v") ||
            mimeType in setOf("video/mp4", "video/quicktime")

        if (isPreviewableVideo) {
            val meta = readVideoMetadata(localPath)
            return InputMessageVideo(
                video = InputVideo(
                    video = inputFile,
                    thumbnail = null,
                    cover = null,
                    startTimestamp = 0,
                    addedStickerFileIds = intArrayOf(),
                    duration = meta.durationSec,
                    width = meta.width,
                    height = meta.height,
                    supportsStreaming = true
                ),
                caption = caption,
                showCaptionAboveMedia = false,
                selfDestructType = null,
                hasSpoiler = false
            )
        }

        return InputMessageDocument(
            document = InputDocument(
                document = inputFile,
                thumbnail = null,
                disableContentTypeDetection = false
            ),
            caption = caption
        )
    }

    private fun readPhotoDimensions(path: String): Pair<Int, Int>? {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            var w = opts.outWidth
            var h = opts.outHeight
            if (w <= 0 || h <= 0) return null
            val orient = runCatching {
                ExifInterface(path).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            if (orient == ExifInterface.ORIENTATION_ROTATE_90 ||
                orient == ExifInterface.ORIENTATION_ROTATE_270 ||
                orient == ExifInterface.ORIENTATION_TRANSPOSE ||
                orient == ExifInterface.ORIENTATION_TRANSVERSE
            ) {
                val tmp = w
                w = h
                h = tmp
            }
            w to h
        }.getOrNull()
    }

    private data class VideoMeta(val durationSec: Int = 0, val width: Int = 0, val height: Int = 0)

    private fun readVideoMetadata(path: String): VideoMeta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            var w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) {
                val tmp = w
                w = h
                h = tmp
            }
            VideoMeta(
                durationSec = ((durMs + 500L) / 1000L).toInt().coerceAtLeast(0),
                width = w,
                height = h
            )
        } catch (_: Throwable) {
            VideoMeta()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private class WifiDisconnectedException : Exception("Disconnected from target Wi-Fi")
    private class UploadStalledException(message: String) : Exception(message)
    private class TdSendException(val code: Int, message: String) : Exception(message)
}
