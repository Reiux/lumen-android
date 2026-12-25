package com.reiux.lumen.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.reiux.lumen.BuildConfig
import com.reiux.lumen.LumenApplication
import com.reiux.lumen.R
import com.reiux.lumen.data.model.AccountBlock
import com.reiux.lumen.data.model.AlbumTargetMode
import com.reiux.lumen.data.model.AuthFailureKind
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.BackupSettings
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.model.UpdateInfo
import com.reiux.lumen.util.LocalMediaFolder
import com.reiux.lumen.data.model.UploadItem
import com.reiux.lumen.data.model.UploadStatus
import com.reiux.lumen.data.model.WhatsNewCatalog
import com.reiux.lumen.data.network.GoogleAlbum
import com.reiux.lumen.data.network.GooglePhotosClient
import com.reiux.lumen.data.repository.AlbumSyncState
import com.reiux.lumen.data.repository.SettingsRepository
import com.reiux.lumen.ui.components.NavDestination
import com.reiux.lumen.ui.demo.DemoModeController
import com.reiux.lumen.ui.demo.createDemoModeController
import com.reiux.lumen.util.ConnectivityObserver
import com.reiux.lumen.util.DeviceConditions
import com.reiux.lumen.util.LoggingSelfTest
import com.reiux.lumen.util.LumenLogger
import com.reiux.lumen.util.MediaFileReader
import com.reiux.lumen.util.ScanProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

sealed class ScanState {
    object Idle : ScanState()
    data class Scanning(
        val filesFound: Int,
        val foldersScanned: Int,
        val currentFolderName: String
    ) : ScanState()
    data class Done(val totalFilesFound: Int) : ScanState()
}

