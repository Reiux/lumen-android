package com.reiux.lumen.data.repository

import android.content.Context
import com.reiux.lumen.R
import com.reiux.lumen.data.model.AccountBlock
import com.reiux.lumen.data.model.AlbumTargetMode
import com.reiux.lumen.data.model.AuthFailureKind
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.model.UploadItem
import com.reiux.lumen.data.model.UploadStatus
import com.reiux.lumen.data.network.GoogleAuthClient
import com.reiux.lumen.data.network.GooglePhotosClient
import com.reiux.lumen.util.AuthFailureException
import com.reiux.lumen.util.BackupPolicyEvaluator
import com.reiux.lumen.util.DeviceConditions
import com.reiux.lumen.util.EasterEggsManager
import com.reiux.lumen.util.FileHasher
import com.reiux.lumen.util.FolderFilterMatcher
import com.reiux.lumen.util.FolderWatcherManager
import com.reiux.lumen.util.LogLevel
import com.reiux.lumen.util.LumenLogger
import com.reiux.lumen.util.MediaFileReader
import com.reiux.lumen.util.ScannedFile
import com.reiux.lumen.util.Sha1Result
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

sealed class AlbumSyncState {
    object Idle : AlbumSyncState()
    data class Syncing(
        val currentFolderName: String,
        val processedFiles: Int,
        val totalFiles: Int,
        val addedCount: Int
    ) : AlbumSyncState()
    data class Done(
        val matchedCount: Int,
        val addedCount: Int,
        val notInCloudCount: Int,
        val folderCount: Int
    ) : AlbumSyncState()
}

class UploadSpeedTracker {
    private var bytesAccumulated = 0L
    private var lastCalculationTime = System.currentTimeMillis()
    private var smoothedSpeedBps = 0.0
    private val lock = Any()

    fun addBytes(bytes: Long) {
        synchronized(lock) {
            bytesAccumulated += bytes
        }
    }

    fun tick(): String? = synchronized(lock) {
        val now = System.currentTimeMillis()
        val elapsedMs = now - lastCalculationTime
        if (elapsedMs < 200L) return@synchronized formatSpeed(smoothedSpeedBps)

        val currentBps = (bytesAccumulated.toDouble() * 1000.0) / elapsedMs.toDouble()
        bytesAccumulated = 0L
        lastCalculationTime = now

        smoothedSpeedBps = if (smoothedSpeedBps == 0.0) {
            currentBps
        } else {
            (0.35 * currentBps) + (0.65 * smoothedSpeedBps)
        }

        if (smoothedSpeedBps < 1024.0) return@synchronized null
        return@synchronized formatSpeed(smoothedSpeedBps)
    }

    fun reset() = synchronized(lock) {
        bytesAccumulated = 0L
        smoothedSpeedBps = 0.0
        lastCalculationTime = System.currentTimeMillis()
    }

    private fun formatSpeed(bytesPerSec: Double): String {
        val kb = bytesPerSec / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.1f GB/s", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB/s", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.0f KB/s", kb)
            else -> ""
        }
    }
}

