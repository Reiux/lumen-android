package com.reiux.lumen.data.repository

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.runtime.Immutable
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.util.FileHasher
import com.reiux.lumen.util.FolderFilterMatcher
import com.reiux.lumen.util.FolderWatcherManager
import com.reiux.lumen.util.LumenLogger
import com.reiux.lumen.util.MediaFileReader
import com.reiux.lumen.util.ScanProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import kotlin.coroutines.coroutineContext

@Immutable
data class ReclaimCandidate(
    val filePath: String,
    val fileName: String,
    val folderDisplayName: String,
    val fileSize: Long,
    val mediaStoreUri: Uri?
)

@Immutable
data class ReclaimFolderSummary(
    val folderDisplayName: String,
    val itemCount: Int,
    val totalBytes: Long
)

@Immutable
data class ReclaimScanResult(
    val candidates: List<ReclaimCandidate> = emptyList(),
    val folderSummaries: List<ReclaimFolderSummary> = emptyList(),
    val totalBytes: Long = 0L,
    val skippedUnverifiedCount: Int = 0,
    val skippedActiveQueueCount: Int = 0,
    val skippedCrossAccountCount: Int = 0
) {
    val trashableCandidates: List<ReclaimCandidate>
        get() = candidates.filter { it.mediaStoreUri != null }

    val trashableUris: List<Uri>
        get() = trashableCandidates.mapNotNull { it.mediaStoreUri }

    val trashableTotalBytes: Long
        get() = trashableCandidates.sumOf { it.fileSize }

    fun withoutTrashedPaths(trashedPaths: Set<String>): ReclaimScanResult {
        val remaining = candidates.filterNot { it.filePath in trashedPaths }
        val summaries = remaining.groupBy { it.folderDisplayName }
            .map { (name, items) -> ReclaimFolderSummary(name, items.size, items.sumOf { it.fileSize }) }
            .sortedByDescending { it.totalBytes }
        return copy(
            candidates = remaining,
            folderSummaries = summaries,
            totalBytes = remaining.sumOf { it.fileSize }
        )
    }
}

@Immutable
data class FreeUpSpaceUiState(
    val isScanning: Boolean = false,
    val hasAccount: Boolean = true,
    val scanResult: ReclaimScanResult? = null
)

internal data class ReclaimGuardInput(
    val file: File,
    val accountEmail: String,
    val stagingDirCanonicalPrefix: String,
    val activeQueueCanonicalPaths: Set<String>,
    val otherAccountEnabledFolders: List<BackupFolder>
)

enum class ReclaimRejectReason {
    INVALID_OR_SYMLINK,
    DISALLOWED_PATH,
    STAGING_PATH,
    ACTIVE_IN_QUEUE,
    SHARED_WITH_OTHER_ACCOUNT
}

private class ReclaimScanCollector(
    val accountEmail: String,
    val stagingPrefix: String,
    val activeQueuePaths: Set<String>,
    val otherAccountFolders: List<BackupFolder>
) {
    val candidates = mutableListOf<ReclaimCandidate>()
    val seenPaths = HashSet<String>()
    var skippedUnverified = 0
    var skippedQueue = 0
    var skippedCrossAccount = 0
}

class SpaceReclamationManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val hashCache: UploadHashCache
) {
    suspend fun scanReclaimableFiles(
        accountEmail: String,
        activeQueueCanonicalPaths: Set<String>
    ): ReclaimScanResult = withContext(Dispatchers.IO) {
        val allFolders = settingsRepository.getAllFolders()
        val accountFolders = allFolders.filter {
            it.enabled && it.accountEmail.equals(accountEmail, ignoreCase = true)
        }
        if (accountFolders.isEmpty()) return@withContext ReclaimScanResult()

        val collector = ReclaimScanCollector(
            accountEmail = accountEmail,
            stagingPrefix = canonicalStagingPrefix(context),
            activeQueuePaths = activeQueueCanonicalPaths,
            otherAccountFolders = allFolders.filter {
                it.enabled && !it.accountEmail.equals(accountEmail, ignoreCase = true)
            }
        )
        for (folder in accountFolders) {
            coroutineContext.ensureActive()
            scanSingleFolder(folder, collector)
        }
        buildScanResult(collector)
    }

    /** Re-verifies safety guards, live size + SHA-1 hash cache, and MediaStore URI right before trashing. */
    suspend fun reverifyBatchBeforeTrash(
        accountEmail: String,
        batch: List<ReclaimCandidate>,
        activeQueueCanonicalPaths: Set<String>
    ): List<ReclaimCandidate> = withContext(Dispatchers.IO) {
        val stagingPrefix = canonicalStagingPrefix(context)
        val otherAccountFolders = settingsRepository.getAllFolders().filter {
            it.enabled && !it.accountEmail.equals(accountEmail, ignoreCase = true)
        }
        val verified = mutableListOf<ReclaimCandidate>()
        for (candidate in batch) {
            coroutineContext.ensureActive()
            val file = File(candidate.filePath)
            val reject = evaluateSafetyGuard(
                ReclaimGuardInput(file, accountEmail, stagingPrefix, activeQueueCanonicalPaths, otherAccountFolders)
            )
            if (reject != null) continue
            val currentSize = file.length()
            if (currentSize <= 0L || currentSize != candidate.fileSize) continue
            if (!verifyFileBackedUp(accountEmail, file, currentSize)) continue
            val freshUri = resolveMediaStoreUri(context, file, currentSize) ?: continue
            verified.add(candidate.copy(fileSize = currentSize, mediaStoreUri = freshUri))
        }
        verified
    }

    private suspend fun scanSingleFolder(folder: BackupFolder, collector: ReclaimScanCollector) {
        var progress = ScanProgress(0, 0, folder.displayName)
        MediaFileReader.scanMediaFilesIncremental(context, listOf(folder)).collect { progress = it }

        for (scanned in progress.scannedFiles) {
            coroutineContext.ensureActive()
            if (!collector.seenPaths.add(PostBackupCleaner.canonicalize(scanned.file))) continue

            val reject = evaluateSafetyGuard(
                ReclaimGuardInput(
                    file = scanned.file,
                    accountEmail = collector.accountEmail,
                    stagingDirCanonicalPrefix = collector.stagingPrefix,
                    activeQueueCanonicalPaths = collector.activeQueuePaths,
                    otherAccountEnabledFolders = collector.otherAccountFolders
                )
            )
            if (reject != null) {
                recordRejection(reject, collector)
                continue
            }
            val currentSize = scanned.file.length()
            if (currentSize <= 0L || !verifyFileBackedUp(collector.accountEmail, scanned.file, currentSize)) {
                collector.skippedUnverified++
                continue
            }
            collector.candidates.add(
                ReclaimCandidate(
                    filePath = scanned.file.absolutePath,
                    fileName = scanned.file.name,
                    folderDisplayName = folder.displayName,
                    fileSize = currentSize,
                    mediaStoreUri = resolveMediaStoreUri(context, scanned.file, currentSize)
                )
            )
        }
    }

    private fun recordRejection(reject: ReclaimRejectReason, collector: ReclaimScanCollector) {
        when (reject) {
            ReclaimRejectReason.ACTIVE_IN_QUEUE -> collector.skippedQueue++
            ReclaimRejectReason.SHARED_WITH_OTHER_ACCOUNT -> collector.skippedCrossAccount++
            else -> Unit
        }
    }

    private fun buildScanResult(collector: ReclaimScanCollector): ReclaimScanResult {
        val summaries = collector.candidates.groupBy { it.folderDisplayName }
            .map { (name, items) -> ReclaimFolderSummary(name, items.size, items.sumOf { it.fileSize }) }
            .sortedByDescending { it.totalBytes }
        return ReclaimScanResult(
            candidates = collector.candidates,
            folderSummaries = summaries,
            totalBytes = collector.candidates.sumOf { it.fileSize },
            skippedUnverifiedCount = collector.skippedUnverified,
            skippedActiveQueueCount = collector.skippedQueue,
            skippedCrossAccountCount = collector.skippedCrossAccount
        )
    }

    private suspend fun verifyFileBackedUp(accountEmail: String, file: File, expectedSize: Long): Boolean {
        return try {
            val sha1 = FileHasher.calculateSha1(file)
            file.length() == expectedSize && hashCache.hasExactMatch(accountEmail, sha1.base64, expectedSize)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            LumenLogger.w("Reclaim") { "Skipping ${file.name} during reclaim verification: ${e.message}" }
            false
        }
    }

    companion object {
        internal fun evaluateSafetyGuard(input: ReclaimGuardInput): ReclaimRejectReason? {
            val file = input.file
            if (!file.exists() || !file.isFile || file.length() <= 0L) {
                return ReclaimRejectReason.INVALID_OR_SYMLINK
            }
            val isSymlink = try {
                Files.isSymbolicLink(file.toPath())
            } catch (_: Exception) {
                true
            }
            if (isSymlink) return ReclaimRejectReason.INVALID_OR_SYMLINK

            val canonical = PostBackupCleaner.canonicalize(file)
            val cleanStaging = input.stagingDirCanonicalPrefix.replace('\\', '/').trimEnd('/')
            if (cleanStaging.isNotEmpty() &&
                (canonical == cleanStaging || canonical.startsWith("$cleanStaging/"))
            ) {
                return ReclaimRejectReason.STAGING_PATH
            }
            if (canonical.contains("/cache/staging/")) return ReclaimRejectReason.STAGING_PATH
            if (PostBackupCleaner.isDisallowedSystemOrPrivatePath(canonical)) {
                return ReclaimRejectReason.DISALLOWED_PATH
            }
            if (canonical in input.activeQueueCanonicalPaths) return ReclaimRejectReason.ACTIVE_IN_QUEUE

            val sharedWithOther = input.otherAccountEnabledFolders.any { other ->
                FolderWatcherManager.isPathMatchingFolder(file.absolutePath, other)
            }
            if (sharedWithOther) return ReclaimRejectReason.SHARED_WITH_OTHER_ACCOUNT
            return null
        }

        private fun canonicalStagingPrefix(context: Context): String {
            val stagingDir = File(context.cacheDir, "staging")
            return PostBackupCleaner.canonicalize(stagingDir).trimEnd('/') + "/"
        }

        private fun resolveMediaStoreUri(context: Context, file: File, expectedSize: Long): Uri? {
            val canonicalTarget = PostBackupCleaner.canonicalize(file)
            val isVideo = FolderFilterMatcher.inferMediaType(file.name) == "VIDEO"
            val collection = if (isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DATA,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.IS_PENDING
                )
            } else {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DATA,
                    MediaStore.MediaColumns.SIZE
                )
            }
            val selection = "${MediaStore.MediaColumns.DATA} = ? OR ${MediaStore.MediaColumns.DATA} = ?"
            val args = arrayOf(canonicalTarget, file.absolutePath)
            return try {
                context.contentResolver.query(collection, projection, selection, args, null)?.use { cursor ->
                    extractVerifiedUniqueUri(cursor, collection, canonicalTarget, expectedSize)
                }
            } catch (_: Exception) {
                null
            }
        }

        private fun extractVerifiedUniqueUri(
            cursor: android.database.Cursor,
            collection: Uri,
            canonicalTarget: String,
            expectedSize: Long
        ): Uri? {
            var matched: Uri? = null
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val rowData = cursor.getString(1) ?: continue
                val rowSize = cursor.getLong(2)
                val isPending = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && cursor.columnCount > 3 && cursor.getInt(3) != 0
                if (isPending || rowSize != expectedSize) continue
                if (PostBackupCleaner.canonicalize(File(rowData)) != canonicalTarget) continue
                if (matched != null) return null
                matched = ContentUris.withAppendedId(collection, id)
            }
            return matched
        }
    }
}
