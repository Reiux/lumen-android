package com.reiux.lumen.data.model

data class GoogleAccount(
    val email: String,
    val credentialString: String,
    val displayName: String? = null,
    val avatarPath: String? = null,
    val androidId: String = "",
    val masterToken: String = ""
) {
    override fun toString(): String =
        "GoogleAccount(email=$email, displayName=$displayName, hasCredential=${credentialString.isNotBlank()}, hasMasterToken=${masterToken.isNotBlank()})"
}

enum class AlbumTargetMode {
    NONE,
    AUTO_FOLDER_NAME,
    CUSTOM_NAME
}

enum class FolderMediaFilter {
    ALL,
    PHOTOS_ONLY,
    VIDEOS_ONLY
}

data class BackupFolder(
    val path: String,
    val displayName: String,
    val enabled: Boolean = true,
    val includeSubfolders: Boolean = false,
    val targetAlbumMode: AlbumTargetMode = AlbumTargetMode.NONE,
    val customAlbumName: String? = null,
    val customAlbumNickname: String? = null,
    val accountEmail: String? = null,
    val isMissingAlbum: Boolean = false,
    val deleteAfterBackup: Boolean = false,
    val mediaFilter: FolderMediaFilter = FolderMediaFilter.ALL,
    val maxFileSizeMb: Int = 0
)

@androidx.compose.runtime.Immutable
data class ActiveAlbumOverride(
    val albumTitle: String,
    val expiresAtEpochMs: Long,
    val accountEmail: String? = null
) {
    fun isActive(nowEpochMs: Long = System.currentTimeMillis()): Boolean =
        albumTitle.isNotBlank() && nowEpochMs < expiresAtEpochMs
}

@androidx.compose.runtime.Immutable
data class TripAlbumSheetState(
    val currentOverride: ActiveAlbumOverride?,
    val accountEmail: String?
)

data class BackupSettings(
    val autoBackupEnabled: Boolean = true,
    val wifiOnly: Boolean = true,
    val skipMeteredNetworks: Boolean = false,
    val chargingOnly: Boolean = false,
    val minBatteryPercent: Int = 0,
    val quietHoursEnabled: Boolean = false,
    val quietHoursStartMinute: Int = 23 * 60,
    val quietHoursEndMinute: Int = 6 * 60,
    val storageSaverQuality: Boolean = false,
    val useQuota: Boolean = false,
    val uploadThreads: Int = 2,
    val colorPreset: String = "Dynamic",
    val notificationsEnabled: Boolean = true,
    val saveLogsEnabled: Boolean = false,
    val developerModeUnlocked: Boolean = false,
    val hasCompletedOnboarding: Boolean = false,
    val hasAcknowledgedAccountRisk: Boolean = false,
    val unlockedPrismTheme: Boolean = false,
    val unlockedMatrixTheme: Boolean = false,
    val unlockedSpookyTheme: Boolean = false,
    val unlockedXmasTheme: Boolean = false,
    val unlockedNewYrTheme: Boolean = false,
    val forcedSeason: String = "NONE",
    val autoCheckUpdates: Boolean = true,
    val deleteAfterBackup: Boolean = false,
    val hardenedMode: Boolean = false,
    val enableBlurEffects: Boolean = true,
    val autoSyncAlbums: Boolean = true,
    val hasShownAccountSwipeNudge: Boolean = false,
    val activeAlbumOverride: ActiveAlbumOverride? = null,
    val folders: List<BackupFolder> = listOf(
        BackupFolder("/sdcard/DCIM/Camera", "Camera Roll", true),
        BackupFolder("/sdcard/Pictures/Screenshots", "Screenshots", false),
        BackupFolder("/sdcard/Pictures", "Pictures", false),
        BackupFolder("/sdcard/Download", "Downloads", false)
    )
)

enum class UploadStatus {
    QUEUED,
    HASHING,
    CHECKING,
    UPLOADING,
    COMMITTING,
    COMPLETED,
    FAILED,
    SKIPPED,
    STOPPED
}

data class UploadItem(
    val id: String,
    val filePath: String,
    val fileName: String,
    val fileSize: Long,
    val status: UploadStatus = UploadStatus.QUEUED,
    val bytesUploaded: Long = 0L,
    val error: String? = null,
    val mediaKey: String? = null,
    val targetAlbumMode: AlbumTargetMode = AlbumTargetMode.NONE,
    val customAlbumName: String? = null,
    val customAlbumNickname: String? = null,
    val accountEmail: String? = null,
    val originalFilePath: String? = null,
    // Upload policy captured at enqueue time so each item keeps its owning account's
    // settings even when its items are processed by a queue started for another account.
    val storageSaver: Boolean = false,
    val useQuota: Boolean = false,
    val allowDeleteAfterBackup: Boolean = false,
    val isManualTrigger: Boolean = false
)

enum class AuthFailureKind {
    NONE,
    TOKEN_EXPIRED,
    SIGN_IN_REQUIRED,
    ACCOUNT_RESTRICTED,
    RATE_LIMITED,
    TRANSIENT
}

data class AccountBlock(
    val kind: AuthFailureKind,
    val timestamp: Long = System.currentTimeMillis(),
    val accountEmail: String,
    val retryAfterTimestamp: Long? = null,
    val rawDetail: String? = null
)
