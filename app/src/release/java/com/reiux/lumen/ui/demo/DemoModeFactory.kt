package com.reiux.lumen.ui.demo

import android.content.Context
import android.net.Uri
import com.reiux.lumen.data.model.AccountBlock
import com.reiux.lumen.data.model.AuthFailureKind
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.BackupSettings
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.model.UpdateInfo
import com.reiux.lumen.util.LocalMediaFolder
import com.reiux.lumen.data.model.UploadItem
import com.reiux.lumen.data.repository.AlbumSyncState
import com.reiux.lumen.ui.ScanState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private class NoOpDemoModeController : DemoModeController {
    override val isSupported: Boolean = false
    override val isMockMode: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    override val isShowcaseMode: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    override val simulateOffline: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    override val simulateMissingAlbum: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    override val accounts: StateFlow<List<GoogleAccount>> = MutableStateFlow<List<GoogleAccount>>(emptyList()).asStateFlow()
    override val selectedAccount: StateFlow<GoogleAccount?> = MutableStateFlow<GoogleAccount?>(null).asStateFlow()
    override val settings: StateFlow<BackupSettings> = MutableStateFlow(BackupSettings()).asStateFlow()
    override val isUploading: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    override val isPaused: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    override val currentUploadingItem: StateFlow<UploadItem?> = MutableStateFlow<UploadItem?>(null).asStateFlow()
    override val queue: StateFlow<List<UploadItem>> = MutableStateFlow<List<UploadItem>>(emptyList()).asStateFlow()
    override val completedCount: StateFlow<Int> = MutableStateFlow(0).asStateFlow()
    override val skippedCount: StateFlow<Int> = MutableStateFlow(0).asStateFlow()
    override val conditionNotice: StateFlow<String?> = MutableStateFlow<String?>(null).asStateFlow()
    override val uploadSpeed: StateFlow<String?> = MutableStateFlow<String?>(null).asStateFlow()
    override val accountBlock: StateFlow<AccountBlock?> = MutableStateFlow<AccountBlock?>(null).asStateFlow()
    override val albumSyncState: StateFlow<AlbumSyncState> = MutableStateFlow<AlbumSyncState>(AlbumSyncState.Idle).asStateFlow()
    override val swipeNudgeNonce: StateFlow<Int> = MutableStateFlow(0).asStateFlow()
    override val scrollToAccountForNudge: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    override val forcedPunTitle: StateFlow<String?> = MutableStateFlow<String?>(null).asStateFlow()
    override val emptyStateSubtitle: StateFlow<String?> = MutableStateFlow<String?>(null).asStateFlow()
    override val lightsOffNonce: StateFlow<Int> = MutableStateFlow(0).asStateFlow()
    override val shakeFlickerNonce: StateFlow<Int> = MutableStateFlow(0).asStateFlow()

    override fun setShowcaseMode(enabled: Boolean) = Unit
    override fun setMockMode(enabled: Boolean) = Unit
    override fun toggleSimulateOffline() = Unit
    override fun toggleSimulateMissingAlbum() = Unit
    override fun toggleConditionNotice() = Unit
    override fun addMockUploadItems() = Unit
    override fun simulateUpdateAvailable(onEmitUpdate: (UpdateInfo) -> Unit) = Unit
    override fun simulateLargeScan(onScanState: (ScanState) -> Unit) = Unit
    override fun cancelDemoScan() = Unit
    override fun simulateBlock(kind: AuthFailureKind, currentAccountEmail: String?) = Unit
    override fun clearBlock() = Unit
    override fun replayAccountSwipeNudge() = Unit
    override fun consumeScrollToAccountForNudge() = Unit
    override fun triggerCompletionPun() = Unit
    override fun cycleEmptySubtitle() = Unit
    override fun triggerLightsOff() = Unit
    override fun triggerShakeFlicker() = Unit
    override fun onDeveloperModeChanged(unlocked: Boolean) = Unit

    override fun handleStartBackup(): Boolean = false
    override fun handleUploadSelectedUris(uris: List<Uri>, isOnline: Boolean): Boolean = false
    override fun handlePauseBackup(): Boolean = false
    override fun handleResumeBackup(): Boolean = false
    override fun handleCancelBackup(): Boolean = false
    override fun handleClearCompleted(): Boolean = false
    override fun handleRetryFailed(): Boolean = false
    override fun handleRetrySingleItem(itemId: String): Boolean = false
    override fun handleToggleFolder(path: String, accountEmail: String?, enabled: Boolean): Boolean = false
    override fun handleAddFolder(folder: BackupFolder, previousAccountEmail: String?, albumChangedOrSet: Boolean): Boolean = false
    override fun handleDiscoverDeviceFolders(onEmitFolders: (List<LocalMediaFolder>) -> Unit): Boolean = false
    override fun handleSyncAlbums(folders: List<BackupFolder>): Boolean = false
    override fun cancelAlbumSync() = Unit
    override fun dismissAlbumSyncState() = Unit
    override fun handleRemoveFolder(path: String, accountEmail: String?): Boolean = false
    override fun handleSetIncludeSubfolders(path: String, accountEmail: String?, includeSubfolders: Boolean): Boolean = false
    override fun handleSetFolderDeleteAfterBackup(path: String, accountEmail: String?, enabled: Boolean): Boolean = false
    override fun handleUpdateSettings(transform: (BackupSettings) -> BackupSettings): Boolean = false
    override fun handleSelectAccount(email: String): Boolean = false
    override fun handleUpdateDisplayName(email: String, displayName: String): Boolean = false
    override fun handleRemoveAccount(email: String): Boolean = false
    override fun handleAddAccount(): Boolean = false
}

fun createDemoModeController(appContext: Context, scope: CoroutineScope): DemoModeController =
    NoOpDemoModeController()