class UploadRepository(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val accountRepository: AccountRepository? = null,
    private val authClient: GoogleAuthClient = GoogleAuthClient(),
    private val photosClient: GooglePhotosClient = GooglePhotosClient(),
    private val hashCache: UploadHashCache = UploadHashCache(context),
    private val isInternetAvailable: () -> Boolean = { DeviceConditions.isInternetAvailable(context) },
    private val calculateSha1: suspend (File) -> Sha1Result = { FileHasher.calculateSha1(it) }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val queueDbScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val cancelGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private var uploadJob: Job? = null
    private var speedTickerJob: Job? = null
    private val jobLock = Any()
    private val speedTracker = UploadSpeedTracker()
    private val remoteDedupMutex = Mutex()
    private var lastRemoteDedupTime = 0L

    private val _queue = MutableStateFlow<List<UploadItem>>(emptyList())
    val queue: StateFlow<List<UploadItem>> = _queue.asStateFlow()

    private val _isUploading = MutableStateFlow(false)
    val isUploading: StateFlow<Boolean> = _isUploading.asStateFlow()

    private val pausedFlag = AtomicBoolean(false)
    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _uploadSpeed = MutableStateFlow<String?>(null)
    val uploadSpeed: StateFlow<String?> = _uploadSpeed.asStateFlow()

    private val _conditionNotice = MutableStateFlow<String?>(null)
    val conditionNotice: StateFlow<String?> = _conditionNotice.asStateFlow()

    private val _currentUploadingItem = MutableStateFlow<UploadItem?>(null)
    val currentUploadingItem: StateFlow<UploadItem?> = _currentUploadingItem.asStateFlow()

    /** Per-item wall clock of the last queue progress emission (client reports per 32KB chunk). */
    private val lastProgressEmitAt = ConcurrentHashMap<String, Long>()

    private val _completedCount = MutableStateFlow(0)
    val completedCount: StateFlow<Int> = _completedCount.asStateFlow()

    private val _skippedCount = MutableStateFlow(0)
    val skippedCount: StateFlow<Int> = _skippedCount.asStateFlow()

    private val blockController = AccountBlockController(context, settingsRepository)
    val accountBlock: StateFlow<AccountBlock?> = blockController.accountBlock

    private val postBackupCleaner = PostBackupCleaner(context, settingsRepository)

    private val albumSyncCoordinator = AlbumSyncCoordinator(
        context = context,
        scope = scope,
        settingsRepository = settingsRepository,
        accountRepository = accountRepository,
        authClient = authClient,
        photosClient = photosClient,
        hashCache = hashCache,
        isInternetAvailable = isInternetAvailable,
        calculateSha1 = calculateSha1,
        getAccountBlock = { email -> getAccountBlock(email) },
        triggerAccountBlock = { email, kind, rawDetail, retryAfterSec ->
            triggerAccountBlock(email, kind, rawDetail, retryAfterSec)
        },
        findRemoteMediaByHashWithRateLimit = { tokenProvider, bearerToken, accountEmail, sha1Bytes, opId, onNetworkError ->
            findRemoteMediaByHashWithRateLimit(tokenProvider, bearerToken, accountEmail, sha1Bytes, opId, onNetworkError)
        },
        onStopQueueItemsForMissingAlbum = { accountEmail, rawTitle ->
            stopPendingItemsForMissingAlbum(accountEmail, rawTitle)
        }
    )
    val albumSyncState: StateFlow<AlbumSyncState> = albumSyncCoordinator.albumSyncState

    init {
        scope.launch {
            settingsRepository.settings
                .map { it.folders.filter { f -> !f.enabled } }
                .distinctUntilChanged()
                .collect { disabledFolders ->
                    if (disabledFolders.isNotEmpty()) {
                        pruneQueuedItemsForDisabledFolders(disabledFolders)
                    }
                }
        }
    }

    fun pruneQueuedItemsForDisabledFolders(disabledFolders: List<BackupFolder>) {
        if (disabledFolders.isEmpty()) return
        val droppedItems = mutableListOf<UploadItem>()
        synchronized(_queue) {
            val current = _queue.value
            if (current.isEmpty()) return
            val (toDrop, toKeep) = current.partition { item ->
                // Never prune or delete staged files of in-flight worker items or completed history;
                // only prune pending QUEUED / STOPPED items.
                val canSafelyPrune = item.status == UploadStatus.QUEUED || item.status == UploadStatus.STOPPED
                if (!canSafelyPrune) {
                    false
                } else {
                    val checkPath = item.originalFilePath ?: item.filePath
                    disabledFolders.any { disabled ->
                        val accountMatches = disabled.accountEmail.isNullOrBlank() ||
                            item.accountEmail.isNullOrBlank() ||
                            disabled.accountEmail.equals(item.accountEmail, ignoreCase = true)
                        accountMatches && FolderWatcherManager.isPathMatchingFolder(checkPath, disabled)
                    }
                }
            }
            if (toDrop.isNotEmpty()) {
                _queue.value = toKeep
                _currentUploadingItem.value = getActiveUploadingItem()
                droppedItems.addAll(toDrop)
            }
        }
        if (droppedItems.isNotEmpty()) {
            val droppedIds = droppedItems.map { it.id }
            val droppedPaths = droppedItems.map { it.filePath }
            queueDbScope.launch {
                hashCache.removePendingItemsSync(droppedIds)
                droppedPaths.forEach { MediaFileReader.cleanupStagedFile(context, File(it)) }
            }
            droppedItems.forEach { dropped ->
                LumenLogger.i("UploadEngine") { "Dropped queued item '${dropped.fileName}' (${dropped.filePath}) because folder is disabled." }
            }
        }
    }

    fun getPersistedPendingFilePaths(): Set<String> = hashCache.getPendingFilePathsSync()

    fun recoverPersistedQueueOnStartup() {
        val generationAtStart = cancelGeneration.get()
        queueDbScope.launch {
            val recovered = hashCache.loadAndRecoverPendingQueueSync()
            if (recovered.isEmpty() || cancelGeneration.get() != generationAtStart) return@launch
            val addedCount = mergeRecoveredItemsLocked(recovered, generationAtStart)
            if (addedCount > 0 && cancelGeneration.get() == generationAtStart) {
                LumenLogger.i("UploadEngine") { "Recovered $addedCount persisted queue item(s) after cold start" }
                maybeResumeRecoveredQueue(recovered)
            }
        }
    }

    private fun mergeRecoveredItemsLocked(recovered: List<UploadItem>, expectedGeneration: Long): Int = synchronized(_queue) {
        if (cancelGeneration.get() != expectedGeneration) return@synchronized 0
        val existingIds = _queue.value.map { it.id }.toSet()
        val toAdd = recovered.filter { it.id !in existingIds }
        if (toAdd.isEmpty()) return@synchronized 0
        _queue.value = _queue.value + toAdd
        toAdd.size
    }

    private fun maybeResumeRecoveredQueue(recovered: List<UploadItem>) {
        if (recovered.none { it.status == UploadStatus.QUEUED }) return
        val account = accountRepository?.selectedAccount?.value
            ?: accountRepository?.accounts?.value?.firstOrNull() ?: return
        val s = settingsRepository.settings.value
        startQueue(account, s.storageSaverQuality, s.useQuota)
    }

    fun pruneQueuedItemsForDisabledFolders(disabledFolderPaths: List<String>, accountEmail: String? = null) {
        val folders = disabledFolderPaths.map { path ->
            BackupFolder(path, "", enabled = false, accountEmail = accountEmail)
        }
        pruneQueuedItemsForDisabledFolders(folders)
    }

    fun peekAccountBlock(email: String): AccountBlock? = blockController.peekAccountBlock(email)

    fun getAccountBlock(email: String): AccountBlock? = blockController.getAccountBlock(email)

    fun triggerAccountBlock(email: String, kind: AuthFailureKind, rawDetail: String? = null, retryAfterSec: Long? = null) {
        var hasOtherActiveItems = false
        val failedIds = mutableListOf<String>()
        synchronized(_queue) {
            _queue.value = _queue.value.map { item ->
                val isTargetAccount = item.accountEmail == null || item.accountEmail.equals(email, ignoreCase = true)
                val isActiveStatus = isInFlightStatus(item.status)
                if (isActiveStatus && isTargetAccount) {
                    val err = when (kind) {
                        AuthFailureKind.RATE_LIMITED -> "Rate limited by Google Photos"
                        AuthFailureKind.SIGN_IN_REQUIRED -> "Sign in required"
                        AuthFailureKind.ACCOUNT_RESTRICTED -> "Account restricted by Google"
                        else -> "Upload paused"
                    }
                    failedIds.add(item.id)
                    item.copy(status = UploadStatus.FAILED, error = err, bytesUploaded = 0L)
                } else {
                    if (isActiveStatus) hasOtherActiveItems = true
                    item
                }
            }
            _currentUploadingItem.value = getActiveUploadingItem()
        }
        if (failedIds.isNotEmpty()) {
            syncPendingItemsToDb(failedIds)
        }

        if (!hasOtherActiveItems) {
            pausedFlag.set(false)
            _isPaused.value = false
            detachAndCancelJobs()
            resetUploadRuntimeState()
        }

        blockController.recordBlockAndNotify(email, kind, rawDetail, retryAfterSec)
    }

    fun clearAccountBlock(email: String) = blockController.clearAccountBlock(email)

    fun removeAccountData(email: String) {
        val cleanEmail = email.trim()
        if (cleanEmail.isEmpty()) return

        val removedPaths = mutableListOf<String>()
        var jobsToCancel: Pair<Job?, Job?>? = null
        var shouldResetUploadState = false

        synchronized(jobLock) {
            var hasRemainingActiveItems = false
            synchronized(_queue) {
                val (removed, keep) = _queue.value.partition { item ->
                    item.accountEmail?.trim()?.equals(cleanEmail, ignoreCase = true) == true
                }
                if (removed.isNotEmpty()) {
                    _queue.value = keep
                    for (item in removed) {
                        lastProgressEmitAt.remove(item.id)
                        removedPaths.add(item.filePath)
                    }
                    _completedCount.value = keep.count { it.status == UploadStatus.COMPLETED }
                    _skippedCount.value = keep.count { it.status == UploadStatus.SKIPPED }
                    _currentUploadingItem.value = getActiveUploadingItem()
                }
                hasRemainingActiveItems = keep.any { isInFlightStatus(it.status) }
            }

            if (!hasRemainingActiveItems && (uploadJob != null || speedTickerJob != null || _isUploading.value)) {
                jobsToCancel = uploadJob to speedTickerJob
                uploadJob = null
                speedTickerJob = null
                shouldResetUploadState = true
            }
        }

        if (shouldResetUploadState) {
            pausedFlag.set(false)
            _isPaused.value = false
        }
        jobsToCancel?.let { (job, ticker) ->
            job?.cancel()
            ticker?.cancel()
        }
        if (shouldResetUploadState) resetUploadRuntimeState()

        if (removedPaths.isNotEmpty()) {
            queueDbScope.launch {
                removedPaths.forEach { MediaFileReader.cleanupStagedFile(context, File(it)) }
            }
        }
        albumSyncCoordinator.clearAccountState(cleanEmail)
        authClient.invalidateCache(cleanEmail)
        blockController.clearIfMatchesTrimmed(cleanEmail)
        queueDbScope.launch { hashCache.deleteForAccount(cleanEmail) }

        LumenLogger.i("UploadEngine") {
            "Removed account queue/state for ${LumenLogger.redact(cleanEmail)} (removedQueueItems=${removedPaths.size})"
        }
    }

    suspend fun purgeAccountHashCache(email: String) = hashCache.deleteForAccount(email)

    suspend fun scanReclaimableFiles(accountEmail: String): ReclaimScanResult {
        return SpaceReclamationManager(context, settingsRepository, hashCache)
            .scanReclaimableFiles(accountEmail, currentProtectedQueuePaths())
    }

    suspend fun reverifyReclaimBatch(accountEmail: String, batch: List<ReclaimCandidate>): List<ReclaimCandidate> {
        return SpaceReclamationManager(context, settingsRepository, hashCache)
            .reverifyBatchBeforeTrash(accountEmail, batch, currentProtectedQueuePaths())
    }

    private fun currentProtectedQueuePaths(): Set<String> = synchronized(_queue) {
        _queue.value
            .filter { isInFlightStatus(it.status) || it.status == UploadStatus.STOPPED }
            .map { PostBackupCleaner.canonicalize(File(it.originalFilePath ?: it.filePath)) }
            .toSet()
    }

    suspend fun queryBackupStats(year: Int): BackupStatsSummary = hashCache.queryBackupStats(year)

    suspend fun hasBackupBeforeRecapCutoff(year: Int): Boolean = hashCache.hasBackupBeforeRecapCutoff(year)

    fun syncFoldersToAlbums(targetFolders: List<BackupFolder>? = null) =
        albumSyncCoordinator.syncFoldersToAlbums(targetFolders)

    fun cancelAlbumSync() = albumSyncCoordinator.cancelAlbumSync()

    fun resetAlbumSyncState() = albumSyncCoordinator.resetAlbumSyncState()

    internal data class EnqueuePolicy(
        val storageSaver: Boolean,
        val useQuota: Boolean = false,
        val targetAlbumMode: AlbumTargetMode = AlbumTargetMode.NONE,
        val customAlbumName: String? = null,
        val customAlbumNickname: String? = null,
        val allowDeleteAfterBackup: Boolean = false,
        val isManualTrigger: Boolean = false
    )

    internal fun enqueueScannedWithPolicy(
        scannedFiles: List<ScannedFile>,
        account: GoogleAccount,
        policy: EnqueuePolicy
    ) {
        if (scannedFiles.isEmpty()) return
        val result = enqueueIntoMemoryLocked(scannedFiles, account, policy)
        if (result.replacedIds.isNotEmpty() || result.persistedIds.isNotEmpty()) {
            queueDbScope.launch {
                if (result.replacedIds.isNotEmpty()) hashCache.removePendingItemsSync(result.replacedIds)
                syncPendingItemsNow(result.persistedIds)
            }
        }
        if (result.enqueuedCount > 0) {
            LumenLogger.i("UploadEngine") {
                "Enqueued ${result.enqueuedCount} files for ${LumenLogger.redact(account.email)} (${result.totalBytes / (1024 * 1024)}MB total). Total queue size: ${result.newQueueSize}"
            }
        }
        startQueue(account, policy.storageSaver, policy.useQuota)
    }

    private data class EnqueueBatchResult(
        val enqueuedCount: Int = 0,
        val totalBytes: Long = 0L,
        val newQueueSize: Int = 0,
        val persistedIds: List<String> = emptyList(),
        val replacedIds: List<String> = emptyList()
    )

    private fun enqueueIntoMemoryLocked(
        scannedFiles: List<ScannedFile>,
        account: GoogleAccount,
        policy: EnqueuePolicy
    ): EnqueueBatchResult = synchronized(_queue) {
        val currentQueue = _queue.value
        val uniqueFiles = filterUniqueNewFilesLocked(currentQueue, scannedFiles, account.email)
        if (uniqueFiles.isEmpty()) return@synchronized EnqueueBatchResult()

        val keysToEnqueue = uniqueFiles.map { "${account.email.lowercase()}:${it.file.absolutePath}" }.toSet()
        val newItems = uniqueFiles.map { sf ->
            UploadItem(
                id = UUID.randomUUID().toString(),
                filePath = sf.file.absolutePath,
                fileName = sf.file.name,
                fileSize = sf.size,
                status = UploadStatus.QUEUED,
                targetAlbumMode = policy.targetAlbumMode,
                customAlbumName = policy.customAlbumName,
                customAlbumNickname = policy.customAlbumNickname,
                accountEmail = account.email,
                originalFilePath = sf.originalFilePath ?: sf.file.absolutePath,
                // Capture the policy per item: a second account's items can join a queue
                // that was started for a first account (startQueue early-returns then),
                // so workers must read the flags from the item, not the queue args.
                storageSaver = policy.storageSaver,
                useQuota = policy.useQuota,
                allowDeleteAfterBackup = policy.allowDeleteAfterBackup,
                isManualTrigger = policy.isManualTrigger
            )
        }
        val (droppedOld, remainingQueue) = currentQueue.partition {
            "${(it.accountEmail ?: account.email).lowercase()}:${it.filePath}" in keysToEnqueue
        }
        val updatedQueue = ArrayList<UploadItem>(remainingQueue.size + newItems.size).apply {
            addAll(remainingQueue)
            addAll(newItems)
        }
        _queue.value = updatedQueue
        EnqueueBatchResult(
            enqueuedCount = newItems.size,
            totalBytes = newItems.sumOf { it.fileSize },
            newQueueSize = updatedQueue.size,
            persistedIds = newItems.map { it.id },
            replacedIds = droppedOld.map { it.id }
        )
    }

    fun enqueueFiles(
        files: List<File>,
        account: GoogleAccount,
        storageSaver: Boolean,
        useQuota: Boolean = false,
        targetAlbumMode: AlbumTargetMode = AlbumTargetMode.NONE,
        customAlbumName: String? = null,
        customAlbumNickname: String? = null,
        originalFilePaths: List<String?>? = null,
        allowDeleteAfterBackup: Boolean = false
    ) {
        val scanned = files.mapIndexed { index, file ->
            ScannedFile(file, file.length(), originalFilePaths?.getOrNull(index) ?: file.absolutePath)
        }
        enqueueScannedWithPolicy(
            scannedFiles = scanned,
            account = account,
            policy = EnqueuePolicy(
                storageSaver = storageSaver,
                useQuota = useQuota,
                targetAlbumMode = targetAlbumMode,
                customAlbumName = customAlbumName,
                customAlbumNickname = customAlbumNickname,
                allowDeleteAfterBackup = allowDeleteAfterBackup,
                isManualTrigger = false
            )
        )
    }

    fun enqueueScannedFiles(
        scannedFiles: List<ScannedFile>,
        account: GoogleAccount,
        storageSaver: Boolean,
        useQuota: Boolean = false,
        targetAlbumMode: AlbumTargetMode = AlbumTargetMode.NONE,
        customAlbumName: String? = null,
        customAlbumNickname: String? = null,
        allowDeleteAfterBackup: Boolean = false
    ) {
        enqueueScannedWithPolicy(
            scannedFiles = scannedFiles,
            account = account,
            policy = EnqueuePolicy(
                storageSaver = storageSaver,
                useQuota = useQuota,
                targetAlbumMode = targetAlbumMode,
                customAlbumName = customAlbumName,
                customAlbumNickname = customAlbumNickname,
                allowDeleteAfterBackup = allowDeleteAfterBackup,
                isManualTrigger = false
            )
        )
    }

    private fun syncPendingItemsToDb(ids: Collection<String>) {
        val targetIds = ids.toList()
        if (targetIds.isEmpty()) return
        queueDbScope.launch { syncPendingItemsNow(targetIds) }
    }

    private fun syncPendingItemsNow(ids: Collection<String>) {
        val toUpsert = mutableListOf<UploadItem>()
        val toDelete = mutableListOf<String>()
        synchronized(_queue) {
            val byId = _queue.value.associateBy { it.id }
            for (id in ids) {
                val cur = byId[id]
                if (cur != null && UploadHashCache.isPersistableQueueStatus(cur.status)) {
                    toUpsert.add(cur)
                } else {
                    toDelete.add(id)
                }
            }
        }
        if (toDelete.isNotEmpty()) hashCache.removePendingItemsSync(toDelete)
        if (toUpsert.isNotEmpty()) hashCache.upsertPendingItemsSync(toUpsert)
    }

    private fun filterUniqueNewFilesLocked(
        currentQueue: List<UploadItem>,
        scannedFiles: List<ScannedFile>,
        accountEmail: String
    ): List<ScannedFile> {
        val activeKeys = currentQueue
            .filter { isInFlightStatus(it.status) }
            .map { "${(it.accountEmail ?: accountEmail).lowercase()}:${it.filePath}" }
            .toSet()
        val seenInBatch = HashSet<String>()
        return scannedFiles.filter { sf ->
            val key = "${accountEmail.lowercase()}:${sf.file.absolutePath}"
            key !in activeKeys && seenInBatch.add(key)
        }
    }

    fun startQueue(
        account: GoogleAccount,
        storageSaver: Boolean,
        useQuota: Boolean = false
    ) {
        startQueue(account, storageSaver, useQuota, preservePauseState = false)
    }

    private fun startQueue(
        account: GoogleAccount,
        storageSaver: Boolean,
        useQuota: Boolean = false,
        preservePauseState: Boolean = false
    ) {
        val block = getAccountBlock(account.email)
        if (block != null && !hasEligibleQueuedItems(account.email)) {
            LumenLogger.i("UploadEngine") { "Skipped: account blocked (${block.kind})" }
            return
        }

        // Check-and-start must be atomic: auto-backup triggers (folder watcher, media job,
        // boot) and the UI can call this concurrently. Without the lock, two callers could both
        // launch a processQueue job, leaving one orphaned and impossible to cancel.
        synchronized(jobLock) {
            if (uploadJob?.isActive == true) return
            if (!hasEligibleQueuedItems(account.email)) return

            synchronized(_queue) {
                _completedCount.value = _queue.value.count { it.status == UploadStatus.COMPLETED }
                _skippedCount.value = _queue.value.count { it.status == UploadStatus.SKIPPED }
            }
            lastProgressEmitAt.clear()

            LumenLogger.i("UploadEngine") {
                "Starting upload queue for ${LumenLogger.redact(account.email)} (StorageSaver: $storageSaver, UseQuota: $useQuota)"
            }
            speedTracker.reset()
            _uploadSpeed.value = null
            if (!preservePauseState) {
                pausedFlag.set(false)
                _isPaused.value = false
            }
            _isUploading.value = true

            speedTickerJob?.cancel()
            val ticker = launchSpeedTicker()
            speedTickerJob = ticker

            lateinit var job: Job
            job = scope.launch(start = CoroutineStart.LAZY) {
                runQueueJob(job, ticker, account, storageSaver, useQuota)
            }
            uploadJob = job
            job.start()
        }
    }

    private fun launchSpeedTicker(): Job = scope.launch {
        while (isActive) {
            delay(500)
            if (_isUploading.value && !_isPaused.value) {
                val speed = speedTracker.tick()
                _uploadSpeed.value = if (_isUploading.value && !_isPaused.value) speed else null
            } else if (_isPaused.value) {
                _uploadSpeed.value = null
            }
        }
    }

    private suspend fun runQueueJob(
        job: Job,
        ticker: Job,
        account: GoogleAccount,
        storageSaver: Boolean,
        useQuota: Boolean
    ) {
        var finishedCleanly = false
        try {
            while (currentCoroutineContext().isActive) {
                processQueue(account)
            val stillActive = currentCoroutineContext().isActive
            // Re-check atomically under jobLock -> _queue so items enqueued right as
            // workers exited are drained instead of stranded behind a dying uploadJob.
            val shouldContinue = synchronized(jobLock) {
                uploadJob === job && stillActive && hasEligibleQueuedItems(account.email)
            }
                if (!shouldContinue) break
            }
            finishedCleanly = currentCoroutineContext().isActive
        } finally {
            ticker.cancel()
            // Only reset shared state if this job is still the current one and no new
            // eligible items arrived before jobLock was acquired.
            var relaunchNeeded = false
            val isCurrent = synchronized(jobLock) {
                if (uploadJob === job) {
                    uploadJob = null
                    if (speedTickerJob === ticker) speedTickerJob = null
                    if (finishedCleanly && hasEligibleQueuedItems(account.email)) {
                        relaunchNeeded = true
                        startQueue(account, storageSaver, useQuota, preservePauseState = true)
                        if (uploadJob == null) {
                            relaunchNeeded = false
                            clearPausedAndRuntimeState()
                        }
                    } else {
                        clearPausedAndRuntimeState()
                    }
                    true
                } else {
                    false
                }
            }
            LumenLogger.i("UploadEngine") { "Upload queue completed / finished" }
            if (isCurrent && finishedCleanly && !relaunchNeeded) {
                scope.launch(Dispatchers.Main) {
                    EasterEggsManager.checkLateNightToast(context)
                }
            }
        }
    }

    private fun clearPausedAndRuntimeState() {
        pausedFlag.set(false)
        _isPaused.value = false
        resetUploadRuntimeState()
    }

    private fun resetUploadRuntimeState() {
        speedTracker.reset()
        _uploadSpeed.value = null
        _isUploading.value = false
        _currentUploadingItem.value = null
        _conditionNotice.value = null
    }

    /** Detaches the current upload/ticker jobs (so their cleanup won't touch shared state) and cancels them. */
    private fun detachAndCancelJobs() {
        val (job, ticker) = synchronized(jobLock) {
            val pair = uploadJob to speedTickerJob
            uploadJob = null
            speedTickerJob = null
            pair
        }
        job?.cancel()
        ticker?.cancel()
    }

    fun pauseQueue() {
        val isActiveJob = synchronized(jobLock) { uploadJob?.isActive == true }
        if (!_isUploading.value && !isActiveJob) {
            pausedFlag.set(false)
            _isPaused.value = false
            return
        }
        LumenLogger.i("UploadEngine") { "Pausing upload queue in-place (preserving active chunks and progress)" }
        pausedFlag.set(true)
        _isPaused.value = true
        speedTracker.reset()
        _uploadSpeed.value = null
    }

    fun clearCompleted() {
        val removedPaths = mutableListOf<String>()
        val removedIds = mutableListOf<String>()
        synchronized(_queue) {
            val before = _queue.value.size
            val (keep, remove) = _queue.value.partition {
                it.status != UploadStatus.COMPLETED &&
                    it.status != UploadStatus.SKIPPED &&
                    it.status != UploadStatus.FAILED &&
                    it.status != UploadStatus.STOPPED
            }
            _queue.value = keep
            remove.forEach {
                removedPaths.add(it.filePath)
                removedIds.add(it.id)
            }
            _currentUploadingItem.value = getActiveUploadingItem()
            LumenLogger.i("UploadEngine") { "Cleared completed/stopped items (removed ${before - _queue.value.size} items)" }
        }
        if (removedIds.isNotEmpty() || removedPaths.isNotEmpty()) {
            queueDbScope.launch {
                if (removedIds.isNotEmpty()) hashCache.removePendingItemsSync(removedIds)
                removedPaths.forEach { path -> MediaFileReader.cleanupStagedFile(context, File(path)) }
            }
        }
    }

    fun retryFailedItems(itemIds: Set<String>) {
        if (itemIds.isEmpty()) return
        var retriedCount = 0
        val retriedIds = mutableListOf<String>()
        synchronized(_queue) {
            _queue.value = _queue.value.map { item ->
                if (item.id in itemIds && (item.status == UploadStatus.FAILED || item.status == UploadStatus.STOPPED)) {
                    retriedCount++
                    retriedIds.add(item.id)
                    item.copy(status = UploadStatus.QUEUED, error = null, bytesUploaded = 0L, isManualTrigger = true)
                } else item
            }
            _currentUploadingItem.value = getActiveUploadingItem()
        }
        if (retriedIds.isNotEmpty()) syncPendingItemsToDb(retriedIds)
        LumenLogger.i("UploadEngine") { "Re-queued $retriedCount failed/stopped items for retry" }
    }

    fun resumeQueue(
        account: GoogleAccount,
        storageSaver: Boolean,
        useQuota: Boolean = false
    ) {
        val wasPaused = pausedFlag.getAndSet(false)
        _isPaused.value = false
        val isActiveJob = synchronized(jobLock) { uploadJob?.isActive == true }
        if (isActiveJob) {
            if (wasPaused) {
                speedTracker.reset()
                LumenLogger.i("UploadEngine") { "Resumed paused upload queue in-place" }
            }
            return
        }
        val hasQueued = synchronized(_queue) {
            var found = false
            _queue.value = _queue.value.map {
                if (it.status == UploadStatus.QUEUED) {
                    found = true
                    it.copy(isManualTrigger = true)
                } else it
            }
            found
        }
        if (!hasQueued) return
        startQueue(account, storageSaver, useQuota)
    }

    fun cancelQueue() {
        cancelGeneration.incrementAndGet()
        val pendingCount = _queue.value.count { it.status == UploadStatus.QUEUED || it.status == UploadStatus.UPLOADING }
        LumenLogger.w("UploadEngine") { "Cancelling upload queue ($pendingCount pending items)" }
        pausedFlag.set(false)
        _isPaused.value = false
        detachAndCancelJobs()
        resetUploadRuntimeState()

        val removedPaths = mutableListOf<String>()
        synchronized(_queue) {
            val (keep, remove) = _queue.value.partition {
                it.status == UploadStatus.COMPLETED || it.status == UploadStatus.SKIPPED
            }
            _queue.value = keep
            remove.forEach { removedPaths.add(it.filePath) }
        }
        queueDbScope.launch {
            hashCache.clearPendingQueueSync()
            removedPaths.forEach { path -> MediaFileReader.cleanupStagedFile(context, File(path)) }
        }
    }

    private suspend fun waitIfPaused() {
        while (pausedFlag.get()) {
            currentCoroutineContext().ensureActive()
            delay(150)
        }
    }

    private suspend fun processQueue(account: GoogleAccount) {
        val concurrency = settingsRepository.settings.value.uploadThreads.coerceIn(1, 20)
        LumenLogger.i("UploadEngine") { "processQueue started with $concurrency concurrent worker threads" }

        coroutineScope {
            val workers = List(concurrency) { workerIndex ->
                launch { runWorkerLoop(workerIndex, account) }
            }
            workers.joinAll()
        }
    }

    private suspend fun runWorkerLoop(workerIndex: Int, fallbackAccount: GoogleAccount) {
        while (currentCoroutineContext().isActive) {
            waitIfPaused()
            val claimed = claimNextQueuedItem(fallbackAccount.email) ?: break
            val (nextItem, queueRemaining) = claimed
            val opId = "upl_${nextItem.id.take(8)}"
            LumenLogger.d("UploadEngine", opId = opId) {
                "Worker #$workerIndex picked item file='${nextItem.fileName}' size=${nextItem.fileSize}B queueRemaining=$queueRemaining"
            }

            if (!awaitUploadConditions(workerIndex, opId, nextItem.isManualTrigger)) break

            val itemAccountEmail = nextItem.accountEmail ?: fallbackAccount.email
            val itemAccount = accountRepository?.accounts?.value?.find { it.email.equals(itemAccountEmail, ignoreCase = true) }
                ?: fallbackAccount.takeIf { it.email.equals(itemAccountEmail, ignoreCase = true) }
            if (itemAccount == null) {
                updateItemError(nextItem.id, "Account $itemAccountEmail is no longer signed in")
                MediaFileReader.cleanupStagedFile(context, File(nextItem.filePath))
                continue
            }

            val tokenProvider: suspend () -> String = { authClient.getBearerToken(itemAccount) }
            try {
                uploadSingleItem(nextItem, tokenProvider, nextItem.storageSaver, nextItem.useQuota, itemAccountEmail, opId, workerIndex)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                LumenLogger.log(
                    level = LogLevel.ERROR,
                    tag = "UploadEngine",
                    opId = opId,
                    tr = e,
                    fileName = nextItem.fileName,
                    userMessage = "Unhandled error on item for account ${LumenLogger.redact(itemAccountEmail)}"
                ) { "Unhandled error on item for account ${LumenLogger.redact(itemAccountEmail)}: ${e.message}" }
                val errorMsg = if (e is AuthFailureException) {
                    "Authentication failed for $itemAccountEmail: ${e.message}"
                } else {
                    "Upload failed: ${e.message}"
                }
                updateItemError(nextItem.id, errorMsg)
            }
        }
    }

    private fun claimNextQueuedItem(fallbackAccountEmail: String): Pair<UploadItem, Int>? = synchronized(_queue) {
        val item = _queue.value.firstOrNull {
            it.status == UploadStatus.QUEUED && getAccountBlock(it.accountEmail ?: fallbackAccountEmail) == null
        } ?: return@synchronized null
        _queue.value = _queue.value.map {
            if (it.id == item.id) it.copy(status = UploadStatus.HASHING) else it
        }
        _currentUploadingItem.value = getActiveUploadingItem()
        val remaining = _queue.value.count { it.status == UploadStatus.QUEUED }
        item to remaining
    }

    private suspend fun awaitUploadConditions(
        workerIndex: Int,
        opId: String,
        isManualTrigger: Boolean
    ): Boolean {
        var lastLoggedNotice: String? = null
        while (currentCoroutineContext().isActive) {
            waitIfPaused()
            val settings = settingsRepository.settings.value
            val blockReason = BackupPolicyEvaluator.evaluate(
                settings = settings,
                snapshot = DeviceConditions.snapshot(context).copy(
                    isInternetAvailable = isInternetAvailable()
                ),
                isManualTrigger = isManualTrigger
            )
            if (blockReason != null) {
                val notice = blockReason.toDisplayMessage(context)
                _conditionNotice.value = notice
                if (lastLoggedNotice != notice) {
                    LumenLogger.w("UploadEngine", opId = opId) {
                        "Worker #$workerIndex waiting: $notice"
                    }
                    lastLoggedNotice = notice
                }
                delay(2000)
                continue
            }
            if (lastLoggedNotice != null) {
                LumenLogger.i("UploadEngine", opId = opId) {
                    "Worker #$workerIndex: Device constraints satisfied, proceeding"
                }
            }
            _conditionNotice.value = null
            return true
        }
        return false
    }

    private suspend fun uploadSingleItem(
        item: UploadItem,
        tokenProvider: suspend () -> String,
        storageSaver: Boolean,
        useQuota: Boolean,
        accountEmail: String,
        opId: String,
        workerIndex: Int
    ) {
        val overallStartTime = System.currentTimeMillis()
        LumenLogger.d("UploadEngine", opId = opId) {
            "Processing file='${item.fileName}' size=${item.fileSize}B on worker #$workerIndex"
        }
        updateItemStatus(item.id, UploadStatus.HASHING)

        val file = resolveReadableFileForUpload(item, overallStartTime, opId) ?: return
        val albumMatchPath = item.originalFilePath ?: item.filePath

        try {
            val nonMediaKind = com.reiux.lumen.util.MediaFileFormatValidator.detectNonMediaKind(file)
            if (nonMediaKind != null) {
                LumenLogger.w("UploadEngine", opId = opId) {
                    "Skipping non-media file '${item.fileName}' detected as $nonMediaKind"
                }
                updateItemError(item.id, "Unsupported file (appears to be a $nonMediaKind, not a photo or video)")
                return
            }
            val sha1Result = computeSha1OrFail(item, file, opId) ?: return
            waitIfPaused()
            if (trySkipViaDedup(item, file, sha1Result, tokenProvider, accountEmail, albumMatchPath, overallStartTime, opId)) {
                return
            }
            transferAndCommitWithRetry(
                item = item,
                file = file,
                sha1Result = sha1Result,
                tokenProvider = tokenProvider,
                storageSaver = storageSaver,
                useQuota = useQuota,
                accountEmail = accountEmail,
                albumMatchPath = albumMatchPath,
                overallStartTime = overallStartTime,
                opId = opId
            )
        } finally {
            cleanupItemSourceIfTerminal(item, file)
        }
    }

    private fun tryReadFirstCandidate(candidates: List<String>, fileName: String): Pair<File, String>? {
        for (candidate in candidates) {
            val file = MediaFileReader.getReadableFile(context, candidate, fileName)
            if (file != null && file.exists() && file.length() > 0) return file to candidate
            if (file != null && file.absolutePath != candidate) {
                MediaFileReader.cleanupStagedFile(context, file)
            }
        }
        return null
    }

    private suspend fun resolveReadableFileForUpload(item: UploadItem, overallStartTime: Long, opId: String): File? {
        // Retry reading up to 4 times (1s interval) to allow camera/writers to flush.
        // If a staged cache copy disappeared (startup sweep or staging budget eviction),
        // fall back to originalFilePath so retries recover instead of failing forever.
        val readCandidates = buildList {
            add(item.filePath)
            item.originalFilePath?.takeIf { it.isNotBlank() && it != item.filePath }?.let { add(it) }
        }
        for (attempt in 1..4) {
            val resolved = tryReadFirstCandidate(readCandidates, item.fileName)
            if (resolved != null) {
                val (file, readCandidate) = resolved
                if (readCandidate != item.filePath) {
                    LumenLogger.i("UploadEngine", opId = opId) {
                        "Read '${item.fileName}' from its original path after the staged copy was gone"
                    }
                }
                return file
            }
            if (attempt < 4) {
                LumenLogger.d("UploadEngine", opId = opId) { "File not ready, waiting for write flush (attempt $attempt/4)..." }
                delay(1000)
            }
        }
        val elapsed = System.currentTimeMillis() - overallStartTime
        LumenLogger.log(
            level = LogLevel.ERROR,
            tag = "UploadEngine",
            opId = opId,
            fileName = item.fileName,
            userMessage = "File cannot be read after 4 attempts (elapsedMs=$elapsed)"
        ) {
            "File cannot be read after 4 attempts: path=${item.filePath} " +
                "originalPath=${item.originalFilePath} elapsedMs=$elapsed"
        }
        updateItemError(item.id, "File cannot be read")
        // Never delete item.filePath here: a staged copy can be the only copy left,
        // and removing it breaks retries. Staging budget reclaims old copies when needed.
        return null
    }

    private suspend fun computeSha1OrFail(item: UploadItem, file: File, opId: String): Sha1Result? {
        val hashStart = System.currentTimeMillis()
        val result = try {
            calculateSha1(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LumenLogger.e("UploadEngine", opId = opId, tr = e) {
                "Hash calculation failed after ${System.currentTimeMillis() - hashStart}ms: ${e.message}"
            }
            updateItemError(item.id, "Hash calculation failed: ${e.message}")
            return null
        }
        LumenLogger.d("UploadEngine", opId = opId) {
            "Hashing complete algorithm=SHA-1 bytes=${file.length()} durationMs=${System.currentTimeMillis() - hashStart} sha1=${result.base64}"
        }
        return result
    }

    private suspend fun trySkipViaDedup(
        item: UploadItem,
        file: File,
        sha1Result: Sha1Result,
        tokenProvider: suspend () -> String,
        accountEmail: String,
        albumMatchPath: String,
        overallStartTime: Long,
        opId: String
    ): Boolean {
        val cachedMediaKey = hashCache.get(accountEmail, sha1Result.base64, file.length())
        if (!cachedMediaKey.isNullOrEmpty()) {
            LumenLogger.i("UploadEngine", opId = opId) {
                "Local cache HIT mediaKey=$cachedMediaKey reason=already_backed_up totalDurationMs=${System.currentTimeMillis() - overallStartTime}. Skipping upload."
            }
            waitIfPaused()
            albumSyncCoordinator.handleAlbumAssignmentWithTokenRefresh(tokenProvider, accountEmail, albumMatchPath, item, cachedMediaKey, opId)
            updateItemCompleted(item.id, cachedMediaKey, isSkipped = true)
            return true
        }
        LumenLogger.d("UploadEngine", opId = opId) { "Local cache MISS" }

        waitIfPaused()
        updateItemStatus(item.id, UploadStatus.CHECKING)
        LumenLogger.d("UploadEngine", opId = opId) { "Remote dedup check START sha1=${sha1Result.base64}" }

        val bearerToken = try {
            tokenProvider()
        } catch (e: AuthFailureException) {
            triggerAccountBlock(accountEmail, e.kind, e.rawDetail, e.retryAfterSec)
            throw e
        }

        waitIfPaused()
        val remoteCheckStart = System.currentTimeMillis()
        val existingMediaKey = findRemoteMediaByHashWithRateLimit(
            tokenProvider = tokenProvider,
            bearerToken = bearerToken,
            accountEmail = accountEmail,
            sha1Bytes = sha1Result.bytes,
            opId = opId,
            onNetworkError = { e ->
                LumenLogger.w("UploadEngine", opId = opId, tr = e) {
                    "Remote dedup check network error durationMs=${System.currentTimeMillis() - remoteCheckStart}: ${e.message}"
                }
            }
        )
        val remoteCheckDuration = System.currentTimeMillis() - remoteCheckStart
        waitIfPaused()

        if (!existingMediaKey.isNullOrEmpty()) {
            LumenLogger.i("UploadEngine", opId = opId) {
                "Remote dedup HIT in Google Photos cloud mediaKey=$existingMediaKey checkDurationMs=$remoteCheckDuration totalDurationMs=${System.currentTimeMillis() - overallStartTime}. Skipping upload."
            }
            waitIfPaused()
            albumSyncCoordinator.handleAlbumAssignmentWithTokenRefresh(tokenProvider, accountEmail, albumMatchPath, item, existingMediaKey, opId)
            cacheMediaKey(accountEmail, sha1Result.base64, existingMediaKey, file, sourceKind = "DEDUP_REMOTE")
            updateItemCompleted(item.id, existingMediaKey, isSkipped = true)
            return true
        }
        LumenLogger.d("UploadEngine", opId = opId) { "Remote dedup MISS checkDurationMs=$remoteCheckDuration" }
        return false
    }

    private suspend fun transferAndCommitWithRetry(
        item: UploadItem,
        file: File,
        sha1Result: Sha1Result,
        tokenProvider: suspend () -> String,
        storageSaver: Boolean,
        useQuota: Boolean,
        accountEmail: String,
        albumMatchPath: String,
        overallStartTime: Long,
        opId: String
    ) {
        var currentAttempt = 0
        val maxAttempts = 3
        var lastError: Exception? = null
        var tokenRefreshRetryUsed = false
        var committedMediaKey: String? = null
        var hadPriorCommitAttempt = false

        while (currentAttempt < maxAttempts) {
            currentAttempt++
            try {
                val alreadyCommittedKey = committedMediaKey
                if (!alreadyCommittedKey.isNullOrEmpty()) {
                    finalizeCommittedUpload(item, file, alreadyCommittedKey, tokenProvider, accountEmail, albumMatchPath, opId)
                    return
                }

                val activeToken = tokenProvider()
                // Check if file was already registered by Google Photos before starting a full re-upload
                if (currentAttempt > 1 || hadPriorCommitAttempt) {
                    val retryCheckKey = checkRemoteMediaAfterPriorAttempt(activeToken, tokenProvider, accountEmail, sha1Result.bytes, currentAttempt, maxAttempts, opId)
                    if (!retryCheckKey.isNullOrEmpty()) {
                        LumenLogger.i("UploadEngine", opId = opId) {
                            "Ambiguous commit recovery HIT: File was registered by server mediaKey=$retryCheckKey. Skipping re-upload."
                        }
                        committedMediaKey = retryCheckKey
                        cacheMediaKey(accountEmail, sha1Result.base64, retryCheckKey, file)
                        finalizeCommittedUpload(item, file, retryCheckKey, tokenProvider, accountEmail, albumMatchPath, opId)
                        return
                    }
                }

                waitIfPaused()
                val mediaKey = streamAndCommitOnce(
                    item = item,
                    file = file,
                    sha1Result = sha1Result,
                    activeToken = activeToken,
                    tokenProvider = tokenProvider,
                    storageSaver = storageSaver,
                    useQuota = useQuota,
                    accountEmail = accountEmail,
                    attempt = currentAttempt,
                    maxAttempts = maxAttempts,
                    opId = opId,
                    onCommitStarted = { hadPriorCommitAttempt = true }
                ) ?: return

                // Stage 6: Cache uploaded mediaKey locally BEFORE album assignment so a transient
                // album error or TOKEN_EXPIRED cannot lose the confirmed mediaKey or re-upload bytes
                committedMediaKey = mediaKey
                cacheMediaKey(accountEmail, sha1Result.base64, mediaKey, file)
                finalizeCommittedUpload(item, file, mediaKey, tokenProvider, accountEmail, albumMatchPath, opId)
                LumenLogger.i("UploadEngine", opId = opId) {
                    "Upload SUCCESS mediaKey=$mediaKey totalDurationMs=${System.currentTimeMillis() - overallStartTime} attempts=$currentAttempt"
                }
                return
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                lastError = e

                if (committedMediaKey == null && shouldAttemptCommitRecovery(e, getItemStatus(item.id))) {
                    val recovered = tryRecoverPostCommitFailure(
                        item, file, sha1Result, tokenProvider, accountEmail, albumMatchPath, overallStartTime, opId, e
                    )
                    if (recovered.completed) return
                    if (recovered.committedKey != null) committedMediaKey = recovered.committedKey
                    if (recovered.albumError != null) lastError = recovered.albumError
                }

                val activeErr = lastError ?: e
                if (activeErr is AuthFailureException) {
                    if (activeErr.kind == AuthFailureKind.TOKEN_EXPIRED) {
                        LumenLogger.w("UploadEngine", opId = opId) { "Token expired. Invalidating cache and retrying..." }
                        authClient.invalidateCache(accountEmail)
                        if (!tokenRefreshRetryUsed) {
                            tokenRefreshRetryUsed = true
                            currentAttempt--
                        }
                    } else if (activeErr.kind == AuthFailureKind.SIGN_IN_REQUIRED ||
                        activeErr.kind == AuthFailureKind.ACCOUNT_RESTRICTED ||
                        activeErr.kind == AuthFailureKind.RATE_LIMITED
                    ) {
                        triggerAccountBlock(accountEmail, activeErr.kind, activeErr.rawDetail, activeErr.retryAfterSec)
                        throw activeErr
                    }
                }

                if (activeErr is com.reiux.lumen.util.MediaRejectedException) {
                    LumenLogger.e("UploadEngine", opId = opId) {
                        "Upload rejected permanently by server (no retry): ${activeErr.message}"
                    }
                    updateItemError(item.id, activeErr.message ?: "Unsupported or corrupted media file")
                    return
                }
                if (activeErr.message?.contains("Target album no longer exists") == true) break

                if (currentAttempt < maxAttempts) {
                    val backoffDelayMs = computeRetryDelayMs(currentAttempt)
                    LumenLogger.w("UploadEngine", opId = opId, tr = activeErr) {
                        "Upload attempt $currentAttempt/$maxAttempts failed: ${activeErr.message}. Retrying in ${backoffDelayMs}ms..."
                    }
                    delay(backoffDelayMs)
                } else {
                    LumenLogger.e("UploadEngine", opId = opId, tr = activeErr) {
                        "Upload FAILED after $maxAttempts attempts totalDurationMs=${System.currentTimeMillis() - overallStartTime} reason=${activeErr.message}"
                    }
                }
            }
        }
        updateItemError(item.id, "Upload failed after $maxAttempts attempts: ${lastError?.message}")
    }

    private suspend fun checkRemoteMediaAfterPriorAttempt(
        activeToken: String,
        tokenProvider: suspend () -> String,
        accountEmail: String,
        sha1Bytes: ByteArray,
        currentAttempt: Int,
        maxAttempts: Int,
        opId: String
    ): String? {
        LumenLogger.d("UploadEngine", opId = opId) {
            "Retrying upload attempt $currentAttempt/$maxAttempts. Checking if file was registered by server during previous commit..."
        }
        return try {
            photosClient.findRemoteMediaByHash(activeToken, sha1Bytes, opId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ae: AuthFailureException) {
            if (ae.kind == AuthFailureKind.TOKEN_EXPIRED) {
                authClient.invalidateCache(accountEmail)
                val refreshed = tokenProvider()
                try { photosClient.findRemoteMediaByHash(refreshed, sha1Bytes, opId) } catch (ce2: CancellationException) { throw ce2 } catch (_: Exception) { null }
            } else if (ae.kind == AuthFailureKind.SIGN_IN_REQUIRED ||
                ae.kind == AuthFailureKind.ACCOUNT_RESTRICTED ||
                ae.kind == AuthFailureKind.RATE_LIMITED
            ) {
                triggerAccountBlock(accountEmail, ae.kind, ae.rawDetail, ae.retryAfterSec)
                throw ae
            } else null
        } catch (_: Exception) { null }
    }

    private suspend fun streamAndCommitOnce(
        item: UploadItem,
        file: File,
        sha1Result: Sha1Result,
        activeToken: String,
        tokenProvider: suspend () -> String,
        storageSaver: Boolean,
        useQuota: Boolean,
        accountEmail: String,
        attempt: Int,
        maxAttempts: Int,
        opId: String,
        onCommitStarted: () -> Unit
    ): String? {
        updateItemStatus(item.id, UploadStatus.UPLOADING)
        LumenLogger.d("UploadEngine", opId = opId) {
            "Requesting upload token attempt=$attempt/$maxAttempts size=${file.length()}B"
        }
        val uploadToken = photosClient.getUploadToken(activeToken, sha1Result.base64, file.length(), opId)
        LumenLogger.d("UploadEngine", opId = opId) { "Upload token acquired successfully" }
        LumenLogger.i("UploadEngine", opId = opId) { "Streaming binary bytes (${file.length()} bytes)..." }

        var lastSentBytes = 0L
        var lastLoggedPercent = 0
        val streamStartTime = System.currentTimeMillis()
        val commitToken = photosClient.uploadFile(
            uploadToken = uploadToken,
            file = file,
            bearerToken = activeToken,
            opId = opId,
            isPaused = { pausedFlag.get() },
            tokenProvider = tokenProvider,
            onInvalidateToken = { authClient.invalidateCache(accountEmail) }
        ) { bytesSent, total ->
            val delta = bytesSent - lastSentBytes
            if (delta > 0) {
                speedTracker.addBytes(delta)
                lastSentBytes = bytesSent
                updateItemProgress(item.id, bytesSent)
            }
            val percent = if (total > 0) ((bytesSent * 100) / total).toInt() else 0
            if (percent >= lastLoggedPercent + 10 || (percent == 100 && lastLoggedPercent < 100)) {
                lastLoggedPercent = (percent / 10) * 10
                val elapsedSec = (System.currentTimeMillis() - streamStartTime).coerceAtLeast(1) / 1000.0
                val speedBps = if (elapsedSec > 0) (bytesSent / elapsedSec) else 0.0
                val speedStr = if (speedBps >= 1024 * 1024) {
                    String.format(Locale.US, "%.1f MB/s", speedBps / (1024 * 1024))
                } else {
                    String.format(Locale.US, "%.1f KB/s", speedBps / 1024)
                }
                LumenLogger.v("UploadEngine", opId = opId) {
                    "Bytes streamed: $percent% ($bytesSent/$total bytes) speed=$speedStr elapsed=${String.format(Locale.US, "%.1fs", elapsedSec)}"
                }
            }
        }

        if (getAccountBlock(accountEmail) != null) return null
        waitIfPaused()
        if (getAccountBlock(accountEmail) != null) return null

        updateItemStatus(item.id, UploadStatus.COMMITTING)
        onCommitStarted()
        LumenLogger.d("UploadEngine", opId = opId) {
            "Commit request START fileName='${item.fileName}' storageSaver=$storageSaver useQuota=$useQuota"
        }

        val commitStart = System.currentTimeMillis()
        val commitBearerToken = try {
            tokenProvider()
        } catch (e: AuthFailureException) {
            if (e.kind == AuthFailureKind.SIGN_IN_REQUIRED ||
                e.kind == AuthFailureKind.ACCOUNT_RESTRICTED ||
                e.kind == AuthFailureKind.RATE_LIMITED
            ) {
                triggerAccountBlock(accountEmail, e.kind, e.rawDetail, e.retryAfterSec)
            }
            throw e
        }
        val mediaKey = photosClient.commitUpload(
            commitBearerToken,
            commitToken,
            item.fileName,
            sha1Result.bytes,
            file.lastModified() / 1000,
            storageSaver,
            useQuota,
            opId
        )
        LumenLogger.d("UploadEngine", opId = opId) {
            "Commit response SUCCESS mediaKey=$mediaKey durationMs=${System.currentTimeMillis() - commitStart}"
        }
        return mediaKey
    }

    private data class PostCommitRecoveryResult(
        val completed: Boolean,
        val committedKey: String? = null,
        val albumError: Exception? = null
    )

    private suspend fun tryRecoverPostCommitFailure(
        item: UploadItem,
        file: File,
        sha1Result: Sha1Result,
        tokenProvider: suspend () -> String,
        accountEmail: String,
        albumMatchPath: String,
        overallStartTime: Long,
        opId: String,
        cause: Exception
    ): PostCommitRecoveryResult {
        LumenLogger.w("UploadEngine", opId = opId) {
            "Commit failed (${cause.message}). Checking if Google Photos server committed the media..."
        }
        val postCommitKey = try {
            val freshToken = tokenProvider()
            photosClient.findRemoteMediaByHash(freshToken, sha1Result.bytes, opId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (ae: AuthFailureException) {
            if (ae.kind == AuthFailureKind.TOKEN_EXPIRED) {
                authClient.invalidateCache(accountEmail)
                val refreshed = tokenProvider()
                try { photosClient.findRemoteMediaByHash(refreshed, sha1Result.bytes, opId) } catch (ce2: CancellationException) { throw ce2 } catch (_: Exception) { null }
            } else null
        } catch (_: Exception) { null }

        if (postCommitKey.isNullOrEmpty()) return PostCommitRecoveryResult(completed = false)

        LumenLogger.i("UploadEngine", opId = opId) {
            "Ambiguous commit recovery SUCCESS: Server registered mediaKey=$postCommitKey despite network drop. Duration: ${System.currentTimeMillis() - overallStartTime}ms."
        }
        cacheMediaKey(accountEmail, sha1Result.base64, postCommitKey, file)
        return try {
            finalizeCommittedUpload(item, file, postCommitKey, tokenProvider, accountEmail, albumMatchPath, opId)
            PostCommitRecoveryResult(completed = true, committedKey = postCommitKey)
        } catch (albumErr: Exception) {
            if (albumErr is CancellationException) throw albumErr
            LumenLogger.w("UploadEngine", opId = opId, tr = albumErr) {
                "Album assignment after commit recovery failed: ${albumErr.message}"
            }
            PostCommitRecoveryResult(completed = false, committedKey = postCommitKey, albumError = albumErr)
        }
    }

    private suspend fun finalizeCommittedUpload(
        item: UploadItem,
        file: File,
        mediaKey: String,
        tokenProvider: suspend () -> String,
        accountEmail: String,
        albumMatchPath: String,
        opId: String
    ) {
        albumSyncCoordinator.handleAlbumAssignmentWithTokenRefresh(tokenProvider, accountEmail, albumMatchPath, item, mediaKey, opId)
        updateItemCompleted(item.id, mediaKey, isSkipped = false)
        handlePostBackupDeletion(item, file, opId)
        val (_, milestoneTriggered) = settingsRepository.recordRealUploads(1)
        if (milestoneTriggered != null) {
            scope.launch(Dispatchers.Main) {
                EasterEggsManager.checkMilestoneToast(context, milestoneTriggered)
            }
        }
    }

    private suspend fun cacheMediaKey(
        accountEmail: String,
        sha1B64: String,
        mediaKey: String,
        file: File,
        sourceKind: String = "UPLOADED"
    ) {
        hashCache.put(
            HashCacheEntry(
                accountEmail = accountEmail,
                sha1B64 = sha1B64,
                mediaKey = mediaKey,
                fileSize = file.length(),
                mtime = file.lastModified() / 1000,
                mediaType = FolderFilterMatcher.inferMediaType(file.name),
                sourceKind = sourceKind
            )
        )
    }

    private fun cleanupItemSourceIfTerminal(item: UploadItem, file: File) {
        val finalStatus = getItemStatus(item.id)
        val shouldCleanupItemSource = finalStatus == UploadStatus.COMPLETED || finalStatus == UploadStatus.SKIPPED
        if (shouldCleanupItemSource) {
            MediaFileReader.cleanupStagedFile(context, file)
            if (file.absolutePath != item.filePath) MediaFileReader.cleanupStagedFile(context, File(item.filePath))
        } else if (finalStatus == null && file.absolutePath != item.filePath) {
            MediaFileReader.cleanupStagedFile(context, file)
        }
    }

    private suspend fun findRemoteMediaByHashWithRateLimit(
        tokenProvider: suspend () -> String,
        bearerToken: String,
        accountEmail: String,
        sha1Bytes: ByteArray,
        opId: String,
        onNetworkError: (Exception) -> Unit
    ): String? {
        val waitMs = remoteDedupMutex.withLock {
            val now = System.currentTimeMillis()
            val elapsed = now - lastRemoteDedupTime
            val needed = if (elapsed < 60) 60 - elapsed else 0L
            lastRemoteDedupTime = now + needed
            needed
        }
        if (waitMs > 0) delay(waitMs)

        return try {
            photosClient.findRemoteMediaByHash(bearerToken, sha1Bytes, opId)
        } catch (e: AuthFailureException) {
            handleRemoteDedupAuthFailure(e, tokenProvider, accountEmail, sha1Bytes, opId, onNetworkError)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            onNetworkError(e)
            null
        }
    }

    private suspend fun handleRemoteDedupAuthFailure(
        error: AuthFailureException,
        tokenProvider: suspend () -> String,
        accountEmail: String,
        sha1Bytes: ByteArray,
        opId: String,
        onNetworkError: (Exception) -> Unit
    ): String? {
        if (error.kind == AuthFailureKind.TOKEN_EXPIRED) {
            authClient.invalidateCache(accountEmail)
            return try {
                photosClient.findRemoteMediaByHash(tokenProvider(), sha1Bytes, opId)
            } catch (retryErr: AuthFailureException) {
                if (retryErr.kind == AuthFailureKind.SIGN_IN_REQUIRED ||
                    retryErr.kind == AuthFailureKind.ACCOUNT_RESTRICTED ||
                    retryErr.kind == AuthFailureKind.RATE_LIMITED
                ) {
                    triggerAccountBlock(accountEmail, retryErr.kind, retryErr.rawDetail, retryErr.retryAfterSec)
                    throw retryErr
                }
                null
            } catch (retryErr: Exception) {
                if (retryErr is CancellationException) throw retryErr
                onNetworkError(retryErr)
                null
            }
        }
        if (error.kind == AuthFailureKind.SIGN_IN_REQUIRED ||
            error.kind == AuthFailureKind.ACCOUNT_RESTRICTED ||
            error.kind == AuthFailureKind.RATE_LIMITED
        ) {
            triggerAccountBlock(accountEmail, error.kind, error.rawDetail, error.retryAfterSec)
            throw error
        }
        return null
    }

    private fun stopPendingItemsForMissingAlbum(accountEmail: String, rawTitle: String) {
        val stoppedIds = mutableListOf<String>()
        val matchesActiveOverride = isMissingAlbumMatchingActiveOverride(accountEmail, rawTitle)
        synchronized(_queue) {
            val folders = settingsRepository.getFoldersForAccount(accountEmail)
            _queue.value = _queue.value.map { qItem ->
                if (shouldStopQueuedItemForMissingAlbum(qItem, accountEmail, rawTitle, matchesActiveOverride, folders)) {
                    stoppedIds.add(qItem.id)
                    qItem.copy(status = UploadStatus.STOPPED, error = "Album not found in Google Photos")
                } else qItem
            }
        }
        if (stoppedIds.isNotEmpty()) syncPendingItemsToDb(stoppedIds)
    }

    private fun isMissingAlbumMatchingActiveOverride(accountEmail: String, rawTitle: String): Boolean {
        val activeOverride = settingsRepository.settings.value.activeAlbumOverride?.takeIf { it.isActive() } ?: return false
        val emailOk = activeOverride.accountEmail.isNullOrBlank() ||
            activeOverride.accountEmail.equals(accountEmail, ignoreCase = true)
        return emailOk && activeOverride.albumTitle.equals(rawTitle, ignoreCase = true)
    }

    private fun shouldStopQueuedItemForMissingAlbum(
        qItem: UploadItem,
        accountEmail: String,
        rawTitle: String,
        matchesActiveOverride: Boolean,
        folders: List<BackupFolder>
    ): Boolean {
        if (qItem.status != UploadStatus.QUEUED) return false
        if (!(qItem.accountEmail ?: accountEmail).equals(accountEmail, ignoreCase = true)) return false
        if (qItem.customAlbumName == rawTitle || qItem.customAlbumNickname == rawTitle) return true
        if (qItem.targetAlbumMode != AlbumTargetMode.NONE) return false
        if (matchesActiveOverride) return true
        val checkPath = qItem.originalFilePath ?: qItem.filePath
        return folders.any { f ->
            val matchesName = f.customAlbumName == rawTitle ||
                f.customAlbumNickname == rawTitle ||
                (f.targetAlbumMode == AlbumTargetMode.AUTO_FOLDER_NAME && f.displayName == rawTitle)
            f.enabled && matchesName && FolderWatcherManager.isPathMatchingFolder(checkPath, f)
        }
    }

    private fun handlePostBackupDeletion(item: UploadItem, file: File, opId: String) {
        postBackupCleaner.handlePostBackupDeletion(item, file, opId) { canonicalTargetPath ->
            synchronized(_queue) {
                _queue.value.any { other ->
                    if (other.id == item.id || !isInFlightStatus(other.status)) return@any false
                    PostBackupCleaner.canonicalize(File(other.originalFilePath ?: other.filePath)) == canonicalTargetPath
                }
            }
        }
    }

    private fun isInFlightStatus(status: UploadStatus): Boolean =
        status == UploadStatus.QUEUED ||
            status == UploadStatus.HASHING ||
            status == UploadStatus.CHECKING ||
            status == UploadStatus.UPLOADING ||
            status == UploadStatus.COMMITTING

    private fun hasEligibleQueuedItems(fallbackAccountEmail: String): Boolean = synchronized(_queue) {
        _queue.value.any {
            it.status == UploadStatus.QUEUED && peekAccountBlock(it.accountEmail ?: fallbackAccountEmail) == null
        }
    }

    private fun getActiveUploadingItem(): UploadItem? {
        val q = _queue.value
        return q.firstOrNull { it.status == UploadStatus.UPLOADING }
            ?: q.firstOrNull { it.status == UploadStatus.COMMITTING }
            ?: q.firstOrNull { it.status == UploadStatus.CHECKING }
            ?: q.firstOrNull { it.status == UploadStatus.HASHING }
    }

    private fun getItemStatus(id: String): UploadStatus? = synchronized(_queue) {
        _queue.value.firstOrNull { it.id == id }?.status
    }

    private fun updateItemStatus(id: String, status: UploadStatus) {
        val isTerminalTarget = status == UploadStatus.COMPLETED ||
            status == UploadStatus.SKIPPED ||
            status == UploadStatus.FAILED ||
            status == UploadStatus.STOPPED
        synchronized(_queue) {
            var changed = false
            _queue.value = _queue.value.map {
                if (it.id == id && (isTerminalTarget || (it.status != UploadStatus.FAILED && it.status != UploadStatus.STOPPED))) {
                    changed = true
                    it.copy(status = status)
                } else it
            }
            if (changed) _currentUploadingItem.value = getActiveUploadingItem()
        }
    }

    private fun updateItemProgress(id: String, bytesUploaded: Long) {
        synchronized(_queue) {
            // Called once per 32KB chunk by the upload client. Rebuilding the whole queue
            // (O(N) .map + active-item scan + StateFlow re-emit) per chunk made the UI jank
            // on large batches, so throttle to one emission per item per ~250ms. Status
            // transitions still go through updateItemStatus(), which emits immediately.
            val current = _queue.value.firstOrNull { it.id == id } ?: return
            if (current.status == UploadStatus.FAILED || current.status == UploadStatus.STOPPED) return
            val now = System.currentTimeMillis()
            val last = lastProgressEmitAt[id] ?: 0L
            if (now - last < 250L) return
            lastProgressEmitAt[id] = now
            _queue.value = _queue.value.map {
                if (it.id == id && it.status != UploadStatus.FAILED && it.status != UploadStatus.STOPPED) {
                    it.copy(bytesUploaded = bytesUploaded)
                } else it
            }
            _currentUploadingItem.value = getActiveUploadingItem()
        }
    }

    private fun updateItemCompleted(id: String, mediaKey: String, isSkipped: Boolean) {
        val status = if (isSkipped) UploadStatus.SKIPPED else UploadStatus.COMPLETED
        synchronized(_queue) {
            lastProgressEmitAt.remove(id)
            _queue.value = _queue.value.map {
                if (it.id == id) it.copy(status = status, mediaKey = mediaKey, bytesUploaded = it.fileSize) else it
            }
            _currentUploadingItem.value = getActiveUploadingItem()
        }
        syncPendingItemsToDb(listOf(id))
        if (isSkipped) _skippedCount.update { it + 1 } else _completedCount.update { it + 1 }
    }

    private fun updateItemError(id: String, error: String) {
        synchronized(_queue) {
            lastProgressEmitAt.remove(id)
            _queue.value = _queue.value.map {
                if (it.id == id) it.copy(status = UploadStatus.FAILED, error = error) else it
            }
            _currentUploadingItem.value = getActiveUploadingItem()
        }
        syncPendingItemsToDb(listOf(id))
    }

    companion object {
        const val ALBUM_SYNC_BATCH_SIZE = 50

        internal fun isEligibleForPostBackupDeletion(
            item: UploadItem,
            targetPath: String,
            configuredFolders: List<BackupFolder>,
            deleteAfterBackupSetting: Boolean,
            stagingDirCanonicalPrefix: String
        ): Boolean = PostBackupCleaner.isEligibleForPostBackupDeletion(
            item = item,
            targetPath = targetPath,
            configuredFolders = configuredFolders,
            deleteAfterBackupSetting = deleteAfterBackupSetting,
            stagingDirCanonicalPrefix = stagingDirCanonicalPrefix
        )

        internal fun computeAlbumSyncBatches(mediaKeys: List<String>, batchSize: Int = ALBUM_SYNC_BATCH_SIZE): List<List<String>> {
            if (mediaKeys.isEmpty()) return emptyList()
            val safeSize = batchSize.coerceAtLeast(1)
            return mediaKeys.distinct().chunked(safeSize)
        }

        internal fun shouldAttemptCommitRecovery(error: Throwable, status: UploadStatus?): Boolean {
            if (status != UploadStatus.COMMITTING) return false
            if (error is AuthFailureException) {
                val kind = error.kind
                if (kind == AuthFailureKind.ACCOUNT_RESTRICTED ||
                    kind == AuthFailureKind.SIGN_IN_REQUIRED ||
                    kind == AuthFailureKind.RATE_LIMITED ||
                    kind == AuthFailureKind.TOKEN_EXPIRED
                ) {
                    return false
                }
            }
            return true
        }

        internal fun computeRetryDelayMs(attempt: Int): Long {
            val base = (attempt * 2000L).coerceAtMost(6000L)
            val jitter = kotlin.random.Random.nextLong(250L, 1000L)
            return base + jitter
        }
    }
}
