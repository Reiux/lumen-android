package com.reiux.lumen.ui.demo

import android.content.Context
import android.net.Uri
import android.widget.Toast
import com.reiux.lumen.R
import com.reiux.lumen.data.model.AccountBlock
import com.reiux.lumen.data.model.AuthFailureKind
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.BackupSettings
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.model.UpdateInfo
import com.reiux.lumen.util.LocalMediaFolder
import com.reiux.lumen.data.model.UploadItem
import com.reiux.lumen.data.model.UploadStatus
import com.reiux.lumen.data.repository.AlbumSyncState
import com.reiux.lumen.data.repository.SettingsRepository
import com.reiux.lumen.ui.ScanState
import com.reiux.lumen.util.EasterEggsManager
import com.reiux.lumen.util.ErrorClassifier
import com.reiux.lumen.util.LumenLogger
import com.reiux.lumen.util.MediaFileReader
import com.reiux.lumen.util.UploadOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class DebugDemoModeController(
    private val appContext: Context,
    private val scope: CoroutineScope
) : DemoModeController {

    override val isSupported: Boolean = true

    private val _isMockMode = MutableStateFlow(false)
    override val isMockMode: StateFlow<Boolean> = _isMockMode.asStateFlow()

    private val _isShowcaseMode = MutableStateFlow(false)
    override val isShowcaseMode: StateFlow<Boolean> = _isShowcaseMode.asStateFlow()

    private val _simulateOffline = MutableStateFlow(false)
    override val simulateOffline: StateFlow<Boolean> = combine(_isMockMode, _simulateOffline) { mock, simOff ->
        mock && simOff
    }.stateIn(scope, SharingStarted.Eagerly, false)

    private val _simulateMissingAlbum = MutableStateFlow(false)
    override val simulateMissingAlbum: StateFlow<Boolean> = combine(_isMockMode, _simulateMissingAlbum) { mock, simMissing ->
        mock && simMissing
    }.stateIn(scope, SharingStarted.Eagerly, false)

    private val showcaseAccounts = listOf(
        GoogleAccount("alex.morgan@gmail.com", "showcase_cred_1", "Alex Morgan"),
        GoogleAccount("photos.vault@gmail.com", "showcase_cred_2", "Backup Vault")
    )

    private val showcaseActiveItem = UploadItem(
        id = "showcase_1",
        filePath = "/sdcard/DCIM/Camera/IMG_20261023_184500.jpg",
        fileName = "IMG_20261023_184500.jpg",
        fileSize = 12_500_000L,
        bytesUploaded = 8_500_000L,
        status = UploadStatus.UPLOADING
    )

    private val showcaseQueue = listOf(
        showcaseActiveItem,
        UploadItem(
            id = "showcase_2",
            filePath = "/sdcard/DCIM/Camera/VID_20261023_182500.mp4",
            fileName = "VID_20261023_182500.mp4",
            fileSize = 48_000_000L,
            status = UploadStatus.HASHING
        ),
        UploadItem(
            id = "showcase_3",
            filePath = "/sdcard/DCIM/Camera/IMG_20261023_182000.jpg",
            fileName = "IMG_20261023_182000.jpg",
            fileSize = 9_100_000L,
            status = UploadStatus.CHECKING
        ),
        UploadItem(
            id = "showcase_4",
            filePath = "/sdcard/Pictures/Screenshots/Screenshot_20261023.png",
            fileName = "Screenshot_20261023.png",
            fileSize = 3_400_000L,
            status = UploadStatus.QUEUED
        ),
        UploadItem(
            id = "showcase_5",
            filePath = "/sdcard/DCIM/Camera/IMG_20261022_173000.jpg",
            fileName = "IMG_20261022_173000.jpg",
            fileSize = 6_400_000L,
            status = UploadStatus.COMPLETED
        )
    )

    private val _mockAccounts = MutableStateFlow(
        listOf(
            GoogleAccount("alex.rivera@gmail.com", "mock_cred_1", "Alex Rivera (Demo)"),
            GoogleAccount("qa.tester@lumen.dev", "mock_cred_2", "Lumen QA Tester")
        )
    )
    private val _mockSelectedAccount = MutableStateFlow<GoogleAccount?>(_mockAccounts.value.first())
    private val _mockSettings = MutableStateFlow(
        BackupSettings(
            autoBackupEnabled = true,
            wifiOnly = true,
            chargingOnly = false,
            storageSaverQuality = false,
            useQuota = false,
            uploadThreads = 2,
            colorPreset = "Dynamic",
            notificationsEnabled = true,
            hasCompletedOnboarding = true,
            folders = listOf(
                BackupFolder("/sdcard/DCIM/Camera", "Camera Roll", enabled = true, accountEmail = "alex.rivera@gmail.com"),
                BackupFolder("/sdcard/Pictures/Screenshots", "Screenshots", enabled = true, accountEmail = "alex.rivera@gmail.com", deleteAfterBackup = true),
                BackupFolder("/sdcard/Pictures/Wallpapers", "Wallpapers", enabled = false, accountEmail = "qa.tester@lumen.dev"),
                BackupFolder("/sdcard/Download", "Downloads", enabled = false, accountEmail = "alex.rivera@gmail.com")
            )
        )
    )
    private val _mockIsUploading = MutableStateFlow(true)
    private val _mockIsPaused = MutableStateFlow(false)
    private val _mockCurrentUploadingItem = MutableStateFlow<UploadItem?>(
        UploadItem(
            id = "mock_1",
            filePath = "/sdcard/DCIM/Camera/IMG_20261022_120401.jpg",
            fileName = "IMG_20261022_120401.jpg",
            fileSize = 8_600_000L,
            bytesUploaded = 3_400_000L,
            status = UploadStatus.UPLOADING
        )
    )
    private val _mockQueue = MutableStateFlow(
        listOf(
            UploadItem("mock_1", "/sdcard/DCIM/Camera/IMG_20261022_120401.jpg", "IMG_20261022_120401.jpg", 8_600_000L, status = UploadStatus.UPLOADING, bytesUploaded = 3_400_000L),
            UploadItem("mock_2", "/sdcard/DCIM/Camera/VID_20261021_210512.mp4", "VID_20261021_210512.mp4", 42_100_000L, status = UploadStatus.HASHING),
            UploadItem("mock_3", "/sdcard/DCIM/Camera/PXL_20261020_083015.jpg", "PXL_20261020_083015.jpg", 5_200_000L, status = UploadStatus.CHECKING),
            UploadItem("mock_4", "/sdcard/Pictures/Screenshots/Screenshot_20261019.png", "Screenshot_20261019.png", 2_100_000L, status = UploadStatus.QUEUED),
            UploadItem("mock_5", "/sdcard/DCIM/Camera/IMG_20261018_173000.jpg", "IMG_20261018_173000.jpg", 6_400_000L, status = UploadStatus.COMPLETED),
            UploadItem("mock_6", "/sdcard/DCIM/Camera/IMG_20261018_142010.jpg", "IMG_20261018_142010.jpg", 4_800_000L, status = UploadStatus.SKIPPED),
            UploadItem("mock_7", "/sdcard/DCIM/Camera/CORRUPTED_RAW.dng", "CORRUPTED_RAW.dng", 54_000_000L, status = UploadStatus.FAILED, error = "Scotty upload server timeout (HTTP 504)")
        )
    )
    private val _mockCompletedCount = MutableStateFlow(2)
    private val _mockConditionNotice = MutableStateFlow<String?>(null)
    private val _mockUploadSpeed = MutableStateFlow<String?>("5.6 MB/s")
    private val _mockAccountBlock = MutableStateFlow<AccountBlock?>(null)
    private val _mockAlbumSyncState = MutableStateFlow<AlbumSyncState>(AlbumSyncState.Idle)

    private val _swipeNudgeNonce = MutableStateFlow(0)
    override val swipeNudgeNonce: StateFlow<Int> = _swipeNudgeNonce.asStateFlow()

    private val _scrollToAccountForNudge = MutableStateFlow(false)
    override val scrollToAccountForNudge: StateFlow<Boolean> = _scrollToAccountForNudge.asStateFlow()

    private val _forcedPunTitle = MutableStateFlow<String?>(null)
    override val forcedPunTitle: StateFlow<String?> = _forcedPunTitle.asStateFlow()

    private val _emptyStateSubtitle = MutableStateFlow<String?>(null)
    override val emptyStateSubtitle: StateFlow<String?> = _emptyStateSubtitle.asStateFlow()

    private val _lightsOffNonce = MutableStateFlow(0)
    override val lightsOffNonce: StateFlow<Int> = _lightsOffNonce.asStateFlow()

    private val _shakeFlickerNonce = MutableStateFlow(0)
    override val shakeFlickerNonce: StateFlow<Int> = _shakeFlickerNonce.asStateFlow()

    override val accounts: StateFlow<List<GoogleAccount>> = _isShowcaseMode.flatMapLatest { showcase ->
        if (showcase) flowOf(showcaseAccounts) else _mockAccounts
    }.stateIn(scope, SharingStarted.Eagerly, _mockAccounts.value)

    override val selectedAccount: StateFlow<GoogleAccount?> = _isShowcaseMode.flatMapLatest { showcase ->
        if (showcase) flowOf(showcaseAccounts.first()) else _mockSelectedAccount
    }.stateIn(scope, SharingStarted.Eagerly, _mockSelectedAccount.value)

    override val settings: StateFlow<BackupSettings> = _mockSettings.asStateFlow()

    override val isUploading: StateFlow<Boolean> = _isShowcaseMode.flatMapLatest { showcase ->
        if (showcase) flowOf(true) else _mockIsUploading
    }.stateIn(scope, SharingStarted.Eagerly, false)

    override val isPaused: StateFlow<Boolean> = _isShowcaseMode.flatMapLatest { showcase ->
        if (showcase) flowOf(false) else _mockIsPaused
    }.stateIn(scope, SharingStarted.Eagerly, false)

    override val currentUploadingItem: StateFlow<UploadItem?> = _isShowcaseMode.flatMapLatest { showcase ->
        if (showcase) flowOf(showcaseActiveItem) else _mockCurrentUploadingItem
    }.stateIn(scope, SharingStarted.Eagerly, null)

    override val queue: StateFlow<List<UploadItem>> = _isShowcaseMode.flatMapLatest { showcase ->
        if (showcase) flowOf(showcaseQueue) else _mockQueue
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    override val completedCount: StateFlow<Int> = _isShowcaseMode.flatMapLatest { showcase ->
        if (showcase) flowOf(88) else _mockCompletedCount
    }.stateIn(scope, SharingStarted.Eagerly, 0)

    override val skippedCount: StateFlow<Int> = MutableStateFlow(0).asStateFlow()

    override val conditionNotice: StateFlow<String?> = _isShowcaseMode.flatMapLatest { showcase ->
        if (showcase) flowOf(null) else _mockConditionNotice
    }.stateIn(scope, SharingStarted.Eagerly, null)

    override val uploadSpeed: StateFlow<String?> = _isShowcaseMode.flatMapLatest { showcase ->
        if (showcase) flowOf("12.4 MB/s") else _mockUploadSpeed
    }.stateIn(scope, SharingStarted.Eagerly, null)

    override val accountBlock: StateFlow<AccountBlock?> = _mockAccountBlock.asStateFlow()
    override val albumSyncState: StateFlow<AlbumSyncState> = _mockAlbumSyncState.asStateFlow()

    private var mockSimJob: Job? = null
    private var mockAlbumSyncJob: Job? = null
    private var demoScanJob: Job? = null

    override fun setShowcaseMode(enabled: Boolean) {
        LumenLogger.i("ShowcaseMode", "Screenshot Showcase mode set to: $enabled")
        if (enabled) {
            _isMockMode.value = false
            resetSimulationState()
            _mockSettings.value = _mockSettings.value.copy(developerModeUnlocked = true)
        }
        _isShowcaseMode.value = enabled
    }

    override fun setMockMode(enabled: Boolean) {
        LumenLogger.i("MockMode", "Mock mode set to: $enabled")
        if (enabled) {
            _isShowcaseMode.value = false
            // Reset the swipe nudge so enabling mock mode lets QA preview it right away.
            _mockSettings.value = _mockSettings.value.copy(
                developerModeUnlocked = true,
                hasShownAccountSwipeNudge = false
            )
        }
        _isMockMode.value = enabled
        if (enabled) {
            startMockSimulation()
        } else {
            _mockIsUploading.value = false
            resetSimulationState()
        }
    }

    override fun toggleSimulateOffline() {
        _simulateOffline.value = !_simulateOffline.value
        LumenLogger.d("MockToggles") { "ViewModel toggleSimulateOffline executed. New simulateOffline value: ${_simulateOffline.value}" }
    }

    override fun toggleSimulateMissingAlbum() {
        _simulateMissingAlbum.value = !_simulateMissingAlbum.value
        LumenLogger.d("MockToggles") { "ViewModel toggleSimulateMissingAlbum executed. New simulateMissingAlbum value: ${_simulateMissingAlbum.value}" }
    }

    override fun toggleConditionNotice() {
        val next = when (_mockConditionNotice.value) {
            null -> "Waiting for Wi-Fi"
            "Waiting for Wi-Fi" -> "Waiting for unmetered Wi-Fi"
            "Waiting for unmetered Wi-Fi" -> "Waiting for charger"
            "Waiting for charger" -> "Paused below 20% battery"
            "Paused below 20% battery" -> "Quiet hours (23:00–06:00)"
            else -> null
        }
        LumenLogger.d("MockMode", "Mock condition notice toggled to: $next")
        _mockConditionNotice.value = next
    }

    override fun addMockUploadItems() {
        val count = _mockQueue.value.size + 1
        LumenLogger.i("MockMode", "Added 2 simulated mock upload items (total queue size: ${_mockQueue.value.size + 2})")
        val newItems = listOf(
            UploadItem(
                id = UUID.randomUUID().toString(),
                filePath = "/sdcard/DCIM/Camera/MOCK_PHOTO_$count.jpg",
                fileName = "MOCK_PHOTO_$count.jpg",
                fileSize = 7_500_000L,
                status = UploadStatus.QUEUED
            ),
            UploadItem(
                id = UUID.randomUUID().toString(),
                filePath = "/sdcard/DCIM/Camera/MOCK_PHOTO_${count + 1}.heic",
                fileName = "MOCK_PHOTO_${count + 1}.heic",
                fileSize = 3_200_000L,
                status = UploadStatus.QUEUED
            )
        )
        _mockQueue.value = _mockQueue.value + newItems
        if (!_mockIsUploading.value) {
            startMockSimulation()
        }
    }

    override fun simulateUpdateAvailable(onEmitUpdate: (UpdateInfo) -> Unit) {
        onEmitUpdate(
            UpdateInfo(
                versionName = "1.0.3-mock",
                releaseNotes = """
                    ### What's New
                    - **Simulated Update**: This is a mock update changelog triggered from developer tools.
                    - **Markdown Support**: Fixed the parser to actually show bold text, bullets, and properly scaled headers.

                    ### Fixes
                    - Tested the update sheet UI scaling on tablets.
                    - Re-wired the download simulation.
                """.trimIndent(),
                downloadUrl = "mock://update",
                isUpdateAvailable = true
            )
        )
        LumenLogger.i("MockMode") { "Simulated update available notification" }
    }

    override fun simulateLargeScan(onScanState: (ScanState) -> Unit) {
        demoScanJob?.cancel()
        demoScanJob = scope.launch {
            val totalFakeFiles = 50_000
            val mockFolders = listOf("DCIM/Camera", "Pictures/Screenshots", "Download", "WhatsApp/Media", "Telegram")
            var currentFiles = 0
            while (currentFiles < totalFakeFiles && isActive) {
                delay(150L)
                currentFiles = (currentFiles + (1200..3500).random()).coerceAtMost(totalFakeFiles)
                onScanState(
                    ScanState.Scanning(
                        filesFound = currentFiles,
                        foldersScanned = (currentFiles / 1000) + 1,
                        currentFolderName = mockFolders.random()
                    )
                )
            }
            onScanState(ScanState.Done(totalFakeFiles))
            delay(1200L)
            onScanState(ScanState.Idle)
            LumenLogger.i("MockMode") { "Simulated mock scan completed: 50,000 files" }
        }
    }

    override fun cancelDemoScan() {
        demoScanJob?.cancel()
        demoScanJob = null
    }

    override fun simulateBlock(kind: AuthFailureKind, currentAccountEmail: String?) {
        val email = currentAccountEmail ?: "photos.vault@gmail.com"
        val retryAfterTs = if (kind == AuthFailureKind.RATE_LIMITED) System.currentTimeMillis() + 120_000L else null
        _mockAccountBlock.value = AccountBlock(
            kind = kind,
            timestamp = System.currentTimeMillis(),
            accountEmail = email,
            retryAfterTimestamp = retryAfterTs,
            rawDetail = "Simulated mock circuit breaker block: $kind"
        )
        LumenLogger.w("MockMode") { "Simulated mock circuit breaker block: $kind" }
    }

    override fun clearBlock() {
        _mockAccountBlock.value = null
    }

    /** Resets mock swipe nudge and ensures >=2 mock accounts exist for QA replay. */
    override fun replayAccountSwipeNudge() {
        if (!_isMockMode.value) return
        if (_mockAccounts.value.size < 2) {
            _mockAccounts.value = _mockAccounts.value + GoogleAccount(
                email = "qa.tester@lumen.dev",
                credentialString = "mock_cred_2",
                displayName = "Lumen QA Tester"
            )
        }
        _mockSettings.value = _mockSettings.value.copy(hasShownAccountSwipeNudge = false)
        _swipeNudgeNonce.value += 1
        _scrollToAccountForNudge.value = true
    }

    override fun consumeScrollToAccountForNudge() {
        _scrollToAccountForNudge.value = false
    }

    override fun triggerCompletionPun() {
        _forcedPunTitle.value = EasterEggsManager.getCompletionTitle(appContext, force = true)
    }

    override fun cycleEmptySubtitle() {
        _emptyStateSubtitle.value = EasterEggsManager.getEmptyStateSubtitle(appContext, force = true)
    }

    override fun triggerLightsOff() {
        _lightsOffNonce.value++
    }

    override fun triggerShakeFlicker() {
        _shakeFlickerNonce.value++
    }

    override fun onDeveloperModeChanged(unlocked: Boolean) {
        if (!unlocked) {
            _isShowcaseMode.value = false
            _isMockMode.value = false
            resetSimulationState()
        }
        _mockSettings.value = _mockSettings.value.copy(developerModeUnlocked = unlocked)
    }

    override fun handleStartBackup(): Boolean {
        if (!_isMockMode.value) return false
        if (_mockIsUploading.value) return true
        _mockIsUploading.value = true
        startMockSimulation()
        return true
    }

    override fun handleUploadSelectedUris(uris: List<Uri>, isOnline: Boolean): Boolean {
        if (!_isMockMode.value) return false
        if (!isOnline) {
            LumenLogger.w("BackupUI", "Cannot upload selected URIs in mock mode: No internet connection")
            Toast.makeText(appContext, appContext.getString(R.string.backup_offline_toast), Toast.LENGTH_SHORT).show()
            return true
        }
        if (uris.isEmpty()) return true
        scope.launch {
            val simulatedItems = withContext(Dispatchers.IO) {
                uris.mapIndexed { index, uri ->
                    UploadItem(
                        id = UUID.randomUUID().toString(),
                        filePath = uri.toString(),
                        fileName = MediaFileReader.getFileNameFromUri(appContext, uri),
                        fileSize = 6_400_000L + (index * 1_200_000L),
                        status = UploadStatus.QUEUED
                    )
                }
            }
            if (!_isMockMode.value) return@launch
            LumenLogger.i("MockMode", "Enqueued ${simulatedItems.size} simulated mock upload items from picker/share")
            _mockQueue.value = _mockQueue.value + simulatedItems
            if (!_mockIsUploading.value) {
                startMockSimulation(resetCounts = false)
            } else {
                _mockIsPaused.value = false
            }
        }
        return true
    }

    override fun handlePauseBackup(): Boolean {
        if (!_isMockMode.value) return false
        if (_mockIsUploading.value) {
            _mockIsPaused.value = true
            _mockUploadSpeed.value = null
        }
        return true
    }

    override fun handleResumeBackup(): Boolean {
        if (!_isMockMode.value) return false
        if (_mockIsPaused.value) {
            _mockIsPaused.value = false
            return true
        }
        if (_mockIsUploading.value) return true
        val hasPending = _mockQueue.value.any {
            it.status == UploadStatus.QUEUED ||
                it.status == UploadStatus.UPLOADING ||
                it.status == UploadStatus.HASHING ||
                it.status == UploadStatus.CHECKING ||
                it.status == UploadStatus.COMMITTING
        }
        if (hasPending) {
            _mockQueue.value = _mockQueue.value.map { item ->
                when (item.status) {
                    UploadStatus.HASHING, UploadStatus.CHECKING, UploadStatus.COMMITTING ->
                        item.copy(status = UploadStatus.QUEUED, bytesUploaded = 0L, error = null)
                    else -> item
                }
            }
            _mockIsUploading.value = true
            startMockSimulation(resetCounts = false)
        }
        return true
    }

    override fun handleCancelBackup(): Boolean {
        if (!_isMockMode.value) return false
        _mockIsPaused.value = false
        _mockIsUploading.value = false
        mockSimJob?.cancel()
        mockSimJob = null
        _mockUploadSpeed.value = null
        _mockQueue.value = _mockQueue.value.filter {
            it.status == UploadStatus.COMPLETED || it.status == UploadStatus.SKIPPED || it.status == UploadStatus.FAILED
        }
        _mockCurrentUploadingItem.value = null
        return true
    }

    override fun handleClearCompleted(): Boolean {
        if (!_isMockMode.value) return false
        _mockQueue.value = _mockQueue.value.filter {
            it.status != UploadStatus.COMPLETED &&
                it.status != UploadStatus.SKIPPED &&
                it.status != UploadStatus.FAILED
        }
        return true
    }

    override fun handleRetryFailed(): Boolean {
        if (!_isMockMode.value) return false
        _mockQueue.value = _mockQueue.value.map { item ->
            if (item.status == UploadStatus.FAILED || item.status == UploadStatus.STOPPED) {
                item.copy(status = UploadStatus.QUEUED, error = null, bytesUploaded = 0L)
            } else item
        }
        _mockIsUploading.value = true
        startMockSimulation()
        return true
    }

    override fun handleRetrySingleItem(itemId: String): Boolean {
        if (!_isMockMode.value) return false
        if (_mockQueue.value.none { it.id == itemId }) return true
        LumenLogger.i("BackupUI", "Retrying mock item $itemId")
        _mockQueue.value = _mockQueue.value.map { item ->
            if (item.id == itemId) {
                item.copy(status = UploadStatus.QUEUED, error = null, bytesUploaded = 0L)
            } else item
        }
        _mockIsPaused.value = false
        if (!_mockIsUploading.value) {
            _mockIsUploading.value = true
            startMockSimulation(resetCounts = false)
        }
        return true
    }

    override fun handleToggleFolder(path: String, accountEmail: String?, enabled: Boolean): Boolean {
        if (!_isMockMode.value) return false
        _mockSettings.value = _mockSettings.value.copy(
            folders = _mockSettings.value.folders.map {
                if (SettingsRepository.matchesFolderPath(it.path, path) && matchesAccount(it.accountEmail, accountEmail)) {
                    it.copy(enabled = enabled)
                } else it
            }
        )
        return true
    }

    override fun handleAddFolder(
        folder: BackupFolder,
        previousAccountEmail: String?,
        albumChangedOrSet: Boolean
    ): Boolean {
        if (!_isMockMode.value) return false
        _mockSettings.value = _mockSettings.value.copy(
            folders = _mockSettings.value.folders.filterNot {
                SettingsRepository.matchesFolderPath(it.path, folder.path) && (
                    matchesAccount(it.accountEmail, folder.accountEmail) ||
                        (previousAccountEmail != null && matchesAccount(it.accountEmail, previousAccountEmail))
                    )
            } + folder
        )
        if (albumChangedOrSet && _mockSettings.value.autoSyncAlbums && folder.enabled) {
            runMockAlbumSync(listOf(folder))
        }
        return true
    }

    override fun handleDiscoverDeviceFolders(onEmitFolders: (List<LocalMediaFolder>) -> Unit): Boolean {
        if (!_isMockMode.value && !_isShowcaseMode.value) return false
        val nowSec = System.currentTimeMillis() / 1000L
        onEmitFolders(
            listOf(
                LocalMediaFolder("/sdcard/DCIM/Camera", "Camera", 1240, 1180, 60, null, nowSec - 120),
                LocalMediaFolder("/sdcard/Pictures/Screenshots", "Screenshots", 342, 342, 0, null, nowSec - 900),
                LocalMediaFolder("/sdcard/Pictures/Snapseed", "Snapseed", 58, 58, 0, null, nowSec - 3600),
                LocalMediaFolder("/sdcard/Pictures/Instagram", "Instagram", 184, 170, 14, null, nowSec - 7200),
                LocalMediaFolder("/sdcard/Movies/Telegram", "Telegram", 24, 0, 24, null, nowSec - 10800),
                LocalMediaFolder("/sdcard/Pictures/Telegram", "Telegram", 62, 62, 0, null, nowSec - 12600),
                LocalMediaFolder("/sdcard/Download", "Download", 47, 41, 6, null, nowSec - 14400)
            )
        )
        return true
    }

    override fun handleSyncAlbums(folders: List<BackupFolder>): Boolean {
        if (!_isMockMode.value && !_isShowcaseMode.value) return false
        runMockAlbumSync(folders)
        return true
    }

    override fun cancelAlbumSync() {
        mockAlbumSyncJob?.cancel()
        mockAlbumSyncJob = null
        _mockAlbumSyncState.value = AlbumSyncState.Idle
    }

    override fun dismissAlbumSyncState() {
        if (_mockAlbumSyncState.value !is AlbumSyncState.Syncing) {
            _mockAlbumSyncState.value = AlbumSyncState.Idle
        }
    }

    override fun handleRemoveFolder(path: String, accountEmail: String?): Boolean {
        if (!_isMockMode.value) return false
        _mockSettings.value = _mockSettings.value.copy(
            folders = _mockSettings.value.folders.filterNot {
                SettingsRepository.matchesFolderPath(it.path, path) && matchesAccount(it.accountEmail, accountEmail)
            }
        )
        return true
    }

    override fun handleSetIncludeSubfolders(path: String, accountEmail: String?, includeSubfolders: Boolean): Boolean {
        if (!_isMockMode.value) return false
        _mockSettings.value = _mockSettings.value.copy(
            folders = _mockSettings.value.folders.map {
                if (SettingsRepository.matchesFolderPath(it.path, path) && matchesAccount(it.accountEmail, accountEmail)) {
                    it.copy(includeSubfolders = includeSubfolders)
                } else it
            }
        )
        return true
    }

    override fun handleSetFolderDeleteAfterBackup(path: String, accountEmail: String?, enabled: Boolean): Boolean {
        if (!_isMockMode.value) return false
        _mockSettings.value = _mockSettings.value.copy(
            folders = _mockSettings.value.folders.map {
                if (SettingsRepository.matchesFolderPath(it.path, path) && matchesAccount(it.accountEmail, accountEmail)) {
                    it.copy(deleteAfterBackup = enabled)
                } else it
            }
        )
        return true
    }

    override fun handleUpdateSettings(transform: (BackupSettings) -> BackupSettings): Boolean {
        if (!_isMockMode.value) return false
        _mockSettings.value = transform(_mockSettings.value)
        return true
    }

    override fun handleSelectAccount(email: String): Boolean {
        if (!_isMockMode.value) return false
        _mockSelectedAccount.value = _mockAccounts.value.firstOrNull { it.email == email }
        return true
    }

    override fun handleUpdateDisplayName(email: String, displayName: String): Boolean {
        if (!_isMockMode.value) return false
        _mockAccounts.value = _mockAccounts.value.map {
            if (it.email == email) it.copy(displayName = displayName) else it
        }
        if (_mockSelectedAccount.value?.email == email) {
            _mockSelectedAccount.value = _mockSelectedAccount.value?.copy(displayName = displayName)
        }
        return true
    }

    override fun handleRemoveAccount(email: String): Boolean {
        if (!_isMockMode.value) return false
        _mockAccounts.value = _mockAccounts.value.filter { it.email != email }
        if (_mockSelectedAccount.value?.email == email) {
            _mockSelectedAccount.value = _mockAccounts.value.firstOrNull()
        }
        return true
    }

    override fun handleAddAccount(): Boolean {
        if (!_isMockMode.value) return false
        val count = _mockAccounts.value.size + 1
        val newAcc = GoogleAccount("user$count@example.com", "mock_cred_$count", "User $count")
        _mockAccounts.value = _mockAccounts.value + newAcc
        _mockSelectedAccount.value = newAcc
        return true
    }

    private fun resetSimulationState() {
        _mockIsPaused.value = false
        _forcedPunTitle.value = null
        _emptyStateSubtitle.value = null
        _simulateOffline.value = false
        _simulateMissingAlbum.value = false
        _mockAccountBlock.value = null
        mockSimJob?.cancel()
        mockSimJob = null
    }

    private fun runMockAlbumSync(folders: List<BackupFolder>) {
        mockAlbumSyncJob?.cancel()
        mockAlbumSyncJob = scope.launch {
            val totalFiles = folders.size * 24
            var processed = 0
            var added = 0
            for (folder in folders) {
                for (i in 1..24) {
                    delay(45L)
                    processed++
                    if (i % 2 == 0) added++
                    _mockAlbumSyncState.value = AlbumSyncState.Syncing(
                        currentFolderName = folder.displayName,
                        processedFiles = processed,
                        totalFiles = totalFiles,
                        addedCount = added
                    )
                }
            }
            _mockAlbumSyncState.value = AlbumSyncState.Done(
                matchedCount = added,
                addedCount = added,
                notInCloudCount = totalFiles - added,
                folderCount = folders.size
            )
        }
    }

    private fun startMockSimulation(resetCounts: Boolean = true) {
        mockSimJob?.cancel()
        _mockIsPaused.value = false
        _mockIsUploading.value = true
        if (resetCounts) {
            _mockCompletedCount.value = 0
        }

        val mockRunId = "Mock Run 1"
        LumenLogger.logRunStart(
            runId = mockRunId,
            queuedCount = _mockQueue.value.size,
            wifiOnly = _mockSettings.value.wifiOnly,
            chargingOnly = _mockSettings.value.chargingOnly,
            storageSaver = _mockSettings.value.storageSaverQuality,
            useQuota = _mockSettings.value.useQuota,
            threads = _mockSettings.value.uploadThreads,
            isMock = true
        )

        mockSimJob = scope.launch {
            var uploadedCount = 0
            var skippedCount = 0
            var failedCount = 0
            var totalBytesProcessed = 0L
            val simStart = System.currentTimeMillis()

            while (isSimRunning()) {
                awaitUnpaused()
                if (!isSimRunning()) break

                val active = resolveNextSimItem() ?: break
                if (!streamMockBytes(active)) break

                val outcome = finishMockItem(active, mockRunId)
                when (outcome) {
                    UploadOutcome.FAILED -> failedCount++
                    UploadOutcome.SKIPPED_DUPLICATE -> skippedCount++
                    else -> {
                        uploadedCount++
                        totalBytesProcessed += active.fileSize
                        _mockCompletedCount.value += 1
                    }
                }
                _mockCurrentUploadingItem.value = null
                delay(200)
            }

            _mockIsPaused.value = false
            _mockIsUploading.value = false
            _mockCurrentUploadingItem.value = null
            _mockUploadSpeed.value = null

            val simDuration = (System.currentTimeMillis() - simStart).coerceAtLeast(1)
            val avgSpeed = (totalBytesProcessed.toDouble() * 1000.0) / simDuration.toDouble()
            LumenLogger.logRunSummary(
                runId = mockRunId,
                uploadedCount = uploadedCount,
                skippedCount = skippedCount,
                failedCount = failedCount,
                totalBytes = totalBytesProcessed,
                durationMs = simDuration,
                avgSpeedBps = avgSpeed,
                isMock = true
            )
        }
    }

    private fun isSimRunning(): Boolean = _isMockMode.value && _mockIsUploading.value

    private suspend fun awaitUnpaused() {
        while (_mockIsPaused.value && isSimRunning()) {
            delay(150)
        }
    }

    private suspend fun resolveNextSimItem(): UploadItem? {
        val existing = _mockQueue.value.firstOrNull { it.status == UploadStatus.UPLOADING }
        if (existing != null) return existing
        val next = _mockQueue.value.firstOrNull { it.status == UploadStatus.QUEUED } ?: return null

        updateMockItem(next.id) { it.copy(status = UploadStatus.HASHING) }
        _mockCurrentUploadingItem.value = next.copy(status = UploadStatus.HASHING)
        delay(400)
        awaitUnpaused()
        if (!isSimRunning()) return null

        updateMockItem(next.id) { it.copy(status = UploadStatus.CHECKING) }
        _mockCurrentUploadingItem.value = next.copy(status = UploadStatus.CHECKING)
        delay(400)
        awaitUnpaused()
        if (!isSimRunning()) return null

        val active = next.copy(status = UploadStatus.UPLOADING, bytesUploaded = 0L)
        updateMockItem(next.id) { active }
        _mockCurrentUploadingItem.value = active
        return active
    }

    private suspend fun streamMockBytes(active: UploadItem): Boolean {
        val totalBytes = active.fileSize
        var currentBytes = active.bytesUploaded
        val step = (totalBytes / 20).coerceAtLeast(150 * 1024)
        _mockUploadSpeed.value = "8.4 MB/s"

        while (currentBytes < totalBytes && isSimRunning()) {
            awaitUnpaused()
            if (!isSimRunning()) return false
            delay(80)
            awaitUnpaused()
            if (!isSimRunning()) return false
            currentBytes = (currentBytes + step).coerceAtMost(totalBytes)
            val updated = active.copy(bytesUploaded = currentBytes)
            _mockCurrentUploadingItem.value = updated
            updateMockItem(active.id) { updated }
            _mockUploadSpeed.value = if ((currentBytes / 1024) % 2 == 0L) "8.6 MB/s" else "8.2 MB/s"
        }
        return isSimRunning()
    }

    private suspend fun finishMockItem(active: UploadItem, mockRunId: String): UploadOutcome {
        _mockUploadSpeed.value = null
        val committing = active.copy(status = UploadStatus.COMMITTING, bytesUploaded = active.fileSize)
        _mockCurrentUploadingItem.value = committing
        updateMockItem(active.id) { committing }
        delay(300)

        return when {
            active.fileName.contains("CORRUPTED", ignoreCase = true) -> {
                val classified = ErrorClassifier.classify(null, 504, "Scotty upload server timeout (HTTP 504)")
                LumenLogger.logFileResult(
                    runId = mockRunId,
                    fileName = active.fileName,
                    sizeBytes = active.fileSize,
                    durationMs = 1200L,
                    outcome = UploadOutcome.FAILED,
                    reasonCode = classified.reasonCode,
                    userMessage = classified.userMessage,
                    suggestedAction = classified.suggestedAction,
                    rawMessage = "Scotty upload server timeout (HTTP 504)",
                    isMock = true
                )
                updateMockItem(active.id) { it.copy(status = UploadStatus.FAILED) }
                UploadOutcome.FAILED
            }
            active.fileName.contains("SKIPPED", ignoreCase = true) || active.status == UploadStatus.SKIPPED -> {
                LumenLogger.logFileResult(
                    runId = mockRunId,
                    fileName = active.fileName,
                    sizeBytes = active.fileSize,
                    durationMs = 300L,
                    outcome = UploadOutcome.SKIPPED_DUPLICATE,
                    reasonCode = "DUPLICATE",
                    userMessage = "Skipped (already in Google Photos)",
                    suggestedAction = "No action needed.",
                    rawMessage = "Duplicate cloud match",
                    isMock = true
                )
                updateMockItem(active.id) { it.copy(status = UploadStatus.SKIPPED) }
                UploadOutcome.SKIPPED_DUPLICATE
            }
            else -> {
                LumenLogger.logFileResult(
                    runId = mockRunId,
                    fileName = active.fileName,
                    sizeBytes = active.fileSize,
                    durationMs = 1100L,
                    outcome = UploadOutcome.UPLOADED,
                    rawMessage = "Upload SUCCESS mediaKey=mock_key_${active.id.take(4)}",
                    isMock = true
                )
                updateMockItem(active.id) { it.copy(status = UploadStatus.COMPLETED) }
                UploadOutcome.UPLOADED
            }
        }
    }

    private fun updateMockItem(id: String, transform: (UploadItem) -> UploadItem) {
        _mockQueue.value = _mockQueue.value.map { if (it.id == id) transform(it) else it }
    }

    private fun matchesAccount(e1: String?, e2: String?): Boolean {
        if (e1.isNullOrBlank() && e2.isNullOrBlank()) return true
        if (e1.isNullOrBlank() || e2.isNullOrBlank()) return false
        return e1.equals(e2, ignoreCase = true)
    }
}
