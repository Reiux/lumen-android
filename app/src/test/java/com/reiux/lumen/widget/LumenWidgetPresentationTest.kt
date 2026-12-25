package com.reiux.lumen.widget

import com.reiux.lumen.R
import com.reiux.lumen.data.model.BackupSurfaceSnapshot
import com.reiux.lumen.data.model.BackupSurfaceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LumenWidgetPresentationTest {

    private val strings: (Int) -> String = { resId ->
        when (resId) {
            R.string.qs_tile_scanning -> "Scanning folders…"
            R.string.qs_tile_syncing -> "Syncing…"
            R.string.backup_paused_title -> "Backup Paused"
            R.string.qs_tile_no_account -> "No account"
            R.string.qs_tile_blocked -> "Account needs attention"
            R.string.qs_tile_permission_needed -> "Media access needed"
            R.string.qs_tile_idle -> "Tap to sync"
            R.string.widget_status_no_folders -> "No folders selected"
            R.string.widget_status_failed -> "%1\$d upload(s) failed"
            else -> "str_$resId"
        }
    }

    @Test
    fun widgetPresentationMapsEverySurfaceStateAccurately() {
        val syncing = LumenBackupWidget.resolveWidgetPresentation(
            BackupSurfaceSnapshot(BackupSurfaceState.SYNCING, pendingCount = 12),
            isScanning = false,
            extra = WidgetStateExtra(completedCount = 4),
            getString = strings
        )
        assertEquals("Syncing… (12)", syncing.statusText)
        assertEquals(R.string.widget_action_pause, syncing.actionLabelRes)
        assertTrue(syncing.isActiveAccent)
        assertTrue(syncing.showProgressBar)
        assertEquals(0.25f, syncing.progressFraction!!, 0.01f)
        assertFalse(syncing.opensAppDirectly)

        val waiting = LumenBackupWidget.resolveWidgetPresentation(
            BackupSurfaceSnapshot(BackupSurfaceState.WAITING_CONDITION, pendingCount = 5, conditionNotice = "Waiting for unmetered Wi-Fi"),
            isScanning = false,
            getString = strings
        )
        assertEquals("Waiting for unmetered Wi-Fi", waiting.statusText)
        assertEquals(R.string.widget_action_pause, waiting.actionLabelRes)
        assertFalse(waiting.isActiveAccent)

        val paused = LumenBackupWidget.resolveWidgetPresentation(
            BackupSurfaceSnapshot(BackupSurfaceState.PAUSED, pendingCount = 3),
            isScanning = false,
            getString = strings
        )
        assertEquals(R.string.widget_action_resume, paused.actionLabelRes)

        val idleNoFolders = LumenBackupWidget.resolveWidgetPresentation(
            BackupSurfaceSnapshot(BackupSurfaceState.IDLE, pendingCount = 0),
            isScanning = false,
            extra = WidgetStateExtra(enabledFoldersCount = 0),
            getString = strings
        )
        assertEquals("No folders selected", idleNoFolders.statusText)
        assertEquals(R.string.widget_action_add_folders, idleNoFolders.actionLabelRes)
        assertTrue(idleNoFolders.opensAppDirectly)

        val idleWithFeedback = LumenBackupWidget.resolveWidgetPresentation(
            BackupSurfaceSnapshot(BackupSurfaceState.IDLE, pendingCount = 0),
            isScanning = false,
            extra = WidgetStateExtra(enabledFoldersCount = 2, transientFeedback = "All caught up"),
            getString = strings
        )
        assertEquals("All caught up", idleWithFeedback.statusText)
        assertEquals(R.string.widget_action_sync, idleWithFeedback.actionLabelRes)
        assertFalse(idleWithFeedback.opensAppDirectly)

        val scanning = LumenBackupWidget.resolveWidgetPresentation(
            BackupSurfaceSnapshot(BackupSurfaceState.IDLE, pendingCount = 0),
            isScanning = true,
            getString = strings
        )
        assertEquals("Scanning folders…", scanning.statusText)
        assertTrue(scanning.isActiveAccent)
        assertTrue(scanning.showProgressBar)
        assertTrue(scanning.opensAppDirectly)

        val blocked = LumenBackupWidget.resolveWidgetPresentation(
            BackupSurfaceSnapshot(BackupSurfaceState.ACCOUNT_BLOCKED, pendingCount = 0),
            isScanning = false,
            getString = strings
        )
        assertEquals(R.string.widget_action_open, blocked.actionLabelRes)
        assertEquals(WidgetTone.ATTENTION, blocked.tone)
        assertTrue(blocked.opensAppDirectly)

        val failed = LumenBackupWidget.resolveWidgetPresentation(
            BackupSurfaceSnapshot(BackupSurfaceState.IDLE, pendingCount = 0),
            isScanning = false,
            extra = WidgetStateExtra(failedCount = 3),
            getString = strings
        )
        assertEquals("3 upload(s) failed", failed.statusText)
        assertEquals(R.string.widget_action_retry, failed.actionLabelRes)
        assertEquals(WidgetTone.ATTENTION, failed.tone)
        assertFalse(failed.opensAppDirectly)
    }
}
