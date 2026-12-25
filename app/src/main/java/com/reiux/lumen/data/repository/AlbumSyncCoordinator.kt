package com.reiux.lumen.data.repository

import android.content.Context
import com.reiux.lumen.data.model.AlbumTargetMode
import com.reiux.lumen.data.model.AuthFailureKind
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.UploadItem
import com.reiux.lumen.data.network.GoogleAuthClient
import com.reiux.lumen.data.network.GooglePhotosClient
import com.reiux.lumen.util.AuthFailureException
import com.reiux.lumen.util.FolderWatcherManager
import com.reiux.lumen.util.LogLevel
import com.reiux.lumen.util.LumenLogger
import com.reiux.lumen.util.MediaFileReader
import com.reiux.lumen.util.ScanProgress
import com.reiux.lumen.util.Sha1Result
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

internal class AlbumSyncCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settingsRepository: SettingsRepository,
    private val accountRepository: AccountRepository?,
    private val authClient: GoogleAuthClient,
    private val photosClient: GooglePhotosClient,
    private val hashCache: UploadHashCache,
    private val isInternetAvailable: () -> Boolean,
    private val calculateSha1: suspend (File) -> Sha1Result,
    private val getAccountBlock: (String) -> Any?,
    private val triggerAccountBlock: (email: String, kind: AuthFailureKind, rawDetail: String?, retryAfterSec: Long?) -> Unit,
    private val findRemoteMediaByHashWithRateLimit: suspend (
        tokenProvider: suspend () -> String,
        bearerToken: String,
        accountEmail: String,
        sha1Bytes: ByteArray,
        opId: String,
        onNetworkError: (Exception) -> Unit
    ) -> String?,
    private val onStopQueueItemsForMissingAlbum: (accountEmail: String, rawTitle: String) -> Unit
) {
    private val _albumSyncState = MutableStateFlow<AlbumSyncState>(AlbumSyncState.Idle)
    val albumSyncState: StateFlow<AlbumSyncState> = _albumSyncState.asStateFlow()

    private val albumCreationLocks = ConcurrentHashMap<String, Mutex>()
    private val albumSyncJobLock = Any()
    private val pendingSyncFolders = LinkedHashMap<String, BackupFolder>()
    private var albumSyncJob: Job? = null

    fun clearAccountState(cleanEmail: String) {
        val lockPrefix = "${cleanEmail.lowercase(Locale.ROOT)}:"
        val lockIter = albumCreationLocks.keys.iterator()
        while (lockIter.hasNext()) {
            if (lockIter.next().startsWith(lockPrefix)) lockIter.remove()
        }
        synchronized(albumSyncJobLock) {
            val syncIter = pendingSyncFolders.keys.iterator()
            while (syncIter.hasNext()) {
                if (syncIter.next().startsWith(lockPrefix)) syncIter.remove()
            }
        }
    }

    fun cancelAlbumSync() {
        synchronized(albumSyncJobLock) {
            pendingSyncFolders.clear()
            albumSyncJob?.cancel()
            albumSyncJob = null
        }
        _albumSyncState.value = AlbumSyncState.Idle
    }

    fun resetAlbumSyncState() {
        if (_albumSyncState.value !is AlbumSyncState.Syncing) {
            _albumSyncState.value = AlbumSyncState.Idle
        }
    }

    private fun syncFolderKey(folder: BackupFolder): String =
        "${folder.accountEmail?.lowercase()?.trim().orEmpty()}:${SettingsRepository.normalizeFolderPath(folder.path)}"

    fun syncFoldersToAlbums(targetFolders: List<BackupFolder>? = null) {
        val candidates = (targetFolders ?: settingsRepository.getAllFolders().filter { it.enabled })
            .filter { it.targetAlbumMode != AlbumTargetMode.NONE && !it.accountEmail.isNullOrBlank() }

        synchronized(albumSyncJobLock) {
            if (candidates.isEmpty()) {
                if (albumSyncJob?.isActive != true) _albumSyncState.value = AlbumSyncState.Done(0, 0, 0, 0)
                return
            }
            if (!isInternetAvailable()) {
                LumenLogger.w("AlbumSync") { "Cannot sync albums: no internet connection" }
                return
            }
            for (c in candidates) pendingSyncFolders[syncFolderKey(c)] = c

            if (albumSyncJob?.isActive == true) {
                LumenLogger.d("AlbumSync") { "Album sync already in progress; queued ${candidates.size} folder(s) for sequential sync" }
                return
            }

            lateinit var job: Job
            job = scope.launch(start = CoroutineStart.LAZY) {
                runAlbumSyncLoop(job)
            }
            albumSyncJob = job
            job.start()
        }
    }

    private suspend fun runAlbumSyncLoop(job: Job) {
        val opId = "als_${UUID.randomUUID().toString().take(8)}"
        var totalMatched = 0
        var totalAdded = 0
        var totalNotInCloud = 0
        var syncedFolderCount = 0

        try {
            while (coroutineContext.isActive) {
                val folder = synchronized(albumSyncJobLock) {
                    val firstKey = pendingSyncFolders.keys.firstOrNull()
                    if (firstKey != null) pendingSyncFolders.remove(firstKey) else null
                } ?: break

                coroutineContext.ensureActive()
                val outcome = syncSingleFolderSafely(folder, opId, totalAdded) { delta -> totalAdded += delta }
                if (outcome != null) {
                    totalMatched += outcome.matched
                    totalNotInCloud += outcome.notInCloud
                    syncedFolderCount++
                }
            }

            LumenLogger.i("AlbumSync", opId = opId) {
                "Album sync complete: folders=$syncedFolderCount matched=$totalMatched added=$totalAdded notInCloud=$totalNotInCloud"
            }
            _albumSyncState.value = AlbumSyncState.Done(totalMatched, totalAdded, totalNotInCloud, syncedFolderCount)
        } catch (e: CancellationException) {
            LumenLogger.i("AlbumSync", opId = opId) { "Album sync cancelled" }
            _albumSyncState.value = AlbumSyncState.Idle
        } catch (e: Exception) {
            LumenLogger.e("AlbumSync", opId = opId, tr = e) { "Album sync failed: ${e.message}" }
            _albumSyncState.value = AlbumSyncState.Done(totalMatched, totalAdded, totalNotInCloud, syncedFolderCount)
        } finally {
            synchronized(albumSyncJobLock) {
                if (albumSyncJob === job) {
                    pendingSyncFolders.clear()
                    albumSyncJob = null
                }
            }
        }
    }

    private data class FolderSyncOutcome(val matched: Int, val notInCloud: Int)

    private suspend fun syncSingleFolderSafely(
        folder: BackupFolder,
        opId: String,
        initialAdded: Int,
        onAddedDelta: (Int) -> Unit
    ): FolderSyncOutcome? = try {
        syncSingleFolder(folder, opId, initialAdded, onAddedDelta)
    } catch (ce: CancellationException) {
        throw ce
    } catch (e: IOException) {
        LumenLogger.w("AlbumSync", opId = opId, tr = e) {
            "Album sync skipped remaining items for folder '${folder.displayName}': ${e.message}"
        }
        null
    }

    private suspend fun syncSingleFolder(
        folder: BackupFolder,
        opId: String,
        initialAdded: Int,
        onAddedDelta: (Int) -> Unit
    ): FolderSyncOutcome? {
        val accounts = accountRepository?.accounts?.value.orEmpty()
        val accountEmail = folder.accountEmail ?: return null
        val account = accounts.firstOrNull { it.email.equals(accountEmail, ignoreCase = true) } ?: return null
        if (getAccountBlock(account.email) != null) {
            LumenLogger.w("AlbumSync", opId = opId) { "Skipping folder '${folder.displayName}': account ${account.email} is blocked" }
            return null
        }

        val rawTitle = when (folder.targetAlbumMode) {
            AlbumTargetMode.AUTO_FOLDER_NAME -> folder.displayName
            AlbumTargetMode.CUSTOM_NAME -> folder.customAlbumName?.ifBlank { folder.displayName } ?: folder.displayName
            AlbumTargetMode.NONE -> return null
        }

        var runningAdded = initialAdded
        _albumSyncState.value = AlbumSyncState.Syncing(folder.displayName, 0, 0, runningAdded)

        var scanResult = ScanProgress(0, 0, folder.displayName)
        MediaFileReader.scanMediaFilesIncremental(context, listOf(folder.copy(enabled = true))).collect { scanResult = it }
        val filesToCheck = scanResult.scannedFiles
        if (filesToCheck.isEmpty()) return FolderSyncOutcome(0, 0)

        val tokenProvider: suspend () -> String = { authClient.getBearerToken(account) }
        val matchedKeys = LinkedHashSet<String>()
        var notInCloud = 0

        filesToCheck.forEachIndexed { index, scanned ->
            coroutineContext.ensureActive()
            _albumSyncState.value = AlbumSyncState.Syncing(folder.displayName, index + 1, filesToCheck.size, runningAdded)
            val key = resolveMediaKeyForSync(scanned.file, account.email, tokenProvider, opId)
            if (key != null) matchedKeys.add(key) else notInCloud++
        }

        if (matchedKeys.isNotEmpty()) {
            batchAssignMediaKeysToAlbum(
                tokenProvider = tokenProvider,
                accountEmail = account.email,
                rawTitle = rawTitle,
                customNickname = folder.customAlbumNickname,
                mediaKeys = matchedKeys.toList(),
                opId = opId,
                onBatchAdded = { delta ->
                    runningAdded += delta
                    onAddedDelta(delta)
                    _albumSyncState.value = AlbumSyncState.Syncing(
                        folder.displayName,
                        filesToCheck.size,
                        filesToCheck.size,
                        runningAdded
                    )
                }
            )
        }
        return FolderSyncOutcome(matched = matchedKeys.size, notInCloud = notInCloud)
    }

    private suspend fun resolveMediaKeyForSync(
        file: File,
        accountEmail: String,
        tokenProvider: suspend () -> String,
        opId: String
    ): String? {
        val readable = MediaFileReader.getReadableFile(context, file.absolutePath, file.name)
        if (readable == null || !readable.exists() || readable.length() == 0L) return null
        return try {
            val sha1 = calculateSha1(readable)
            var mediaKey = hashCache.get(accountEmail, sha1.base64, readable.length())
            if (mediaKey.isNullOrEmpty()) {
                val bearerToken = try {
                    tokenProvider()
                } catch (e: AuthFailureException) {
                    triggerAccountBlock(accountEmail, e.kind, e.rawDetail, e.retryAfterSec)
                    throw e
                }
                mediaKey = findRemoteMediaByHashWithRateLimit(
                    tokenProvider,
                    bearerToken,
                    accountEmail,
                    sha1.bytes,
                    opId
                ) { e ->
                    LumenLogger.log(
                        level = LogLevel.WARN,
                        tag = "AlbumSync",
                        opId = opId,
                        fileName = file.name,
                        userMessage = "Remote lookup failed during album sync: ${e.message}"
                    ) { "Remote lookup failed for '${file.name}': ${e.message}" }
                }
                if (!mediaKey.isNullOrEmpty()) {
                    hashCache.put(
                        HashCacheEntry(
                            accountEmail = accountEmail,
                            sha1B64 = sha1.base64,
                            mediaKey = mediaKey,
                            fileSize = readable.length(),
                            mtime = readable.lastModified() / 1000,
                            mediaType = com.reiux.lumen.util.FolderFilterMatcher.inferMediaType(readable.name),
                            sourceKind = "ALBUM_SYNC"
                        )
                    )
                }
            }
            mediaKey?.takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (e is AuthFailureException && isBlockingAuthFailure(e.kind)) throw e
            LumenLogger.log(
                level = LogLevel.WARN,
                tag = "AlbumSync",
                opId = opId,
                fileName = file.name,
                userMessage = "Error checking item during album sync: ${e.message}"
            ) { "Error checking '${file.name}': ${e.message}" }
            null
        } finally {
            MediaFileReader.cleanupStagedFile(context, readable)
        }
    }

    suspend fun handleAlbumAssignmentWithTokenRefresh(
        tokenProvider: suspend () -> String,
        accountEmail: String,
        filePath: String,
        item: UploadItem,
        mediaKey: String,
        opId: String? = null
    ) {
        withTokenRefresh(tokenProvider, accountEmail) { token ->
            handleAlbumAssignment(token, accountEmail, filePath, item, mediaKey, opId)
        }
    }

    private suspend fun <T> withTokenRefresh(
        tokenProvider: suspend () -> String,
        accountEmail: String,
        block: suspend (token: String) -> T
    ): T {
        val token = try {
            tokenProvider()
        } catch (e: AuthFailureException) {
            triggerAccountBlock(accountEmail, e.kind, e.rawDetail, e.retryAfterSec)
            throw e
        }
        return try {
            block(token)
        } catch (e: AuthFailureException) {
            when {
                e.kind == AuthFailureKind.TOKEN_EXPIRED -> {
                    authClient.invalidateCache(accountEmail)
                    val freshToken = try {
                        tokenProvider()
                    } catch (refreshErr: AuthFailureException) {
                        triggerAccountBlock(accountEmail, refreshErr.kind, refreshErr.rawDetail, refreshErr.retryAfterSec)
                        throw refreshErr
                    }
                    block(freshToken)
                }
                isBlockingAuthFailure(e.kind) -> {
                    triggerAccountBlock(accountEmail, e.kind, e.rawDetail, e.retryAfterSec)
                    throw e
                }
                else -> throw e
            }
        }
    }

    private suspend fun batchAssignMediaKeysToAlbum(
        tokenProvider: suspend () -> String,
        accountEmail: String,
        rawTitle: String,
        customNickname: String?,
        mediaKeys: List<String>,
        opId: String? = null,
        onBatchAdded: ((Int) -> Unit)? = null
    ): Int {
        if (mediaKeys.isEmpty()) return 0
        val albumTitleOrKey = photosClient.resolveAlbumInput(rawTitle)
        if (albumTitleOrKey.isBlank()) return 0

        var addedCount = 0
        val resolvedAlbumKey: String
        val remainingKeys: List<String>

        val isDirectKey = isDirectAlbumKey(albumTitleOrKey)
        if (isDirectKey) {
            resolvedAlbumKey = albumTitleOrKey
            remainingKeys = mediaKeys
        } else {
            val (foundKey, createdWithFirst) = resolveOrCreateAlbumKey(
                accountEmail = accountEmail,
                albumTitle = albumTitleOrKey,
                customNickname = customNickname,
                initialMediaKey = mediaKeys.first(),
                opId = opId,
                listAlbums = { withTokenRefresh(tokenProvider, accountEmail) { t -> photosClient.listAlbums(t, opId = opId) } },
                createAlbum = { firstKey ->
                    withTokenRefresh(tokenProvider, accountEmail) { t ->
                        photosClient.createAlbum(t, albumTitleOrKey, initialMediaKey = firstKey, opId = opId)
                    }
                }
            )
            if (createdWithFirst) {
                addedCount += 1
                onBatchAdded?.invoke(1)
            }
            resolvedAlbumKey = foundKey ?: return addedCount
            remainingKeys = if (createdWithFirst) mediaKeys.drop(1) else mediaKeys
        }

        var savedDirectKey = false
        val targetInfo = BatchAlbumTarget(accountEmail, rawTitle, resolvedAlbumKey, opId)
        for (batch in UploadRepository.computeAlbumSyncBatches(remainingKeys)) {
            addBatchToAlbumOrMarkMissing(tokenProvider, targetInfo, batch)
            if (isDirectKey && !savedDirectKey && customNickname != null) {
                settingsRepository.saveAlbumMediaKey(accountEmail, customNickname, resolvedAlbumKey)
                savedDirectKey = true
            }
            addedCount += batch.size
            onBatchAdded?.invoke(batch.size)
        }
        return addedCount
    }

    private data class BatchAlbumTarget(
        val accountEmail: String,
        val rawTitle: String,
        val resolvedAlbumKey: String,
        val opId: String?
    )

    private suspend fun addBatchToAlbumOrMarkMissing(
        tokenProvider: suspend () -> String,
        target: BatchAlbumTarget,
        batch: List<String>
    ) {
        try {
            withTokenRefresh(tokenProvider, target.accountEmail) { t ->
                photosClient.addMediaToAlbum(t, target.resolvedAlbumKey, batch, opId = target.opId)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isNotFoundError(e)) {
                LumenLogger.e("AlbumSync", opId = target.opId) { "Target album no longer exists in Google Photos!" }
                if (target.rawTitle.isNotBlank()) settingsRepository.markAlbumMissing(target.accountEmail, target.rawTitle)
                throw IOException("Target album no longer exists in Google Photos")
            }
            throw e
        }
    }

    private suspend fun handleAlbumAssignment(
        token: String,
        accountEmail: String,
        filePath: String,
        item: UploadItem,
        mediaKey: String,
        opId: String? = null
    ) {
        val target = resolveItemAlbumTarget(accountEmail, filePath, item) ?: return
        val albumTitleOrKey = photosClient.resolveAlbumInput(target.rawTitle)
        if (albumTitleOrKey.isBlank()) return

        if (isDirectAlbumKey(albumTitleOrKey)) {
            LumenLogger.i("UploadEngine", opId = opId) { "Adding mediaKey=$mediaKey to direct albumMediaKey=$albumTitleOrKey for account $accountEmail..." }
            addSingleMediaToAlbumOrHandle404(token, accountEmail, target.rawTitle, albumTitleOrKey, mediaKey, opId)
            if (target.customNickname != null) {
                settingsRepository.saveAlbumMediaKey(accountEmail, target.customNickname, albumTitleOrKey)
            }
            return
        }

        var albumMediaKey = validSavedAlbumKey(accountEmail, albumTitleOrKey)
        if (albumMediaKey.isNullOrEmpty()) {
            val (resolved, createdWithFirst) = resolveOrCreateAlbumKey(
                accountEmail = accountEmail,
                albumTitle = albumTitleOrKey,
                customNickname = target.customNickname,
                initialMediaKey = mediaKey,
                opId = opId,
                listAlbums = { photosClient.listAlbums(token, opId = opId) },
                createAlbum = { initialKey ->
                    LumenLogger.i("UploadEngine", opId = opId) { "Creating new Google Photos album '$albumTitleOrKey' with initial mediaKey=$initialKey for account $accountEmail..." }
                    try {
                        photosClient.createAlbum(token, albumTitleOrKey, initialMediaKey = initialKey, opId = opId)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (ae: AuthFailureException) {
                        throw ae
                    } catch (createErr: Exception) {
                        LumenLogger.log(
                            level = LogLevel.ERROR,
                            tag = "UploadEngine",
                            opId = opId,
                            tr = createErr,
                            fileName = item.fileName,
                            userMessage = "Failed to create new album in Google Photos: ${createErr.message}"
                        ) { "Failed to create new album '$albumTitleOrKey': ${createErr.message}" }
                        throw IOException("Failed to create new album in Google Photos", createErr)
                    }
                }
            )
            if (createdWithFirst) return
            albumMediaKey = resolved
        }

        if (!albumMediaKey.isNullOrEmpty()) {
            LumenLogger.i("UploadEngine", opId = opId) { "Adding mediaKey=$mediaKey to existing album '$albumTitleOrKey' albumMediaKey=$albumMediaKey..." }
            addSingleMediaToAlbumOrHandle404(token, accountEmail, target.rawTitle, albumMediaKey, mediaKey, opId)
        }
    }

    internal data class ResolvedAlbumTarget(val rawTitle: String, val customNickname: String?)

    private fun resolveItemAlbumTarget(accountEmail: String, filePath: String, item: UploadItem): ResolvedAlbumTarget? {
        val activeOverride = resolveTripAlbumOverride(
            itemTargetMode = item.targetAlbumMode,
            accountEmail = accountEmail,
            override = settingsRepository.settings.value.activeAlbumOverride
        )
        if (activeOverride != null) return activeOverride

        var matchedFolderDisplayName: String? = null
        val (albumMode, customName, customNickname) = if (item.targetAlbumMode != AlbumTargetMode.NONE) {
            Triple(item.targetAlbumMode, item.customAlbumName, item.customAlbumNickname)
        } else {
            val matchingFolder = settingsRepository.getFoldersForAccount(accountEmail).firstOrNull { f ->
                f.enabled && f.targetAlbumMode != AlbumTargetMode.NONE &&
                    FolderWatcherManager.isPathMatchingFolder(filePath, f)
            }
            if (matchingFolder != null) {
                matchedFolderDisplayName = matchingFolder.displayName
                Triple(matchingFolder.targetAlbumMode, matchingFolder.customAlbumName, matchingFolder.customAlbumNickname)
            } else {
                Triple(AlbumTargetMode.NONE, null, null)
            }
        }
        if (albumMode == AlbumTargetMode.NONE) return null

        val rawTitle = when (albumMode) {
            AlbumTargetMode.AUTO_FOLDER_NAME -> {
                if (item.targetAlbumMode != AlbumTargetMode.NONE) {
                    "Uploads ${SimpleDateFormat("MMM yyyy", Locale.US).format(Date())}"
                } else {
                    settingsRepository.getFoldersForAccount(accountEmail)
                        .firstOrNull { FolderWatcherManager.isPathMatchingFolder(filePath, it) }
                        ?.displayName ?: "Uploads"
                }
            }
            AlbumTargetMode.CUSTOM_NAME -> {
                val fallback = matchedFolderDisplayName?.ifBlank { "Uploads" } ?: "Uploads"
                customName?.ifBlank { fallback } ?: fallback
            }
            else -> return null
        }
        return ResolvedAlbumTarget(rawTitle, customNickname)
    }

    private suspend fun addSingleMediaToAlbumOrHandle404(
        token: String,
        accountEmail: String,
        rawTitle: String,
        albumMediaKey: String,
        mediaKey: String,
        opId: String?
    ) {
        try {
            photosClient.addMediaToAlbum(token, albumMediaKey, listOf(mediaKey), opId = opId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isNotFoundError(e)) {
                LumenLogger.e("UploadEngine", opId = opId) { "Target album no longer exists in Google Photos!" }
                if (rawTitle.isNotBlank()) settingsRepository.markAlbumMissing(accountEmail, rawTitle)
                onStopQueueItemsForMissingAlbum(accountEmail, rawTitle)
                throw IOException("Target album no longer exists in Google Photos")
            }
            throw e
        }
    }

    private suspend fun resolveOrCreateAlbumKey(
        accountEmail: String,
        albumTitle: String,
        customNickname: String?,
        initialMediaKey: String,
        opId: String?,
        listAlbums: suspend () -> List<com.reiux.lumen.data.network.GoogleAlbum>,
        createAlbum: suspend (String) -> String
    ): Pair<String?, Boolean> {
        val lockKey = "${accountEmail.lowercase()}:${albumTitle.lowercase().trim()}"
        val mutex = albumCreationLocks.computeIfAbsent(lockKey) { Mutex() }
        var createdNewWithFirst = false
        var foundKey: String? = null

        mutex.withLock {
            var saved = validSavedAlbumKey(accountEmail, albumTitle)
            if (saved.isNullOrEmpty()) {
                val existingAlbums = try {
                    listAlbums()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (ae: AuthFailureException) {
                    if (ae.kind == AuthFailureKind.TOKEN_EXPIRED ||
                        isBlockingAuthFailure(ae.kind) ||
                        ae.kind == AuthFailureKind.TRANSIENT
                    ) {
                        throw ae
                    }
                    emptyList()
                } catch (ioe: IOException) {
                    if (ioe.message?.contains("403") == true) emptyList() else throw ioe
                }
                val matched = existingAlbums.firstOrNull { it.title.equals(albumTitle, ignoreCase = true) }
                if (matched != null) {
                    saved = matched.mediaKey
                    saveAlbumKeys(accountEmail, albumTitle, customNickname, saved)
                } else {
                    val createdKey = createAlbum(initialMediaKey)
                    saveAlbumKeys(accountEmail, albumTitle, customNickname, createdKey)
                    saved = createdKey
                    createdNewWithFirst = true
                }
            }
            foundKey = saved
        }
        return foundKey to createdNewWithFirst
    }

    private fun saveAlbumKeys(accountEmail: String, albumTitle: String, customNickname: String?, mediaKey: String) {
        settingsRepository.saveAlbumMediaKey(accountEmail, albumTitle, mediaKey)
        if (!customNickname.isNullOrBlank()) {
            settingsRepository.saveAlbumMediaKey(accountEmail, customNickname, mediaKey)
        }
    }

    private fun validSavedAlbumKey(accountEmail: String, albumTitle: String): String? {
        val saved = settingsRepository.getAlbumMediaKey(accountEmail, albumTitle) ?: return null
        return if (isDirectAlbumKey(saved)) saved else null
    }

    private fun isDirectAlbumKey(value: String): Boolean =
        SettingsRepository.ALBUM_MEDIA_KEY_REGEX.matches(value)

    private fun isNotFoundError(e: Exception): Boolean {
        val msg = e.message ?: return false
        return msg.contains("404") || msg.contains("Requested entity was not found") || msg.contains("NOT_FOUND")
    }

    private fun isBlockingAuthFailure(kind: AuthFailureKind): Boolean =
        kind == AuthFailureKind.SIGN_IN_REQUIRED ||
            kind == AuthFailureKind.ACCOUNT_RESTRICTED ||
            kind == AuthFailureKind.RATE_LIMITED

    companion object {
        internal fun resolveTripAlbumOverride(
            itemTargetMode: AlbumTargetMode,
            accountEmail: String,
            override: com.reiux.lumen.data.model.ActiveAlbumOverride?,
            nowEpochMs: Long = System.currentTimeMillis()
        ): ResolvedAlbumTarget? {
            if (itemTargetMode != AlbumTargetMode.NONE) return null
            if (override == null || !override.isActive(nowEpochMs)) return null
            val scopedEmail = override.accountEmail
            if (!scopedEmail.isNullOrBlank() && !scopedEmail.equals(accountEmail, ignoreCase = true)) {
                return null
            }
            return ResolvedAlbumTarget(override.albumTitle, override.albumTitle)
        }
    }
}
