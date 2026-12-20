package com.telesync.wifi.scanner

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import com.telesync.wifi.data.db.UploadItemDao
import com.telesync.wifi.data.db.UploadItemEntity
import com.telesync.wifi.data.db.UploadSource
import com.telesync.wifi.data.db.UploadStatus
import com.telesync.wifi.data.db.WatchedFolderDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Fast, batched folder scanner for both direct filesystem (`file://`) folders
 * and Storage Access Framework (`content://`) folders.
 * Uses content-based deduplication (`name|size|lastModified`) so the same file
 * is never uploaded twice even across overlapping folders.
 */
class FolderScanner(
    private val context: Context,
    private val uploadItemDao: UploadItemDao,
    private val watchedFolderDao: WatchedFolderDao
) {
    companion object {
        // Telegram standard limit is 2 GB (2,000 MiB). Telegram Premium supports up to 4 GB.
        const val MAX_FILE_SIZE_BYTES: Long = 2_000L * 1024L * 1024L
        private const val BATCH_SIZE = 200
        private val IGNORED_PREFIXES = listOf(".", ".pending-", ".trashed-")
        private val IGNORED_DIR_NAMES = setOf("Android", ".thumbnails", ".Statuses", "cache", "Cache")
    }

    suspend fun scanAllWatchedFolders(
        minLastModified: Long = 0L,
        skipIfScannedWithinMs: Long = 0L,
        folderIds: Set<Long>? = null,
        onFolderProgress: ((folderName: String, discoveredSoFar: Int) -> Unit)? = null
    ): Int = withContext(Dispatchers.IO) {
        val folders = watchedFolderDao.getEnabledFolders().filter { folderIds == null || it.id in folderIds }
        if (folders.isEmpty()) return@withContext 0

        val now = System.currentTimeMillis()
        val foldersToScan = if (skipIfScannedWithinMs > 0L) {
            folders.filter { folder ->
                val last = folder.lastScannedAt ?: 0L
                (now - last) >= skipIfScannedWithinMs
            }
        } else {
            folders
        }
        if (foldersToScan.isEmpty()) return@withContext 0

        val knownFingerprints: MutableSet<String> = ConcurrentHashMap.newKeySet<String>().apply {
            addAll(uploadItemDao.getAllFingerprints())
        }
        val newlyQueued = AtomicInteger(0)

        suspend fun scanSingleFolder(folder: com.telesync.wifi.data.db.WatchedFolderEntity) {
            currentCoroutineContext().ensureActive()
            onFolderProgress?.invoke(folder.displayName, newlyQueued.get())
            val batch = ArrayList<UploadItemEntity>(BATCH_SIZE)

            suspend fun flushBatch() {
                if (batch.isEmpty()) return
                val inserted = uploadItemDao.insertAllIgnore(batch)
                val count = inserted.count { it != -1L }
                if (count > 0) newlyQueued.addAndGet(count)
                batch.clear()
            }

            val directFile = resolveToReadableFileDir(folder.treeUriString)
            if (directFile != null) {
                scanFileDirectory(
                    dir = directFile,
                    folderLabel = folder.displayName,
                    recursive = folder.includeSubfolders,
                    minLastModified = minLastModified,
                    knownFingerprints = knownFingerprints,
                    batch = batch,
                    flush = ::flushBatch
                )
                flushBatch()
                watchedFolderDao.updateLastScanned(folder.id)
            } else {
                val treeUri = Uri.parse(folder.treeUriString)
                val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
                    ?: return
                scanSafDirectoryBulk(
                    treeUri = treeUri,
                    parentDocId = rootDocId,
                    folderLabel = folder.displayName,
                    recursive = folder.includeSubfolders,
                    minLastModified = minLastModified,
                    knownFingerprints = knownFingerprints,
                    batch = batch,
                    flush = ::flushBatch
                )
                flushBatch()
                watchedFolderDao.updateLastScanned(folder.id)
            }
        }

        if (foldersToScan.size == 1) {
            scanSingleFolder(foldersToScan.first())
        } else {
            val folderSemaphore = Semaphore(3)
            coroutineScope {
                foldersToScan.map { folder ->
                    async {
                        folderSemaphore.withPermit {
                            scanSingleFolder(folder)
                        }
                    }
                }.awaitAll()
            }
        }
        newlyQueued.get()
    }

    /**
     * Resolves file:// URIs to a direct java.io.File directory if readable.
     * Play Store build uses Android SAF (Storage Access Framework) bulk single-cursor queries
     * without requiring MANAGE_EXTERNAL_STORAGE.
     */
    private fun resolveToReadableFileDir(treeUriString: String): File? {
        if (!treeUriString.startsWith("file://")) return null
        val path = Uri.parse(treeUriString).path ?: return null
        val dir = File(path)
        return if (dir.exists() && dir.isDirectory && dir.canRead()) dir else null
    }

    private suspend fun scanFileDirectory(
        dir: File,
        folderLabel: String,
        recursive: Boolean,
        minLastModified: Long,
        knownFingerprints: MutableSet<String>,
        batch: MutableList<UploadItemEntity>,
        flush: suspend () -> Unit
    ) {
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        for (child in children) {
            currentCoroutineContext().ensureActive()
            val name = child.name
            if (IGNORED_PREFIXES.any { name.startsWith(it) }) continue

            if (child.isDirectory) {
                if (recursive && name !in IGNORED_DIR_NAMES) {
                    scanFileDirectory(
                        dir = child,
                        folderLabel = folderLabel,
                        recursive = true,
                        minLastModified = minLastModified,
                        knownFingerprints = knownFingerprints,
                        batch = batch,
                        flush = flush
                    )
                }
            } else if (child.isFile && child.canRead()) {
                val size = child.length()
                if (size <= 0L || size > MAX_FILE_SIZE_BYTES) continue

                val lastMod = child.lastModified()
                if (minLastModified > 0L && lastMod > 0L && lastMod < minLastModified) continue

                val fingerprint = buildFingerprint(name, size, lastMod)
                if (knownFingerprints.add(fingerprint)) {
                    batch.add(
                        UploadItemEntity(
                            uriString = Uri.fromFile(child).toString(),
                            displayName = name,
                            mimeType = guessMimeType(name),
                            sizeBytes = size,
                            lastModified = lastMod,
                            fingerprint = fingerprint,
                            source = UploadSource.AUTO_FOLDER,
                            folderName = folderLabel,
                            status = UploadStatus.QUEUED
                        )
                    )
                    if (batch.size >= BATCH_SIZE) {
                        flush()
                    }
                }
            }
        }
    }

    /**
     * Fast bulk SAF folder scan: fetches all child columns in ONE single ContentResolver query
     * per directory instead of 6 separate DocumentFile Binder IPC calls per file.
     */
    private suspend fun scanSafDirectoryBulk(
        treeUri: Uri,
        parentDocId: String,
        folderLabel: String,
        recursive: Boolean,
        minLastModified: Long,
        knownFingerprints: MutableSet<String>,
        batch: MutableList<UploadItemEntity>,
        flush: suspend () -> Unit
    ) {
        currentCoroutineContext().ensureActive()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val subDirIds = mutableListOf<String>()

        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    if (idIdx < 0 || nameIdx < 0) continue
                    val docId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    if (IGNORED_PREFIXES.any { name.startsWith(it) }) continue

                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (recursive && name !in IGNORED_DIR_NAMES) {
                            subDirIds.add(docId)
                        }
                        continue
                    }

                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    if (size <= 0L || size > MAX_FILE_SIZE_BYTES) continue

                    val lastMod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    if (minLastModified > 0L && lastMod > 0L && lastMod < minLastModified) continue

                    val fingerprint = buildFingerprint(name, size, lastMod)
                    if (knownFingerprints.add(fingerprint)) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        batch.add(
                            UploadItemEntity(
                                uriString = docUri.toString(),
                                displayName = name,
                                mimeType = mime?.takeIf { it.isNotBlank() } ?: guessMimeType(name),
                                sizeBytes = size,
                                lastModified = lastMod,
                                fingerprint = fingerprint,
                                source = UploadSource.AUTO_FOLDER,
                                folderName = folderLabel,
                                status = UploadStatus.QUEUED
                            )
                        )
                        if (batch.size >= BATCH_SIZE) {
                            flush()
                        }
                    }
                }
            }
        }

        for (subId in subDirIds) {
            scanSafDirectoryBulk(
                treeUri = treeUri,
                parentDocId = subId,
                folderLabel = folderLabel,
                recursive = true,
                minLastModified = minLastModified,
                knownFingerprints = knownFingerprints,
                batch = batch,
                flush = flush
            )
        }
    }

    data class Pick(val uri: Uri, val name: String, val size: Long, val unknownPath: Boolean)

    suspend fun preview(uris: List<Uri>, downloads: Boolean, maxBytes: Long) = withContext(Dispatchers.IO) {
        val seen = uploadItemDao.getAllFingerprints().toHashSet()
        uris.distinct().mapNotNull { uri ->
            currentCoroutineContext().ensureActive()
            if (uri.scheme != "content") return@mapNotNull null
            try {
                val path = if (uri.authority == "com.android.externalstorage.documents")
                    DocumentsContract.getDocumentId(uri).substringAfter(':') else null
                if (downloads && path != null && !path.substringBeforeLast('/', "").equals("Download", true))
                    return@mapNotNull null
                val meta = readUriMetadata(uri) ?: return@mapNotNull null
                if (meta.mimeType == DocumentsContract.Document.MIME_TYPE_DIR || meta.sizeBytes !in 1..maxBytes ||
                    !seen.add(buildFingerprint(meta.displayName, meta.sizeBytes, meta.lastModified))) null
                else Pick(uri, meta.displayName, meta.sizeBytes, downloads && path == null)
            } catch (_: RuntimeException) {
                currentCoroutineContext().ensureActive()
                null
            }
        }
    }
    suspend fun enqueueManualUris(uris: List<Uri>, maxBytes: Long = MAX_FILE_SIZE_BYTES): Int = withContext(Dispatchers.IO) {
        val seen = uploadItemDao.getAllFingerprints().toHashSet()
        // Keep headroom for persisted folder grants on older Android versions.
        var grants = context.contentResolver.persistedUriPermissions.size
        var added = 0
        for (uri in uris) {
            currentCoroutineContext().ensureActive()
            val meta = runCatching { readUriMetadata(uri) }.getOrNull() ?: continue
            if (meta.sizeBytes !in 1..maxBytes || meta.mimeType == DocumentsContract.Document.MIME_TYPE_DIR) continue
            val fingerprint = buildFingerprint(meta.displayName, meta.sizeBytes, meta.lastModified)
            if (!seen.add(fingerprint)) continue
            val persisted = grants < 100 && runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                grants++
                true
            }.getOrDefault(false)

            // Temporary share-sheet URIs (ACTION_SEND) expire when the Activity closes;
            // copy them into app-private storage while read permission is still active.
            var persistedCopyDir: File? = null
            val resolvedUriString: String = if (!persisted && uri.scheme != "file") {
                val copied = copyManualShareUri(uri, meta.displayName) ?: continue
                persistedCopyDir = copied.parentFile
                Uri.fromFile(copied).toString()
            } else {
                uri.toString()
            }

            val insertedId = uploadItemDao.insertIgnore(
                UploadItemEntity(
                    uriString = resolvedUriString,
                    displayName = meta.displayName,
                    mimeType = meta.mimeType,
                    sizeBytes = meta.sizeBytes,
                    lastModified = meta.lastModified,
                    fingerprint = fingerprint,
                    source = UploadSource.MANUAL,
                    folderName = "Manual Queue",
                    status = UploadStatus.QUEUED
                )
            )
            if (insertedId != -1L) {
                added++
            } else {
                persistedCopyDir?.let { runCatching { it.deleteRecursively() } }
            }
        }
        added
    }

    private fun copyManualShareUri(uri: Uri, originalName: String): File? {
        return runCatching {
            val shareDir = File(File(context.filesDir, "manual_uploads"), "share_${UUID.randomUUID()}").apply {
                mkdirs()
            }
            val safeName = originalName.replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank { "shared_file" }
            val target = File(shareDir, safeName)
            val stream = context.contentResolver.openInputStream(uri) ?: run {
                shareDir.deleteRecursively()
                return null
            }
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
            target
        }.getOrNull()
    }

    private data class UriMeta(
        val displayName: String,
        val sizeBytes: Long,
        val mimeType: String,
        val lastModified: Long
    )

    private fun readUriMetadata(uri: Uri): UriMeta? {
        var name: String? = null
        var size = -1L

        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
            }
        }

        val docFile = DocumentFile.fromSingleUri(context, uri)
        val resolvedName = name ?: docFile?.name ?: "file_${System.currentTimeMillis()}"
        val resolvedSize = if (size > 0L) size else (docFile?.length() ?: 0L)
        val resolvedMime = context.contentResolver.getType(uri)
            ?: docFile?.type
            ?: guessMimeType(resolvedName)
        val lastModified = docFile?.lastModified() ?: System.currentTimeMillis()

        return UriMeta(
            displayName = resolvedName,
            sizeBytes = resolvedSize,
            mimeType = resolvedMime,
            lastModified = lastModified
        )
    }

    private fun buildFingerprint(displayName: String, sizeBytes: Long, lastModified: Long): String {
        return "$displayName|$sizeBytes|$lastModified"
    }

    private fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isBlank()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }
}
