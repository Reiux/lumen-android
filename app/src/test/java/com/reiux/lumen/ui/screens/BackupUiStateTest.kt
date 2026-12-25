package com.reiux.lumen.ui.screens

import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.model.UploadItem
import com.reiux.lumen.data.model.UploadStatus
import com.reiux.lumen.data.network.GoogleAlbum
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupUiStateTest {

    private fun item(id: String, status: UploadStatus, email: String? = null) = UploadItem(
        id = id,
        filePath = "/sdcard/DCIM/$id.jpg",
        fileName = "$id.jpg",
        fileSize = 1024L,
        status = status,
        accountEmail = email
    )

    @Test
    fun derivedFlagsReflectOfflineMissingAlbumAndMockPunGating() {
        val account = GoogleAccount("user@example.com", "cred", "User")
        val missing = GoogleAlbum(mediaKey = "AF1QipMissing", title = "Trips", accountEmail = account.email, isMissing = true)

        val liveState = BackupUiState(
            selectedAccount = account,
            remoteAlbums = listOf(missing),
            isOnline = true,
            simulateOffline = false,
            isMockMode = false,
            externalForcedPunTitle = "ShouldBeIgnoredWhenNotMock",
            queue = listOf(item("1", UploadStatus.STOPPED))
        )
        assertFalse(liveState.actualIsOffline)
        assertTrue(liveState.heroButtonsEnabled)
        assertTrue(liveState.hasMissingAlbum)
        assertEquals(missing, liveState.missingAlbum)
        assertNull(liveState.effectiveForcedPunTitle)
        assertFalse(liveState.showMockCompletionCelebration)

        val offlineMock = liveState.copy(
            simulateOffline = true,
            isMockMode = true
        )
        assertTrue(offlineMock.actualIsOffline)
        assertFalse(offlineMock.heroButtonsEnabled)
        assertEquals("ShouldBeIgnoredWhenNotMock", offlineMock.effectiveForcedPunTitle)
        assertTrue(offlineMock.showMockCompletionCelebration)
    }

    @Test
    fun filterBackupQueuePartitionsStatusesCorrectly() {
        val queue = listOf(
            item("q", UploadStatus.QUEUED),
            item("h", UploadStatus.HASHING),
            item("c", UploadStatus.CHECKING),
            item("u", UploadStatus.UPLOADING),
            item("m", UploadStatus.COMMITTING),
            item("ok", UploadStatus.COMPLETED),
            item("sk", UploadStatus.SKIPPED),
            item("fl", UploadStatus.FAILED),
            item("st", UploadStatus.STOPPED),
        )

        assertEquals(listOf("h", "c", "u", "m"), filterBackupQueue(queue, "uploading").map { it.id })
        assertEquals(listOf("fl", "st"), filterBackupQueue(queue, "failed").map { it.id })
        assertEquals(listOf("ok", "sk"), filterBackupQueue(queue, "done").map { it.id })
        assertEquals(queue.size, filterBackupQueue(queue, null).size)
    }

    @Test
    fun resolveUploadAccountBadgePrefersDisplayNameAndFallsBackToLocalPart() {
        val accounts = listOf(
            GoogleAccount("Alice@Example.com", "c1", "Alice M"),
            GoogleAccount("bob@example.com", "c2", "null"),
            GoogleAccount("carol@example.com", "c3", "")
        ).associateBy { it.email.lowercase() }

        assertNull(resolveUploadAccountBadge("alice@example.com", accounts, showAccountBadge = false))
        assertNull(resolveUploadAccountBadge(null, accounts, showAccountBadge = true))
        assertEquals("Alice M", resolveUploadAccountBadge("alice@example.com", accounts, showAccountBadge = true))
        assertEquals("bob", resolveUploadAccountBadge("bob@example.com", accounts, showAccountBadge = true))
        assertEquals("carol", resolveUploadAccountBadge("carol@example.com", accounts, showAccountBadge = true))
        assertEquals("unknown", resolveUploadAccountBadge("unknown@example.com", accounts, showAccountBadge = true))
    }
}
