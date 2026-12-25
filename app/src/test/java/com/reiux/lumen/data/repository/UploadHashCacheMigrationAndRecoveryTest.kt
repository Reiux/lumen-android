package com.reiux.lumen.data.repository

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.reiux.lumen.data.model.AccountBlock
import com.reiux.lumen.data.model.AuthFailureKind
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.BackupSurfaceInput
import com.reiux.lumen.data.model.BackupSurfaceState
import com.reiux.lumen.data.model.FolderMediaFilter
import com.reiux.lumen.data.model.UploadStatus
import com.reiux.lumen.data.model.computeBackupSurfaceSnapshot
import com.reiux.lumen.util.MediaPermissionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadHashCacheMigrationAndRecoveryTest {

    private class FakeContext : ContextWrapper(null) {
        private val prefs = mutableMapOf<String, FakeSharedPreferences>()
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
            prefs.getOrPut(name ?: "default") { FakeSharedPreferences() }
        override fun getApplicationContext(): Context = this
    }

    @Test
    fun migrationStatementsAreForwardOnlyAndNeverDropFileHashes() {
        val stmts = UploadHashCache.migrationV1ToV2Statements()
        assertTrue(stmts.any { it.contains("ALTER TABLE file_hashes ADD COLUMN media_type") })
        assertTrue(stmts.any { it.contains("ALTER TABLE file_hashes ADD COLUMN source_kind") })
        assertTrue(stmts.any { it.contains("CREATE TABLE IF NOT EXISTS pending_upload_queue") })
        assertTrue(stmts.none { it.contains("DROP TABLE", ignoreCase = true) })
        assertEquals(2, UploadHashCache.DATABASE_VERSION)
    }

    @Test
    fun coldStartRecoveryResetsInFlightStatusesAndPreservesFailedOrStopped() {
        assertEquals(UploadStatus.QUEUED, UploadHashCache.recoverStatusOnColdStart(UploadStatus.HASHING))
        assertEquals(UploadStatus.QUEUED, UploadHashCache.recoverStatusOnColdStart(UploadStatus.CHECKING))
        assertEquals(UploadStatus.QUEUED, UploadHashCache.recoverStatusOnColdStart(UploadStatus.UPLOADING))
        assertEquals(UploadStatus.QUEUED, UploadHashCache.recoverStatusOnColdStart(UploadStatus.COMMITTING))
        assertEquals(UploadStatus.QUEUED, UploadHashCache.recoverStatusOnColdStart(UploadStatus.QUEUED))
        assertEquals(UploadStatus.FAILED, UploadHashCache.recoverStatusOnColdStart(UploadStatus.FAILED))
        assertEquals(UploadStatus.STOPPED, UploadHashCache.recoverStatusOnColdStart(UploadStatus.STOPPED))

        assertTrue(UploadHashCache.isPersistableQueueStatus(UploadStatus.QUEUED))
        assertTrue(UploadHashCache.isPersistableQueueStatus(UploadStatus.FAILED))
        assertFalse(UploadHashCache.isPersistableQueueStatus(UploadStatus.COMPLETED))
        assertFalse(UploadHashCache.isPersistableQueueStatus(UploadStatus.SKIPPED))
    }

    @Test
    fun settingsRepositoryRoundTripsPolicyAndFolderFilters() {
        val ctx = FakeContext()
        val prefs = ctx.getSharedPreferences("lumen_settings", Context.MODE_PRIVATE)
        val repo = SettingsRepository(ctx, prefs)

        repo.updateSkipMeteredNetworks(true)
        repo.updateMinBatteryPercent(25)
        repo.updateQuietHours(enabled = true, startMinute = 22 * 60 + 30, endMinute = 6 * 60 + 15)
        repo.saveFolders(
            listOf(
                BackupFolder(
                    path = "/sdcard/DCIM/Camera",
                    displayName = "Camera",
                    enabled = true,
                    accountEmail = "user@example.com",
                    mediaFilter = FolderMediaFilter.PHOTOS_ONLY,
                    maxFileSizeMb = 100
                )
            )
        )

        val reloaded = SettingsRepository(ctx, prefs).settings.value
        assertTrue(reloaded.skipMeteredNetworks)
        assertEquals(25, reloaded.minBatteryPercent)
        assertTrue(reloaded.quietHoursEnabled)
        assertEquals(22 * 60 + 30, reloaded.quietHoursStartMinute)
        assertEquals(6 * 60 + 15, reloaded.quietHoursEndMinute)
        assertEquals(FolderMediaFilter.PHOTOS_ONLY, reloaded.folders.first().mediaFilter)
        assertEquals(100, reloaded.folders.first().maxFileSizeMb)
    }

    @Test
    fun backupSurfaceSnapshotCoversAllQsTileAndWidgetStates() {
        assertEquals(
            BackupSurfaceState.NO_ACCOUNT,
            computeBackupSurfaceSnapshot(
                BackupSurfaceInput(false, MediaPermissionState.Full, null, false, false, null, 0)
            ).state
        )
        assertEquals(
            BackupSurfaceState.PERMISSION_REQUIRED,
            computeBackupSurfaceSnapshot(
                BackupSurfaceInput(true, MediaPermissionState.None, null, false, false, null, 0)
            ).state
        )
        assertEquals(
            BackupSurfaceState.ACCOUNT_BLOCKED,
            computeBackupSurfaceSnapshot(
                BackupSurfaceInput(
                    true,
                    MediaPermissionState.Full,
                    AccountBlock(AuthFailureKind.SIGN_IN_REQUIRED, accountEmail = "a@b.com"),
                    false,
                    false,
                    null,
                    0
                )
            ).state
        )
        assertEquals(
            BackupSurfaceState.PAUSED,
            computeBackupSurfaceSnapshot(
                BackupSurfaceInput(true, MediaPermissionState.Full, null, true, true, null, 4)
            ).state
        )
        assertEquals(
            BackupSurfaceState.WAITING_CONDITION,
            computeBackupSurfaceSnapshot(
                BackupSurfaceInput(true, MediaPermissionState.Full, null, true, false, "Waiting for unmetered Wi-Fi", 4)
            ).state
        )
        assertEquals(
            BackupSurfaceState.SYNCING,
            computeBackupSurfaceSnapshot(
                BackupSurfaceInput(true, MediaPermissionState.Full, null, true, false, null, 4)
            ).state
        )
        assertEquals(
            BackupSurfaceState.IDLE,
            computeBackupSurfaceSnapshot(
                BackupSurfaceInput(true, MediaPermissionState.Full, null, false, false, null, 0)
            ).state
        )
    }
}
