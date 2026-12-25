package com.reiux.lumen.data.model

import androidx.compose.runtime.Immutable
import com.reiux.lumen.util.MediaPermissionState

enum class BackupSurfaceState {
    NO_ACCOUNT,
    PERMISSION_REQUIRED,
    ACCOUNT_BLOCKED,
    PAUSED,
    WAITING_CONDITION,
    SYNCING,
    IDLE
}

@Immutable
data class BackupSurfaceSnapshot(
    val state: BackupSurfaceState,
    val pendingCount: Int,
    val conditionNotice: String? = null,
    val blockKind: AuthFailureKind? = null,
    val activeFileName: String? = null
)

data class BackupSurfaceInput(
    val hasAccount: Boolean,
    val mediaPermissionState: MediaPermissionState,
    val accountBlock: AccountBlock?,
    val isUploading: Boolean,
    val isPaused: Boolean,
    val conditionNotice: String?,
    val pendingCount: Int,
    val activeFileName: String? = null
)

fun computeBackupSurfaceSnapshot(input: BackupSurfaceInput): BackupSurfaceSnapshot {
    val state = when {
        !input.hasAccount -> BackupSurfaceState.NO_ACCOUNT
        input.isUploading && input.isPaused -> BackupSurfaceState.PAUSED
        input.isUploading && !input.conditionNotice.isNullOrBlank() -> BackupSurfaceState.WAITING_CONDITION
        input.isUploading -> BackupSurfaceState.SYNCING
        input.accountBlock != null -> BackupSurfaceState.ACCOUNT_BLOCKED
        input.mediaPermissionState == MediaPermissionState.None -> BackupSurfaceState.PERMISSION_REQUIRED
        else -> BackupSurfaceState.IDLE
    }
    return BackupSurfaceSnapshot(
        state = state,
        pendingCount = input.pendingCount,
        conditionNotice = input.conditionNotice,
        blockKind = input.accountBlock?.kind,
        activeFileName = input.activeFileName
    )
}
