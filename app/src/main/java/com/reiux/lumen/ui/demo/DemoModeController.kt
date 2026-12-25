package com.reiux.lumen.ui.demo

import android.net.Uri
import com.reiux.lumen.data.model.AccountBlock
import com.reiux.lumen.data.model.AlbumTargetMode
import com.reiux.lumen.data.model.AuthFailureKind
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.BackupSettings
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.model.UpdateInfo
import com.reiux.lumen.util.LocalMediaFolder
import com.reiux.lumen.data.model.UploadItem
import com.reiux.lumen.data.repository.AlbumSyncState
import com.reiux.lumen.ui.ScanState
import kotlinx.coroutines.flow.StateFlow

interface DemoModeController {
    val isSupported: Boolean
    val isMockMode: StateFlow<Boolean>
    val isShowcaseMode: StateFlow<Boolean>
    val simulateOffline: StateFlow<Boolean>
    val simulateMissingAlbum: StateFlow<Boolean>

    val accounts: StateFlow<List<GoogleAccount>>
    val selectedAccount: StateFlow<GoogleAccount?>
    val settings: StateFlow<BackupSettings>
    val isUploading: StateFlow<Boolean>
    val isPaused: StateFlow<Boolean>
    val currentUploadingItem: StateFlow<UploadItem?>
    val queue: StateFlow<List<UploadItem>>
    val completedCount: StateFlow<Int>
    val skippedCount: StateFlow<Int>
    val conditionNotice: StateFlow<String?>
    val uploadSpeed: StateFlow<String?>
    val accountBlock: StateFlow<AccountBlock?>
    val albumSyncState: StateFlow<AlbumSyncState>

    val swipeNudgeNonce: StateFlow<Int>
    val scrollToAccountForNudge: StateFlow<Boolean>
    val forcedPunTitle: StateFlow<String?>
    val emptyStateSubtitle: StateFlow<String?>
    val lightsOffNonce: StateFlow<Int>
    val shakeFlickerNonce: StateFlow<Int>

    fun setShowcaseMode(enabled: Boolean)
    fun toggleShowcaseMode() = setShowcaseMode(!isShowcaseMode.value)
    fun setMockMode(enabled: Boolean)
    fun toggleMockMode() = setMockMode(!isMockMode.value)
    fun toggleSimulateOffline()
    fun toggleSimulateMissingAlbum()
    fun toggleConditionNotice()
    fun addMockUploadItems()
    fun simulateUpdateAvailable(onEmitUpdate: (UpdateInfo) -> Unit)
    fun simulateLargeScan(onScanState: (ScanState) -> Unit)
    fun cancelDemoScan()
    fun simulateBlock(kind: AuthFailureKind, currentAccountEmail: String?)
    fun clearBlock()
    fun replayAccountSwipeNudge()
    fun consumeScrollToAccountForNudge()
    fun triggerCompletionPun()
    fun cycleEmptySubtitle()
    fun triggerLightsOff()
    fun triggerShakeFlicker()
    fun onDeveloperModeChanged(unlocked: Boolean)

    // Mutation delegates: return true when handled by active mock/showcase mode.
    fun handleStartBackup(): Boolean
    fun handleUploadSelectedUris(uris: List<Uri>, isOnline: Boolean): Boolean
    fun handlePauseBackup(): Boolean
    fun handleResumeBackup(): Boolean
    fun handleCancelBackup(): Boolean
    fun handleClearCompleted(): Boolean
    fun handleRetryFailed(): Boolean
    fun handleRetrySingleItem(itemId: String): Boolean
    fun handleToggleFolder(path: String, accountEmail: String?, enabled: Boolean): Boolean
    fun handleAddFolder(
        folder: BackupFolder,
        previousAccountEmail: String?,
        albumChangedOrSet: Boolean
    ): Boolean
    fun handleDiscoverDeviceFolders(onEmitFolders: (List<LocalMediaFolder>) -> Unit): Boolean
    fun handleSyncAlbums(folders: List<BackupFolder>): Boolean
    fun cancelAlbumSync()
    fun dismissAlbumSyncState()
    fun handleRemoveFolder(path: String, accountEmail: String?): Boolean
    fun handleSetIncludeSubfolders(path: String, accountEmail: String?, includeSubfolders: Boolean): Boolean
    fun handleSetFolderDeleteAfterBackup(path: String, accountEmail: String?, enabled: Boolean): Boolean
    fun handleUpdateSettings(transform: (BackupSettings) -> BackupSettings): Boolean
    fun handleSelectAccount(email: String): Boolean
    fun handleUpdateDisplayName(email: String, displayName: String): Boolean
    fun handleRemoveAccount(email: String): Boolean
    fun handleAddAccount(): Boolean
}
