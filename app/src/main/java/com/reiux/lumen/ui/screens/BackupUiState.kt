package com.reiux.lumen.ui.screens

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.reiux.lumen.data.model.AccountBlock
import com.reiux.lumen.data.model.ActiveAlbumOverride
import com.reiux.lumen.data.model.AlbumTargetMode
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.model.UploadItem
import com.reiux.lumen.data.model.UploadStatus
import com.reiux.lumen.data.network.GoogleAlbum
import com.reiux.lumen.ui.ScanState

@Immutable
data class BackupUiState(
    val selectedAccount: GoogleAccount?,
    val accounts: List<GoogleAccount> = emptyList(),
    val remoteAlbums: List<GoogleAlbum> = emptyList(),
    val isUploading: Boolean = false,
    val isPaused: Boolean = false,
    val isOnline: Boolean = true,
    val simulateOffline: Boolean = false,
    val simulateMissingAlbum: Boolean = false,
    val currentUploadingItem: UploadItem? = null,
    val queue: List<UploadItem> = emptyList(),
    val completedCount: Int = 0,
    val skippedCount: Int = 0,
    val storageSaverQuality: Boolean = false,
    val useQuota: Boolean = false,
    val uploadSpeed: String? = null,
    val conditionNotice: String? = null,
    val scanState: ScanState = ScanState.Idle,
    val isMockMode: Boolean = false,
    val unlockedPrismTheme: Boolean = false,
    val forcedSeason: String = "NONE",
    val triggerPickMediaNonce: Int = 0,
    val shouldShowAccountSwipeNudge: Boolean = false,
    val accountSwipeNudgeNonce: Int = 0,
    val scrollToAccountForNudge: Boolean = false,
    val addAccountError: String? = null,
    val isAddingAccount: Boolean = false,
    val accountBlock: AccountBlock? = null,
    val isAlbumsScreenOpen: Boolean = false,
    val externalForcedPunTitle: String? = null,
    val externalEmptyStateSubtitle: String? = null,
    val externalShakeFlickerNonce: Int = 0,
    val activeAlbumOverride: ActiveAlbumOverride? = null,
) {
    val actualIsOffline: Boolean
        get() = !isOnline || simulateOffline

    val missingAlbum: GoogleAlbum?
        get() = remoteAlbums.find { it.isMissing }

    val hasMissingAlbum: Boolean
        get() = simulateMissingAlbum || queue.any { it.status == UploadStatus.STOPPED }

    val effectiveForcedPunTitle: String?
        get() = if (isMockMode) externalForcedPunTitle else null

    val showMockCompletionCelebration: Boolean
        get() = effectiveForcedPunTitle != null

    val heroButtonsEnabled: Boolean
        get() = selectedAccount != null && !actualIsOffline
}

@Immutable
data class BackupActions(
    val onStartBackup: () -> Unit,
    val onUploadFilesWithAlbumTarget: (List<Uri>, GoogleAccount?, AlbumTargetMode, String?, String?) -> Unit = { _, _, _, _, _ -> },
    val onAddAlbum: (keyOrUrl: String, nickname: String, targetEmail: String?) -> GoogleAlbum = { k, n, e -> GoogleAlbum(k, n, e) },
    val onOpenAlbumManager: () -> Unit = {},
    val onPauseBackup: () -> Unit = {},
    val onResumeBackup: () -> Unit = {},
    val onCancelBackup: () -> Unit = {},
    val onCancelScan: () -> Unit = {},
    val onClearCompleted: () -> Unit,
    val onRetryFailed: () -> Unit = {},
    val onRetryItem: (String) -> Unit = {},
    val onConsumedPickMedia: () -> Unit = {},
    val onSelectAccount: (GoogleAccount) -> Unit = {},
    val onConsumedScrollToAccountForNudge: () -> Unit = {},
    val onAccountSwipeNudgeShown: () -> Unit = {},
    val onAddAccountToken: (String) -> Unit = {},
    val onAddAccountCredential: (String) -> Unit = {},
    val onRemoveAccount: (String) -> Unit = {},
    val onClearAddAccountError: () -> Unit = {},
    val onNavigateToAccounts: () -> Unit,
    val onUnlockPrismTheme: () -> Unit = {},
    val onClearBlock: () -> Unit = {},
    val onOpenTripAlbumConfig: () -> Unit = {},
    val onClearTripAlbumOverride: () -> Unit = {},
    val onOpenQualitySettings: () -> Unit = {},
)

@Stable
internal class BackupDialogState(
    initialShowSignIn: Boolean = false,
    initialPendingReauth: Boolean = false,
    initialShowRestrictedRemove: Boolean = false,
    initialShowAccountSwitchBlocked: Boolean = false,
    initialPendingPickedUriStrings: List<String>? = null,
) {
    var showSignInDialog by mutableStateOf(initialShowSignIn)
    var hasPendingReauth by mutableStateOf(initialPendingReauth)
    var showRestrictedRemoveDialog by mutableStateOf(initialShowRestrictedRemove)
    var showAccountSwitchBlockedDialog by mutableStateOf(initialShowAccountSwitchBlocked)
    var pendingPickedUriStrings by mutableStateOf(initialPendingPickedUriStrings)
}

internal fun filterBackupQueue(queue: List<UploadItem>, activeFilter: String?): List<UploadItem> {
    return when (activeFilter) {
        "uploading" -> queue.filter {
            it.status == UploadStatus.UPLOADING ||
                it.status == UploadStatus.HASHING ||
                it.status == UploadStatus.CHECKING ||
                it.status == UploadStatus.COMMITTING
        }
        "failed" -> queue.filter {
            it.status == UploadStatus.FAILED || it.status == UploadStatus.STOPPED
        }
        "done" -> queue.filter {
            it.status == UploadStatus.COMPLETED || it.status == UploadStatus.SKIPPED
        }
        else -> queue
    }
}

internal fun resolveUploadAccountBadge(
    accountEmail: String?,
    accountsByLowerEmail: Map<String, GoogleAccount>,
    showAccountBadge: Boolean
): String? {
    if (!showAccountBadge || accountEmail.isNullOrBlank()) return null
    val acc = accountsByLowerEmail[accountEmail.lowercase()]
    return acc?.displayName?.takeIf { it.isNotBlank() && it != "null" }
        ?: accountEmail.substringBefore("@")
}