data class ShareUploadBatch(
    val batchId: String = UUID.randomUUID().toString(),
    val uris: List<Uri>
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LumenApplication
    val accountRepo = app.accountRepository
    val settingsRepo = app.settingsRepository
    val uploadRepo = app.uploadRepository

    private val demoMode: DemoModeController = createDemoModeController(app, viewModelScope)
    private val updateCoordinator = AppUpdateCoordinator(app, settingsRepo, viewModelScope)
    private val connectivityObserver = ConnectivityObserver(application)

    val isSecureStorageAvailable = accountRepo.isSecureStorageAvailable
    var secureStorageWarningShown = false
    var hasRequestedMediaLocationUpgrade: Boolean = false

    private val _selectedDestination = MutableStateFlow(NavDestination.BACKUP)
    val selectedDestination: StateFlow<NavDestination> = _selectedDestination.asStateFlow()

    // Held in ViewModel to survive fold/rotation
    private val _incomingShareBatch = MutableStateFlow<ShareUploadBatch?>(null)
    val incomingShareBatch: StateFlow<ShareUploadBatch?> = _incomingShareBatch.asStateFlow()

    private val _queuedShareReplacement = MutableStateFlow<ShareUploadBatch?>(null)
    val queuedShareReplacement: StateFlow<ShareUploadBatch?> = _queuedShareReplacement.asStateFlow()

    private val _pendingShowUpdate = MutableStateFlow(false)
    val pendingShowUpdate: StateFlow<Boolean> = _pendingShowUpdate.asStateFlow()

    private val _pendingShortcutAction = MutableStateFlow<String?>(null)
    val pendingShortcutAction: StateFlow<String?> = _pendingShortcutAction.asStateFlow()

    val isMockMode: StateFlow<Boolean> = demoMode.isMockMode
    val isShowcaseMode: StateFlow<Boolean> = demoMode.isShowcaseMode
    val simulateOffline: StateFlow<Boolean> = demoMode.simulateOffline
    val simulateMissingAlbum: StateFlow<Boolean> = demoMode.simulateMissingAlbum
    val mockSwipeNudgeNonce: StateFlow<Int> = demoMode.swipeNudgeNonce
    val scrollToAccountForNudge: StateFlow<Boolean> = demoMode.scrollToAccountForNudge
    val mockForcedPunTitle: StateFlow<String?> = demoMode.forcedPunTitle
    val mockEmptyStateSubtitle: StateFlow<String?> = demoMode.emptyStateSubtitle
    val mockLightsOffNonce: StateFlow<Int> = demoMode.lightsOffNonce
    val mockShakeFlickerNonce: StateFlow<Int> = demoMode.shakeFlickerNonce

    val isOnline: StateFlow<Boolean> = combine(
        connectivityObserver.isConnected,
        demoMode.simulateOffline
    ) { connected, simOffline ->
        connected && !simOffline
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val updateInfo: StateFlow<UpdateInfo?> = updateCoordinator.updateInfo
    val updateDownloadProgress: StateFlow<Int> = updateCoordinator.updateDownloadProgress
    val updateDownloadError: StateFlow<String?> = updateCoordinator.updateDownloadError
    val showUpdateSheet: StateFlow<Boolean> = updateCoordinator.showUpdateSheet

    private val _showPostUpdateWhatsNewSheet = MutableStateFlow(false)
    val showPostUpdateWhatsNewSheet: StateFlow<Boolean> = _showPostUpdateWhatsNewSheet.asStateFlow()
    private var isWhatsNewSheetPreview = false

    private val _remoteAlbums = MutableStateFlow<List<GoogleAlbum>>(emptyList())
    val remoteAlbums: StateFlow<List<GoogleAlbum>> = _remoteAlbums.asStateFlow()

    private val _isFetchingAlbums = MutableStateFlow(false)
    val isFetchingAlbums: StateFlow<Boolean> = _isFetchingAlbums.asStateFlow()

    private val _isAddingAccount = MutableStateFlow(false)
    val isAddingAccount: StateFlow<Boolean> = _isAddingAccount.asStateFlow()

    private val _addAccountError = MutableStateFlow<String?>(null)
    val addAccountError: StateFlow<String?> = _addAccountError.asStateFlow()

    private val _scanState = MutableStateFlow<ScanState>(ScanState.Idle)
    val scanState: StateFlow<ScanState> = _scanState.asStateFlow()

    private val _deviceFolders = MutableStateFlow<List<LocalMediaFolder>>(emptyList())
    val deviceFolders: StateFlow<List<LocalMediaFolder>> = _deviceFolders.asStateFlow()

    private val _isDiscoveringFolders = MutableStateFlow(false)
    val isDiscoveringFolders: StateFlow<Boolean> = _isDiscoveringFolders.asStateFlow()

    private val isDemoActive: Flow<Boolean> = combine(isShowcaseMode, isMockMode) { s, m -> s || m }

    private fun <T> demoOrLive(demo: StateFlow<T>, live: StateFlow<T>, initial: T): StateFlow<T> =
        if (!demoMode.isSupported) {
            live
        } else {
            isDemoActive.flatMapLatest { useDemo -> if (useDemo) demo else live }
                .stateIn(viewModelScope, SharingStarted.Eagerly, initial)
        }

    val accounts: StateFlow<List<GoogleAccount>> = demoOrLive(demoMode.accounts, accountRepo.accounts, emptyList())
    val selectedAccount: StateFlow<GoogleAccount?> = demoOrLive(demoMode.selectedAccount, accountRepo.selectedAccount, null)
    val settings: StateFlow<BackupSettings> = if (!demoMode.isSupported) {
        settingsRepo.settings
    } else {
        isDemoActive.flatMapLatest { useDemo ->
            if (useDemo) demoMode.settings.map { it.copy(developerModeUnlocked = true) } else settingsRepo.settings
        }.stateIn(viewModelScope, SharingStarted.Eagerly, settingsRepo.settings.value)
    }

    val readWhatsNewIds: StateFlow<Set<String>> = settingsRepo.readWhatsNewIds
    val isUploading: StateFlow<Boolean> = demoOrLive(demoMode.isUploading, uploadRepo.isUploading, false)
    val isPaused: StateFlow<Boolean> = demoOrLive(demoMode.isPaused, uploadRepo.isPaused, false)
    val currentUploadingItem: StateFlow<UploadItem?> = demoOrLive(demoMode.currentUploadingItem, uploadRepo.currentUploadingItem, null)
    val queue: StateFlow<List<UploadItem>> = demoOrLive(demoMode.queue, uploadRepo.queue, emptyList())
    val completedCount: StateFlow<Int> = demoOrLive(demoMode.completedCount, uploadRepo.completedCount, 0)
    val skippedCount: StateFlow<Int> = demoOrLive(demoMode.skippedCount, uploadRepo.skippedCount, 0)
    val conditionNotice: StateFlow<String?> = demoOrLive(demoMode.conditionNotice, uploadRepo.conditionNotice, null)
    val uploadSpeed: StateFlow<String?> = demoOrLive(demoMode.uploadSpeed, uploadRepo.uploadSpeed, null)
    val albumSyncState: StateFlow<AlbumSyncState> = demoOrLive(demoMode.albumSyncState, uploadRepo.albumSyncState, AlbumSyncState.Idle)

    val accountBlock: StateFlow<AccountBlock?> = combine(
        isMockMode,
        demoMode.accountBlock,
        selectedAccount,
        uploadRepo.accountBlock
    ) { isMock, mockBlock, selAcc, realBlock ->
        if (isMock) {
            mockBlock
        } else {
            val email = selAcc?.email
            if (!email.isNullOrBlank()) uploadRepo.peekAccountBlock(email) else realBlock
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var scanJob: Job? = null
    private var previousQueueCounts = ""

    init {
        observeQueueTransitions()
        observeAlbumsAndFolderMigration()
    }

    private fun observeQueueTransitions() {
        viewModelScope.launch {
            uploadRepo.queue.collect { q ->
                val pending = q.count { it.status == UploadStatus.QUEUED }
                val active = q.count {
                    it.status == UploadStatus.HASHING ||
                        it.status == UploadStatus.CHECKING ||
                        it.status == UploadStatus.UPLOADING ||
                        it.status == UploadStatus.COMMITTING
                }
                val completed = q.count { it.status == UploadStatus.COMPLETED || it.status == UploadStatus.SKIPPED }
                val failed = q.count { it.status == UploadStatus.FAILED }
                val counts = "pending=$pending active=$active completed=$completed failed=$failed"
                if (previousQueueCounts.isNotEmpty() && previousQueueCounts != counts) {
                    LumenLogger.d("UploadState") {
                        "Queue state transition: before=($previousQueueCounts) -> after=($counts)"
                    }
                }
                previousQueueCounts = counts
            }
        }
    }

    private fun observeAlbumsAndFolderMigration() {
        viewModelScope.launch(Dispatchers.IO) {
            combine(selectedAccount, accounts) { sel, list -> sel to list }.collect { (_, list) ->
                val emails = list.map { it.email }.toSet()
                _remoteAlbums.value = settingsRepo.getAllRecentAlbums(emails)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            accountRepo.accounts.collect { list ->
                if (!isMockMode.value && !isShowcaseMode.value && list.isNotEmpty()) {
                    val primaryEmail = list.first().email
                    val currentFolders = settingsRepo.getAllFolders()
                    var needsMigration = false
                    val migrated = currentFolders.map { f ->
                        if (f.accountEmail.isNullOrBlank()) {
                            needsMigration = true
                            f.copy(accountEmail = primaryEmail)
                        } else f
                    }
                    if (needsMigration) {
                        LumenLogger.i("Migration", "Auto-migrated unassigned folders to primary account: $primaryEmail")
                        settingsRepo.saveFolders(migrated)
                    }
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepo.recentAlbumsFlow.collect {
                val emails = accounts.value.map { it.email }.toSet()
                _remoteAlbums.value = settingsRepo.getAllRecentAlbums(emails)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        connectivityObserver.unregister()
        demoMode.cancelAlbumSync()
        demoMode.cancelDemoScan()
        scanJob?.cancel()
    }

    fun setIncomingShareBatch(batch: ShareUploadBatch?) { _incomingShareBatch.value = batch }
    fun setQueuedShareReplacement(batch: ShareUploadBatch?) { _queuedShareReplacement.value = batch }
    fun setPendingShowUpdate(show: Boolean) { _pendingShowUpdate.value = show }
    fun setPendingShortcutAction(action: String?) { _pendingShortcutAction.value = action }

    fun selectDestination(dest: NavDestination) {
        LumenLogger.i("Navigation", "Navigated to tab: ${dest.title}")
        _selectedDestination.value = dest
    }

    fun loadAlbums() {
        viewModelScope.launch {
            val emails = accounts.value.map { it.email }.toSet().ifEmpty {
                setOfNotNull(selectedAccount.value?.email)
            }
            if (emails.isEmpty()) return@launch
            _isFetchingAlbums.value = true
            try {
                _remoteAlbums.value = withContext(Dispatchers.IO) {
                    settingsRepo.getAllRecentAlbums(emails)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                LumenLogger.w("UI") { "Failed to fetch recent albums: ${e.message}" }
            } finally {
                _isFetchingAlbums.value = false
            }
        }
    }

    fun removeAlbum(album: GoogleAlbum) {
        val targetEmail = album.accountEmail ?: selectedAccount.value?.email ?: return
        settingsRepo.removeRecentAlbum(targetEmail, album.title)
        settingsRepo.removeRecentAlbum(targetEmail, album.mediaKey)
    }

    @JvmOverloads
    fun addAlbum(
        keyOrUrl: String,
        nickname: String?,
        targetAccountEmail: String? = null,
        previousAccountEmail: String? = null
    ): GoogleAlbum {
        val accountEmail = targetAccountEmail ?: selectedAccount.value?.email ?: ""
        val resolvedKey = GooglePhotosClient.resolveAlbumInput(keyOrUrl)
        val titleToSave = nickname?.ifBlank { null } ?: resolvedKey.ifBlank { keyOrUrl.trim() }
        settingsRepo.saveAlbumMediaKey(accountEmail, titleToSave, resolvedKey, previousAccountEmail)
        return GoogleAlbum(mediaKey = resolvedKey, title = titleToSave, accountEmail = accountEmail)
    }

    fun checkForForegroundUpdateOnResume(context: Context) = updateCoordinator.checkForForegroundUpdateOnResume()
    fun openUpdateFromNotification(context: Context) = updateCoordinator.openUpdateFromNotification()
    fun checkAndShowUpdate(
        context: Context,
        forceShow: Boolean = false,
        isAutoCheck: Boolean = false,
        onUpToDate: (() -> Unit)? = null,
        onError: (() -> Unit)? = null
    ) = updateCoordinator.checkAndShowUpdate(forceShow, isAutoCheck, onUpToDate, onError)

    fun dismissUpdateSheet() = updateCoordinator.dismissUpdateSheet()
    fun startUpdateDownload(context: Context) = updateCoordinator.startUpdateDownload()
    fun setAutoCheckUpdates(enabled: Boolean) = settingsRepo.setAutoCheckUpdates(enabled)

    fun setShowcaseMode(enabled: Boolean) = demoMode.setShowcaseMode(enabled)
    fun toggleShowcaseMode() = demoMode.toggleShowcaseMode()
    fun setMockMode(enabled: Boolean) = demoMode.setMockMode(enabled)
    fun toggleMockMode() = demoMode.toggleMockMode()
    fun toggleSimulateOffline() = demoMode.toggleSimulateOffline()
    fun toggleSimulateMissingAlbum() = demoMode.toggleSimulateMissingAlbum()
    fun toggleMockConditionNotice() = demoMode.toggleConditionNotice()
    fun addMockUploadItems() = demoMode.addMockUploadItems()
    fun simulateUpdateAvailable() = demoMode.simulateUpdateAvailable { updateCoordinator.presentSimulatedUpdate(it) }
    fun simulateMockLargeScan() {
        scanJob?.cancel()
        demoMode.simulateLargeScan { _scanState.value = it }
    }
    fun simulateMockBlock(kind: AuthFailureKind) = demoMode.simulateBlock(kind, selectedAccount.value?.email)
    fun clearMockBlock() {
        demoMode.clearBlock()
        selectedAccount.value?.email?.let { uploadRepo.clearAccountBlock(it) }
        LumenLogger.i("MockMode") { "Cleared circuit breaker block" }
    }
    fun replayMockAccountSwipeNudge() = demoMode.replayAccountSwipeNudge()
    fun consumeScrollToAccountForNudge() = demoMode.consumeScrollToAccountForNudge()
    fun triggerMockCompletionPun() = demoMode.triggerCompletionPun()
    fun cycleMockEmptySubtitle() = demoMode.cycleEmptySubtitle()
    fun triggerMockLightsOff() = demoMode.triggerLightsOff()
    fun triggerMockShakeFlicker() = demoMode.triggerShakeFlicker()

    fun cancelScan() {
        scanJob?.cancel()
        scanJob = null
        demoMode.cancelDemoScan()
        _scanState.value = ScanState.Idle
        LumenLogger.i("BackupUI") { "User cancelled folder indexing" }
    }

    fun startBackup() {
        if (!isOnline.value) {
            LumenLogger.w("BackupUI", "Cannot start backup: No internet connection")
            Toast.makeText(app, app.getString(R.string.backup_offline_toast), Toast.LENGTH_SHORT).show()
            return
        }
        if (demoMode.handleStartBackup()) return
        if (_scanState.value is ScanState.Scanning || uploadRepo.isUploading.value || !app.isManualScanInProgress.compareAndSet(false, true)) {
            LumenLogger.d("BackupUI", "Backup or scan already in progress, ignoring start request")
            return
        }
        val allAccounts = accounts.value
        if (allAccounts.isEmpty()) {
            app.isManualScanInProgress.set(false)
            LumenLogger.w("BackupUI", "Cannot start backup: No account available")
            return
        }
        launchFolderScanAndEnqueue(allAccounts, settings.value)
    }

    private fun launchFolderScanAndEnqueue(allAccounts: List<GoogleAccount>, currentSettings: BackupSettings) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch(Dispatchers.IO) {
            _scanState.value = ScanState.Scanning(0, 0, "")
            val scanStart = System.currentTimeMillis()
            try {
                var totalFilesFound = 0
                val primaryEmail = (selectedAccount.value ?: allAccounts.firstOrNull())?.email
                for (account in allAccounts) {
                    val includeUnassigned = account.email.equals(primaryEmail, ignoreCase = true)
                    totalFilesFound += scanAccountFoldersForManualBackup(account, currentSettings, totalFilesFound, includeUnassigned)
                }

                LumenLogger.i("BackupUI") { "Indexing complete: $totalFilesFound files found across accounts in ${System.currentTimeMillis() - scanStart}ms" }
                if (!uploadRepo.isUploading.value && uploadRepo.queue.value.any { it.status == UploadStatus.QUEUED }) {
                    val resumeAcc = selectedAccount.value ?: allAccounts.firstOrNull()
                    if (resumeAcc != null) {
                        uploadRepo.startQueue(resumeAcc, currentSettings.storageSaverQuality, currentSettings.useQuota)
                    }
                }
                app.isManualScanInProgress.set(false)
                _scanState.value = ScanState.Done(totalFilesFound)
                delay(800L)
                _scanState.value = ScanState.Idle
            } catch (ce: CancellationException) {
                LumenLogger.i("BackupUI") { "Folder scan job cancelled" }
                _scanState.value = ScanState.Idle
                throw ce
            } catch (e: Exception) {
                LumenLogger.e("BackupUI", tr = e) { "Folder scan error: ${e.message}" }
                _scanState.value = ScanState.Idle
            } finally {
                app.isManualScanInProgress.set(false)
            }
        }
    }

    private suspend fun scanAccountFoldersForManualBackup(
        account: GoogleAccount,
        currentSettings: BackupSettings,
        runningTotal: Int,
        includeUnassigned: Boolean = false
    ): Int {
        val enabledFolders = settingsRepo.getFoldersForAccount(account.email).filter { it.enabled }
        val assigned = enabledFolders.filter { !it.accountEmail.isNullOrBlank() }
        val unassigned = if (includeUnassigned) enabledFolders.filter { it.accountEmail.isNullOrBlank() } else emptyList()
        var found = scanAndEnqueueManualGroup(assigned, account, currentSettings, runningTotal, allowDeleteAfterBackup = true)
        found += scanAndEnqueueManualGroup(unassigned, account, currentSettings, runningTotal + found, allowDeleteAfterBackup = false)
        return found
    }

    private suspend fun scanAndEnqueueManualGroup(
        folders: List<BackupFolder>,
        account: GoogleAccount,
        currentSettings: BackupSettings,
        runningTotal: Int,
        allowDeleteAfterBackup: Boolean
    ): Int {
        if (folders.isEmpty()) return 0
        var lastProgress = ScanProgress(0, 0, "")
        MediaFileReader.scanMediaFilesIncremental(app, folders).collect { progress ->
            lastProgress = progress
            if (!progress.isComplete) {
                _scanState.value = ScanState.Scanning(
                    filesFound = runningTotal + progress.filesFound,
                    foldersScanned = progress.foldersScanned,
                    currentFolderName = progress.currentFolderName
                )
            }
        }
        if (lastProgress.scannedFiles.isNotEmpty()) {
            uploadRepo.enqueueScannedWithPolicy(
                scannedFiles = lastProgress.scannedFiles,
                account = account,
                policy = com.reiux.lumen.data.repository.UploadRepository.EnqueuePolicy(
                    storageSaver = currentSettings.storageSaverQuality,
                    useQuota = currentSettings.useQuota,
                    allowDeleteAfterBackup = allowDeleteAfterBackup,
                    isManualTrigger = true
                )
            )
        }
        return lastProgress.filesFound
    }

    fun uploadSelectedUris(
        uris: List<Uri>,
        context: Context,
        targetAlbumMode: AlbumTargetMode = AlbumTargetMode.NONE,
        customAlbumName: String? = null,
        customAlbumNickname: String? = null,
        targetAccount: GoogleAccount? = null
    ) {
        val account = targetAccount ?: selectedAccount.value
        if (account == null) {
            LumenLogger.w("BackupUI", "Cannot upload selected URIs: No account selected")
            return
        }
        if (demoMode.handleUploadSelectedUris(uris, isOnline.value)) return
        if (!DeviceConditions.isInternetAvailable(app)) {
            LumenLogger.w("BackupUI", "Cannot upload selected URIs: No internet connection")
            Toast.makeText(app, app.getString(R.string.backup_offline_toast), Toast.LENGTH_SHORT).show()
            return
        }

        LumenLogger.i("BackupUI", "User picked ${uris.size} URIs via System Photo Picker (albumMode=$targetAlbumMode, customName='$customAlbumName', customNickname='$customAlbumNickname')")
        viewModelScope.launch {
            try {
                stageAndEnqueueUris(uris, account, targetAlbumMode, customAlbumName, customAlbumNickname)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                LumenLogger.e("BackupUI", tr = e) { "Error staging URIs for upload: ${e.message}" }
            }
        }
    }

    private suspend fun stageAndEnqueueUris(
        uris: List<Uri>,
        account: GoogleAccount,
        targetAlbumMode: AlbumTargetMode,
        customAlbumName: String?,
        customAlbumNickname: String?
    ) = withContext(Dispatchers.IO) {
        val files = mutableListOf<File>()
        val originalPaths = mutableListOf<String?>()
        val nameCounts = mutableMapOf<String, Int>()
        var enqueued = false
        try {
            for (uri in uris) {
                ensureActive()
                val originalName = MediaFileReader.getFileNameFromUri(app, uri)
                val realPath = MediaFileReader.resolveRealFilePathFromUri(app, uri)
                val directFile = realPath?.let { File(it) }?.takeIf { it.exists() && it.canRead() && it.length() > 0 }
                val occurrenceIndex = nameCounts.getOrDefault(originalName, 0)
                nameCounts[originalName] = occurrenceIndex + 1

                val file = directFile ?: MediaFileReader.stageUriFile(app, uri, originalName, occurrenceIndex)
                if (file != null) {
                    files.add(file)
                    originalPaths.add(realPath ?: file.absolutePath)
                }
            }
            if (files.isNotEmpty()) {
                val currentSettings = settings.value
                val scanned = files.mapIndexed { index, f ->
                    com.reiux.lumen.util.ScannedFile(f, f.length(), originalPaths.getOrNull(index) ?: f.absolutePath)
                }
                uploadRepo.enqueueScannedWithPolicy(
                    scannedFiles = scanned,
                    account = account,
                    policy = com.reiux.lumen.data.repository.UploadRepository.EnqueuePolicy(
                        storageSaver = currentSettings.storageSaverQuality,
                        useQuota = currentSettings.useQuota,
                        targetAlbumMode = targetAlbumMode,
                        customAlbumName = customAlbumName,
                        customAlbumNickname = customAlbumNickname,
                        allowDeleteAfterBackup = false,
                        isManualTrigger = true
                    )
                )
                enqueued = true
            }
        } finally {
            if (!enqueued && files.isNotEmpty()) {
                withContext(Dispatchers.IO + NonCancellable) {
                    files.forEach { MediaFileReader.cleanupStagedFile(app, it) }
                }
            }
        }
    }

    fun runLoggingSelfTest() {
        viewModelScope.launch { LoggingSelfTest.run() }
    }

    fun pauseBackup() {
        LumenLogger.i("BackupUI", "pauseBackup called")
        scanJob?.cancel()
        scanJob = null
        _scanState.value = ScanState.Idle
        if (demoMode.handlePauseBackup()) return
        uploadRepo.pauseQueue()
    }

    fun resumeBackup() {
        if (!isOnline.value) {
            LumenLogger.w("BackupUI", "Cannot resume backup: No internet connection")
            Toast.makeText(app, app.getString(R.string.backup_offline_toast), Toast.LENGTH_SHORT).show()
            return
        }
        if (demoMode.handleResumeBackup()) return
        val account = selectedAccount.value ?: accounts.value.firstOrNull()
        if (account == null) {
            LumenLogger.w("BackupUI", "Cannot resume backup: No account available")
            return
        }
        LumenLogger.i("BackupUI", "Resuming backup queue")
        uploadRepo.resumeQueue(account, settings.value.storageSaverQuality, settings.value.useQuota)
    }

    fun cancelBackup() {
        LumenLogger.w("BackupUI", "User clicked Cancel Backup")
        scanJob?.cancel()
        scanJob = null
        _scanState.value = ScanState.Idle
        if (demoMode.handleCancelBackup()) return
        uploadRepo.cancelQueue()
    }

    fun acknowledgeAccountRisk() {
        LumenLogger.i("Settings", "User acknowledged account risk disclosure")
        settingsRepo.updateHasAcknowledgedAccountRisk(true)
    }

    fun clearCompleted() {
        LumenLogger.i("BackupUI", "User clicked Clear Completed")
        if (demoMode.handleClearCompleted()) return
        uploadRepo.clearCompleted()
    }

    fun retryFailedUploads() {
        if (!isOnline.value) {
            LumenLogger.w("BackupUI", "Cannot retry failed uploads: No internet connection")
            Toast.makeText(app, app.getString(R.string.backup_offline_toast), Toast.LENGTH_SHORT).show()
            return
        }
        LumenLogger.i("BackupUI", "User clicked Retry Failed Uploads")
        if (demoMode.handleRetryFailed()) return
        val failedIds = uploadRepo.queue.value
            .filter { it.status == UploadStatus.FAILED || it.status == UploadStatus.STOPPED }
            .map { it.id }
            .toSet()
        if (failedIds.isEmpty()) return
        uploadRepo.retryFailedItems(failedIds)
        val selectedAcc = selectedAccount.value ?: accounts.value.firstOrNull()
        if (selectedAcc != null) {
            uploadRepo.startQueue(
                selectedAcc,
                settingsRepo.settings.value.storageSaverQuality,
                settingsRepo.settings.value.useQuota
            )
        }
    }

    fun retrySingleItem(itemId: String) {
        if (!isOnline.value) {
            LumenLogger.w("BackupUI", "Cannot retry item $itemId: No internet connection")
            Toast.makeText(app, app.getString(R.string.backup_offline_toast), Toast.LENGTH_SHORT).show()
            return
        }
        if (demoMode.handleRetrySingleItem(itemId)) return
        val account = selectedAccount.value ?: accounts.value.firstOrNull()
        if (account == null) {
            LumenLogger.w("BackupUI", "Cannot retry item $itemId: No account available")
            return
        }
        LumenLogger.i("BackupUI", "User retried single upload item $itemId")
        uploadRepo.retryFailedItems(setOf(itemId))
        uploadRepo.resumeQueue(account, settings.value.storageSaverQuality, settings.value.useQuota)
    }

    fun toggleFolder(path: String, enabled: Boolean) = toggleFolder(path, null, enabled)
    fun toggleFolder(path: String, accountEmail: String?, enabled: Boolean) {
        LumenLogger.i("FoldersUI", "Toggled folder '$path' (email=$accountEmail) to enabled=$enabled")
        if (demoMode.handleToggleFolder(path, accountEmail, enabled)) return
        settingsRepo.toggleFolder(path, accountEmail, enabled)
    }

    @JvmOverloads
    fun addFolder(folder: BackupFolder, previousAccountEmail: String? = null) {
        val targetEmail = folder.accountEmail ?: selectedAccount.value?.email
        val folderWithEmail = if (folder.accountEmail.isNullOrBlank() && !targetEmail.isNullOrBlank()) {
            folder.copy(accountEmail = targetEmail)
        } else folder
        val lookupEmail = previousAccountEmail ?: folderWithEmail.accountEmail
        val previousFolder = settings.value.folders.firstOrNull {
            SettingsRepository.matchesFolderPath(it.path, folderWithEmail.path) &&
                (matchesAccount(it.accountEmail, lookupEmail) || matchesAccount(it.accountEmail, folderWithEmail.accountEmail))
        }
        val albumChangedOrSet = folderWithEmail.targetAlbumMode != AlbumTargetMode.NONE && (
            previousFolder == null ||
                !matchesAccount(previousFolder.accountEmail, folderWithEmail.accountEmail) ||
                previousFolder.targetAlbumMode != folderWithEmail.targetAlbumMode ||
                previousFolder.customAlbumName != folderWithEmail.customAlbumName ||
                previousFolder.displayName != folderWithEmail.displayName
            )
        LumenLogger.i("FoldersUI", "Added folder '${folderWithEmail.path}' (${folderWithEmail.displayName}) for email=$targetEmail")
        if (demoMode.handleAddFolder(folderWithEmail, previousAccountEmail, albumChangedOrSet)) return
        settingsRepo.addFolder(folderWithEmail, previousAccountEmail)
        if (albumChangedOrSet && settingsRepo.settings.value.autoSyncAlbums && folderWithEmail.enabled && isOnline.value) {
            syncFolderToAlbum(folderWithEmail)
        }
    }

    fun discoverDeviceFolders() {
        if (_isDiscoveringFolders.value) return
        if (demoMode.handleDiscoverDeviceFolders { _deviceFolders.value = it }) return
        viewModelScope.launch {
            _isDiscoveringFolders.value = true
            try {
                _deviceFolders.value = MediaFileReader.discoverLocalMediaFolders(app)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                LumenLogger.w("FoldersUI") { "Device folder discovery failed: ${e.message}" }
            } finally {
                _isDiscoveringFolders.value = false
            }
        }
    }

    private fun findConfiguredFolderForDiscovered(path: String, targetEmail: String?): BackupFolder? {
        val folders = settings.value.folders
        if (!targetEmail.isNullOrBlank()) {
            folders.firstOrNull {
                SettingsRepository.matchesFolderPath(it.path, path) && matchesAccount(it.accountEmail, targetEmail)
            }?.let { return it }
        }
        return folders.firstOrNull {
            SettingsRepository.matchesFolderPath(it.path, path) &&
                (targetEmail.isNullOrBlank() || it.accountEmail.isNullOrBlank())
        }
    }

    fun toggleDiscoveredFolder(discovered: LocalMediaFolder, enabled: Boolean, accountEmail: String?) {
        val targetEmail = accountEmail ?: selectedAccount.value?.email
        val existing = findConfiguredFolderForDiscovered(discovered.path, targetEmail)
        if (existing != null) {
            if (existing.accountEmail.isNullOrBlank() && !targetEmail.isNullOrBlank()) {
                addFolder(existing.copy(enabled = enabled, accountEmail = targetEmail), previousAccountEmail = "")
            } else {
                toggleFolder(existing.path, existing.accountEmail ?: targetEmail, enabled)
            }
        } else if (enabled) {
            addFolder(
                BackupFolder(
                    path = discovered.path,
                    displayName = discovered.displayName,
                    enabled = true,
                    includeSubfolders = false,
                    accountEmail = targetEmail
                )
            )
        }
    }

    fun assignAlbumToDiscoveredFolder(
        discovered: LocalMediaFolder,
        mode: AlbumTargetMode,
        customAlbumName: String?,
        customAlbumNickname: String?,
        accountEmail: String?
    ) {
        val targetEmail = accountEmail ?: selectedAccount.value?.email
        val existing = findConfiguredFolderForDiscovered(discovered.path, targetEmail)
        val resolvedEmail = existing?.accountEmail?.takeIf { it.isNotBlank() } ?: targetEmail
        val prevEmail = if (existing != null && existing.accountEmail.isNullOrBlank() && !resolvedEmail.isNullOrBlank()) {
            ""
        } else existing?.accountEmail
        val updated = (existing ?: BackupFolder(
            path = discovered.path,
            displayName = discovered.displayName,
            enabled = true,
            includeSubfolders = false,
            accountEmail = resolvedEmail
        )).copy(
            enabled = existing?.enabled ?: true,
            targetAlbumMode = mode,
            customAlbumName = customAlbumName,
            customAlbumNickname = customAlbumNickname,
            accountEmail = resolvedEmail
        )
        addFolder(updated, previousAccountEmail = prevEmail)
    }

    fun syncAllAlbums() {
        if (!isOnline.value && !isMockMode.value) {
            Toast.makeText(app, R.string.toast_album_sync_offline, Toast.LENGTH_SHORT).show()
            return
        }
        val targets = settings.value.folders.filter {
            it.enabled && it.targetAlbumMode != AlbumTargetMode.NONE && !it.accountEmail.isNullOrBlank()
        }
        if (targets.isEmpty()) {
            Toast.makeText(app, R.string.toast_album_sync_none, Toast.LENGTH_SHORT).show()
            return
        }
        if (demoMode.handleSyncAlbums(targets)) return
        uploadRepo.syncFoldersToAlbums(targets)
    }

    fun syncFolderToAlbum(folder: BackupFolder) {
        if (folder.targetAlbumMode == AlbumTargetMode.NONE) {
            Toast.makeText(app, R.string.toast_album_sync_none, Toast.LENGTH_SHORT).show()
            return
        }
        if (!isOnline.value && !isMockMode.value) {
            Toast.makeText(app, R.string.toast_album_sync_offline, Toast.LENGTH_SHORT).show()
            return
        }
        val resolved = if (folder.accountEmail.isNullOrBlank()) {
            folder.copy(accountEmail = selectedAccount.value?.email)
        } else folder
        if (resolved.accountEmail.isNullOrBlank()) return
        if (demoMode.handleSyncAlbums(listOf(resolved))) return
        uploadRepo.syncFoldersToAlbums(listOf(resolved))
    }

    fun cancelAlbumSync() {
        demoMode.cancelAlbumSync()
        uploadRepo.cancelAlbumSync()
    }

    fun dismissAlbumSyncState() {
        demoMode.dismissAlbumSyncState()
        uploadRepo.resetAlbumSyncState()
    }

    fun removeFolder(path: String) = removeFolder(path, null)
    fun removeFolder(path: String, accountEmail: String?) {
        LumenLogger.i("FoldersUI", "Removed folder '$path' (email=$accountEmail)")
        if (demoMode.handleRemoveFolder(path, accountEmail)) return
        settingsRepo.removeFolder(path, accountEmail)
    }

    fun setIncludeSubfolders(path: String, includeSubfolders: Boolean) = setIncludeSubfolders(path, null, includeSubfolders)
    fun setIncludeSubfolders(path: String, accountEmail: String?, includeSubfolders: Boolean) {
        LumenLogger.i("FoldersUI", "Set includeSubfolders=$includeSubfolders for folder '$path' (email=$accountEmail)")
        if (demoMode.handleSetIncludeSubfolders(path, accountEmail, includeSubfolders)) return
        settingsRepo.setIncludeSubfolders(path, accountEmail, includeSubfolders)
    }

    fun setFolderDeleteAfterBackup(path: String, accountEmail: String?, enabled: Boolean) {
        LumenLogger.i("FoldersUI", "Set deleteAfterBackup=$enabled for folder '$path' (email=$accountEmail)")
        if (demoMode.handleSetFolderDeleteAfterBackup(path, accountEmail, enabled)) return
        settingsRepo.setFolderDeleteAfterBackup(path, accountEmail, enabled)
    }

    private fun matchesAccount(e1: String?, e2: String?): Boolean {
        if (e1.isNullOrBlank() && e2.isNullOrBlank()) return true
        if (e1.isNullOrBlank() || e2.isNullOrBlank()) return false
        return e1.equals(e2, ignoreCase = true)
    }

    fun updateAutoBackup(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Auto backup updated to: $enabled")
        if (!demoMode.handleUpdateSettings { it.copy(autoBackupEnabled = enabled) }) settingsRepo.updateAutoBackup(enabled)
    }

    fun updateWifiOnly(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Backup over Wi-Fi only updated to: $enabled")
        if (!demoMode.handleUpdateSettings { it.copy(wifiOnly = enabled) }) settingsRepo.updateWifiOnly(enabled)
    }

    fun exportConfigJson(): String = com.reiux.lumen.data.repository.ConfigPortabilityManager.exportConfigJson(
        settings = settingsRepo.settings.value,
        recentAlbums = remoteAlbums.value
    )

    fun parseImportedConfigPreview(rawJson: String): Result<com.reiux.lumen.data.repository.ConfigImportPreview> {
        val privatePrefixes = setOfNotNull(
            app.filesDir?.absolutePath,
            app.cacheDir?.absolutePath,
            app.dataDir?.absolutePath
        )
        return com.reiux.lumen.data.repository.ConfigPortabilityManager.parseImportPreview(
            rawJson = rawJson,
            currentSettings = settingsRepo.settings.value,
            appPrivatePrefixes = privatePrefixes
        )
    }

    fun applyImportedConfig(
        preview: com.reiux.lumen.data.repository.ConfigImportPreview,
        replaceExistingFolders: Boolean,
        allowDeleteAfterBackup: Boolean
    ): com.reiux.lumen.data.repository.ConfigImportSummary {
        val summary = com.reiux.lumen.data.repository.ConfigPortabilityManager.applyImportPreview(
            preview = preview,
            settingsRepository = settingsRepo,
            replaceExistingFolders = replaceExistingFolders,
            allowDeleteAfterBackup = allowDeleteAfterBackup
        )
        loadAlbums()
        return summary
    }

    suspend fun scanReclaimableSpace(): com.reiux.lumen.data.repository.ReclaimScanResult {
        val email = selectedAccount.value?.email ?: return com.reiux.lumen.data.repository.ReclaimScanResult()
        return uploadRepo.scanReclaimableFiles(email)
    }

    suspend fun reverifyReclaimBatch(
        batch: List<com.reiux.lumen.data.repository.ReclaimCandidate>
    ): List<com.reiux.lumen.data.repository.ReclaimCandidate> {
        val email = selectedAccount.value?.email ?: return emptyList()
        return uploadRepo.reverifyReclaimBatch(email, batch)
    }

    suspend fun loadBackupStats(year: Int): com.reiux.lumen.data.repository.BackupStatsSummary =
        uploadRepo.queryBackupStats(year)

    fun getDismissedYearInLumenYear(): Int = settingsRepo.getDismissedYearInLumenYear()

    fun dismissYearInLumenBanner(year: Int) = settingsRepo.setDismissedYearInLumenYear(year)

    fun updateChargingOnly(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Backup while charging only updated to: $enabled")
        if (!demoMode.handleUpdateSettings { it.copy(chargingOnly = enabled) }) settingsRepo.updateChargingOnly(enabled)
    }

    fun updateSkipMeteredNetworks(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Skip metered networks updated to: $enabled")
        if (!demoMode.handleUpdateSettings { it.copy(skipMeteredNetworks = enabled) }) {
            settingsRepo.updateSkipMeteredNetworks(enabled)
        }
    }

    fun updateMinBatteryPercent(percent: Int) {
        val safe = percent.coerceIn(0, 80)
        LumenLogger.i("SettingsUI", "Minimum battery floor updated to: $safe%")
        if (!demoMode.handleUpdateSettings { it.copy(minBatteryPercent = safe) }) {
            settingsRepo.updateMinBatteryPercent(safe)
        }
    }

    fun updateQuietHours(enabled: Boolean, startMinute: Int, endMinute: Int) {
        val safeStart = startMinute.coerceIn(0, 1439)
        val safeEnd = endMinute.coerceIn(0, 1439)
        LumenLogger.i("SettingsUI", "Quiet hours updated to: enabled=$enabled ($safeStart..$safeEnd)")
        if (!demoMode.handleUpdateSettings {
                it.copy(
                    quietHoursEnabled = enabled,
                    quietHoursStartMinute = safeStart,
                    quietHoursEndMinute = safeEnd
                )
            }
        ) {
            settingsRepo.updateQuietHours(enabled, safeStart, safeEnd)
        }
    }

    fun setActiveAlbumOverride(override: com.reiux.lumen.data.model.ActiveAlbumOverride?) {
        LumenLogger.i("SettingsUI", "Trip album override updated: title=${override?.albumTitle}")
        if (!demoMode.handleUpdateSettings { it.copy(activeAlbumOverride = override) }) {
            settingsRepo.setActiveAlbumOverride(override)
        }
    }

    fun updateStorageSaver(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Storage Saver quality updated to: $enabled")
        if (!demoMode.handleUpdateSettings { it.copy(storageSaverQuality = enabled, useQuota = if (enabled) false else it.useQuota) }) {
            settingsRepo.updateStorageSaver(enabled)
        }
    }

    fun updateUseQuota(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Use Account Quota updated to: $enabled")
        if (!demoMode.handleUpdateSettings { it.copy(useQuota = enabled, storageSaverQuality = if (enabled) false else it.storageSaverQuality) }) {
            settingsRepo.updateUseQuota(enabled)
        }
    }

    fun unlockPrismTheme() {
        LumenLogger.i("EasterEgg", "Unlocked Prism Theme!")
        if (!demoMode.handleUpdateSettings { it.copy(unlockedPrismTheme = true, colorPreset = "Prism") }) {
            settingsRepo.unlockPrismTheme()
        }
    }

    fun unlockMatrixTheme() {
        LumenLogger.i("EasterEgg", "Unlocked Matrix Theme!")
        if (!demoMode.handleUpdateSettings { it.copy(developerModeUnlocked = true, unlockedMatrixTheme = true, colorPreset = "Matrix") }) {
            settingsRepo.updateDeveloperMode(true)
            settingsRepo.unlockMatrixTheme()
        }
    }

    fun updateUploadThreads(threads: Int) {
        val safeThreads = threads.coerceIn(1, 20)
        LumenLogger.i("SettingsUI", "Concurrent upload threads updated to: $safeThreads")
        if (!demoMode.handleUpdateSettings { it.copy(uploadThreads = safeThreads) }) settingsRepo.updateUploadThreads(safeThreads)
    }

    fun updateColorPreset(preset: String) {
        LumenLogger.i("SettingsUI", "Color preset updated to: $preset")
        if (!demoMode.handleUpdateSettings { it.copy(colorPreset = preset) }) settingsRepo.updateColorPreset(preset)
    }

    fun updateNotifications(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Notifications updated to: $enabled")
        if (!demoMode.handleUpdateSettings { it.copy(notificationsEnabled = enabled) }) settingsRepo.updateNotifications(enabled)
    }

    fun updateDeleteAfterBackup(enabled: Boolean) {
        if (enabled && settings.value.hardenedMode) return
        LumenLogger.i("SettingsUI", "Delete photos after backup updated to: $enabled")
        if (!demoMode.handleUpdateSettings { it.copy(deleteAfterBackup = enabled) }) settingsRepo.updateDeleteAfterBackup(enabled)
    }

    fun updateHardenedMode(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Hardened Mode updated to: $enabled")
        if (demoMode.handleUpdateSettings {
                if (enabled) it.copy(hardenedMode = true, deleteAfterBackup = false, saveLogsEnabled = false)
                else it.copy(hardenedMode = false)
            }
        ) {
            com.reiux.lumen.util.HardenedModePolicy.isEnabled = enabled
            return
        }
        settingsRepo.updateHardenedMode(enabled)
        LumenLogger.onHardenedModeChanged(enabled, app)
        if (enabled) com.reiux.lumen.service.UpdateCheckWorker.cancelUpdateNotification(app)
        viewModelScope.launch {
            com.reiux.lumen.widget.LumenBackupWidget.requestUpdateAll(app)
        }
    }

    fun updateEnableBlurEffects(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Enable blur effects updated to: $enabled")
        if (!demoMode.handleUpdateSettings { it.copy(enableBlurEffects = enabled) }) settingsRepo.updateEnableBlurEffects(enabled)
    }

    fun updateAutoSyncAlbums(enabled: Boolean) {
        LumenLogger.i("SettingsUI", "Auto-sync albums updated to: $enabled")
        if (!demoMode.handleUpdateSettings { it.copy(autoSyncAlbums = enabled) }) settingsRepo.updateAutoSyncAlbums(enabled)
    }

    fun markAccountSwipeNudgeShown() {
        if (!demoMode.handleUpdateSettings { it.copy(hasShownAccountSwipeNudge = true) }) settingsRepo.markAccountSwipeNudgeShown()
    }

    fun updateForcedSeason(season: String) {
        LumenLogger.i("SettingsUI", "Forced season updated to: $season")
        if (!demoMode.handleUpdateSettings { it.copy(forcedSeason = season) }) settingsRepo.updateForcedSeason(season)
    }

    fun setHasCompletedOnboarding(completed: Boolean) {
        LumenLogger.i("Onboarding", "Onboarding state updated to: $completed")
        if (completed && settingsRepo.getLastSeenWhatsNewVersion().isNullOrBlank()) {
            settingsRepo.setLastSeenWhatsNewVersion(BuildConfig.VERSION_NAME)
        }
        settingsRepo.updateHasCompletedOnboarding(completed)
    }

    fun checkPostUpdateWhatsNewSheet() {
        if (!_showPostUpdateWhatsNewSheet.value &&
            WhatsNewCatalog.shouldShowPostUpdateSheet(
                currentAppVersion = BuildConfig.VERSION_NAME,
                lastSeenVersion = settingsRepo.getLastSeenWhatsNewVersion(),
                hasCompletedOnboarding = settings.value.hasCompletedOnboarding
            )
        ) {
            isWhatsNewSheetPreview = false
            _showPostUpdateWhatsNewSheet.value = true
        }
    }

    fun previewPostUpdateWhatsNewSheet() {
        isWhatsNewSheetPreview = true
        _showPostUpdateWhatsNewSheet.value = true
    }

    fun dismissPostUpdateWhatsNewSheet() {
        if (!isWhatsNewSheetPreview) {
            settingsRepo.setLastSeenWhatsNewVersion(BuildConfig.VERSION_NAME)
        }
        isWhatsNewSheetPreview = false
        _showPostUpdateWhatsNewSheet.value = false
    }

    fun getLastSeenDarkState(): Boolean? = settingsRepo.getLastSeenDarkState()
    fun setLastSeenDarkState(isDark: Boolean) = settingsRepo.setLastSeenDarkState(isDark)
    fun markWhatsNewItemRead(itemId: String) = settingsRepo.markWhatsNewItemRead(itemId)
    fun markAllWhatsNewRead() = settingsRepo.markAllWhatsNewRead(WhatsNewCatalog.allItemIds())

    fun updateDeveloperMode(unlocked: Boolean) {
        LumenLogger.i("SettingsUI", "Developer mode updated to: $unlocked")
        demoMode.onDeveloperModeChanged(unlocked)
        settingsRepo.updateDeveloperMode(unlocked)
    }

    fun updateSaveLogs(enabled: Boolean, context: Context) {
        if (enabled && settings.value.hardenedMode) return
        LumenLogger.i("SettingsUI", "Save debug logs to file updated to: $enabled")
        if (demoMode.handleUpdateSettings { it.copy(saveLogsEnabled = enabled) }) return
        settingsRepo.updateSaveLogs(enabled)
        LumenLogger.setFileLogging(enabled, app)
    }

    fun exportLogs(context: Context) {
        LumenLogger.i("SettingsUI", "User triggered export logs")
        LumenLogger.exportLogs(context)
    }

    fun clearLogs(context: Context) {
        LumenLogger.i("SettingsUI", "User cleared debug logs")
        LumenLogger.clearLogs(context)
    }

    fun selectAccount(email: String) {
        LumenLogger.i("AccountsUI", "Switched active account to: $email")
        if (demoMode.handleSelectAccount(email)) return
        accountRepo.selectAccount(email)
        uploadRepo.getAccountBlock(email)
    }

    fun updateDisplayName(email: String, displayName: String) {
        LumenLogger.i("AccountsUI", "Updated display name for $email to '$displayName'")
        if (demoMode.handleUpdateDisplayName(email, displayName)) return
        accountRepo.updateDisplayName(email, displayName)
    }

    fun removeAccount(email: String) {
        LumenLogger.i("AccountsUI", "Removed account: $email")
        if (demoMode.handleRemoveAccount(email)) return
        val cleanEmail = email.trim()
        val removedAvatarPath = accountRepo.accounts.value
            .firstOrNull { it.email.equals(cleanEmail, ignoreCase = true) }
            ?.avatarPath

        uploadRepo.removeAccountData(cleanEmail)
        settingsRepo.removeAccountData(cleanEmail)
        accountRepo.removeAccount(cleanEmail)
        cleanupRemovedAccountData(email, cleanEmail, removedAvatarPath)
    }

    private fun cleanupRemovedAccountData(email: String, cleanEmail: String, removedAvatarPath: String?) {
        viewModelScope.launch(Dispatchers.IO + NonCancellable) {
            uploadRepo.purgeAccountHashCache(cleanEmail)
            try {
                val avatarsDir = File(app.filesDir, "avatars")
                val avatarsCanonicalPrefix = try {
                    avatarsDir.canonicalPath.trimEnd('/') + "/"
                } catch (_: Exception) {
                    avatarsDir.absolutePath.trimEnd('/') + "/"
                }
                val candidates = linkedSetOf(
                    File(avatarsDir, "${email.hashCode()}.jpg"),
                    File(avatarsDir, "${email.lowercase().hashCode()}.jpg"),
                    File(avatarsDir, "${cleanEmail.hashCode()}.jpg"),
                    File(avatarsDir, "${cleanEmail.lowercase().hashCode()}.jpg")
                )
                if (!removedAvatarPath.isNullOrBlank()) {
                    val savedAvatarFile = File(removedAvatarPath)
                    val savedCanonical = try {
                        savedAvatarFile.canonicalPath
                    } catch (_: Exception) {
                        savedAvatarFile.absolutePath
                    }
                    if (savedCanonical.startsWith(avatarsCanonicalPrefix)) {
                        candidates.add(savedAvatarFile)
                    }
                }
                candidates.forEach { if (it.exists()) it.delete() }
            } catch (e: Exception) {
                LumenLogger.w("AccountsUI") { "Failed cleaning avatar files for removed account: ${e.message}" }
            }
        }
    }

    fun addAccountWithToken(token: String) {
        LumenLogger.i("AccountsUI", "Adding account via OAuth token...")
        if (demoMode.handleAddAccount()) return
        viewModelScope.launch {
            _isAddingAccount.value = true
            _addAccountError.value = null
            accountRepo.addAccountFromOAuthToken(token)
                .onSuccess {
                    LumenLogger.i("AccountsUI", "Successfully added account via OAuth token: ${it.email}")
                    uploadRepo.clearAccountBlock(it.email)
                    _isAddingAccount.value = false
                }
                .onFailure {
                    LumenLogger.e("AccountsUI", "Failed to authenticate account with OAuth token: ${it.message}", it)
                    // Set the error BEFORE clearing the loading flag: the add-account dialog
                    // closes on "finished + no error", so the error must be committed first
                    // or a one-frame gap can be read as success.
                    _addAccountError.value = it.message ?: "Failed to authenticate account"
                    _isAddingAccount.value = false
                }
        }
    }

    fun addAccountWithCredential(credential: String) {
        LumenLogger.i("AccountsUI", "Importing account credential string...")
        if (demoMode.handleAddAccount()) return
        viewModelScope.launch {
            _isAddingAccount.value = true
            _addAccountError.value = null
            accountRepo.verifyAndImportCredentialString(credential)
                .onSuccess {
                    LumenLogger.i("AccountsUI", "Verified and imported credential for: ${it.email}")
                    uploadRepo.clearAccountBlock(it.email)
                    _isAddingAccount.value = false
                }
                .onFailure {
                    LumenLogger.e("AccountsUI", "Failed to import credential string: ${it.message}", it)
                    // Set the error BEFORE clearing the loading flag (see addAccountWithToken).
                    _addAccountError.value = it.message ?: "Failed to import credential"
                    _isAddingAccount.value = false
                }
        }
    }

    fun clearAddAccountError() {
        _addAccountError.value = null
    }

    fun updateAccountAvatar(email: String, uri: Uri, context: Context) {
        LumenLogger.i("AccountsUI", "Updating custom avatar for $email")
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                var tempFile: File? = null
                try {
                    val avatarDir = File(app.filesDir, "avatars").apply { mkdirs() }
                    val targetFile = File(avatarDir, "${email.hashCode()}.jpg")
                    val staged = File(avatarDir, "${email.hashCode()}_${UUID.randomUUID()}.tmp")
                    tempFile = staged
                    val copied = app.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(staged).use { output ->
                            MediaFileReader.copyStreamWithLimit(input, output, MediaFileReader.MAX_AVATAR_BYTES)
                        }
                        true
                    } ?: false
                    if (copied && staged.exists() && staged.length() > 0L) {
                        if (targetFile.exists()) targetFile.delete()
                        if (!staged.renameTo(targetFile)) {
                            staged.copyTo(targetFile, overwrite = true)
                            staged.delete()
                        }
                        if (targetFile.exists()) {
                            accountRepo.updateAvatar(email, targetFile.absolutePath)
                        }
                    } else {
                        staged.delete()
                    }
                } catch (ce: CancellationException) {
                    tempFile?.delete()
                    throw ce
                } catch (e: IOException) {
                    tempFile?.delete()
                    LumenLogger.w("AccountsUI") { "Avatar stream failed or exceeded limit for $email: ${e.message}" }
                } catch (e: Exception) {
                    tempFile?.delete()
                    LumenLogger.w("AccountsUI") { "Failed to update custom avatar for $email: ${e.message}" }
                }
            }
        }
    }
}
