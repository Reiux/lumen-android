package com.reiux.lumen.data.repository

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.reiux.lumen.data.model.AlbumTargetMode
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.BackupSettings
import com.reiux.lumen.data.model.FolderMediaFilter
import com.reiux.lumen.data.network.GoogleAlbum
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class SpaceReclamationAndConfigTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeContext : ContextWrapper(null) {
        private val prefs = mutableMapOf<String, FakeSharedPreferences>()
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
            prefs.getOrPut(name ?: "default") { FakeSharedPreferences() }
        override fun getApplicationContext(): Context = this
    }

    @Test
    fun reclaimSafetyGuardBlocksSymlinksStagingActiveQueueAndCrossAccountFolders() {
        val root = tempFolder.newFolder("storage")
        val cameraDir = File(root, "DCIM/Camera").apply { mkdirs() }
        val stagingDir = File(root, "cache/staging").apply { mkdirs() }

        val validPhoto = File(cameraDir, "IMG_1.jpg").apply { writeBytes(ByteArray(128)) }
        val stagedCopy = File(stagingDir, "IMG_2.jpg").apply { writeBytes(ByteArray(128)) }
        val symlink = File(cameraDir, "LINK.jpg")
        Files.createSymbolicLink(symlink.toPath(), validPhoto.toPath())

        val stagingPrefix = PostBackupCleaner.canonicalize(stagingDir) + "/"

        assertNull(
            SpaceReclamationManager.evaluateSafetyGuard(
                ReclaimGuardInput(validPhoto, "a@example.com", stagingPrefix, emptySet(), emptyList())
            )
        )
        assertEquals(
            ReclaimRejectReason.INVALID_OR_SYMLINK,
            SpaceReclamationManager.evaluateSafetyGuard(
                ReclaimGuardInput(symlink, "a@example.com", stagingPrefix, emptySet(), emptyList())
            )
        )
        assertEquals(
            ReclaimRejectReason.STAGING_PATH,
            SpaceReclamationManager.evaluateSafetyGuard(
                ReclaimGuardInput(stagedCopy, "a@example.com", stagingPrefix, emptySet(), emptyList())
            )
        )
        assertEquals(
            ReclaimRejectReason.ACTIVE_IN_QUEUE,
            SpaceReclamationManager.evaluateSafetyGuard(
                ReclaimGuardInput(
                    validPhoto,
                    "a@example.com",
                    stagingPrefix,
                    setOf(PostBackupCleaner.canonicalize(validPhoto)),
                    emptyList()
                )
            )
        )
        assertEquals(
            ReclaimRejectReason.SHARED_WITH_OTHER_ACCOUNT,
            SpaceReclamationManager.evaluateSafetyGuard(
                ReclaimGuardInput(
                    validPhoto,
                    "a@example.com",
                    stagingPrefix,
                    emptySet(),
                    listOf(BackupFolder(cameraDir.absolutePath, "Camera", enabled = true, accountEmail = "b@example.com"))
                )
            )
        )
    }

    @Test
    fun configExportNeverLeaksCredentialsAndRoundTripsCleanly() {
        val settings = BackupSettings(
            autoBackupEnabled = true,
            wifiOnly = true,
            skipMeteredNetworks = true,
            chargingOnly = false,
            minBatteryPercent = 20,
            quietHoursEnabled = true,
            quietHoursStartMinute = 23 * 60 + 15,
            quietHoursEndMinute = 6 * 60 + 45,
            uploadThreads = 4,
            colorPreset = "Ocean Blue",
            folders = listOf(
                BackupFolder(
                    path = "/sdcard/DCIM/Camera",
                    displayName = "Camera",
                    enabled = true,
                    targetAlbumMode = AlbumTargetMode.CUSTOM_NAME,
                    customAlbumName = "AF1QipHoliday2026",
                    customAlbumNickname = "Holiday 2026",
                    accountEmail = "alice@example.com",
                    mediaFilter = FolderMediaFilter.PHOTOS_ONLY,
                    maxFileSizeMb = 100
                )
            )
        )
        val albums = listOf(
            GoogleAlbum("AF1QipHoliday2026", "Holiday 2026", "alice@example.com")
        )

        val json = ConfigPortabilityManager.exportConfigJson(settings, albums, exportedAtEpochMs = 1735000000000L)

        // Strict redaction assertion: no credential keys ever appear in exported config
        val forbiddenKeys = listOf("masterToken", "credentialString", "oauth_token", "internal_launch_token", "androidId", "password")
        for (key in forbiddenKeys) {
            assertFalse("Exported config must never contain '$key'", json.contains(key, ignoreCase = true))
        }

        val ctx = FakeContext()
        val repo = SettingsRepository(ctx, ctx.getSharedPreferences("import_test", Context.MODE_PRIVATE))
        val importResult = ConfigPortabilityManager.importConfigJson(json, repo)
        assertTrue(importResult.isSuccess)
        val summary = importResult.getOrThrow()
        assertEquals(1, summary.foldersImported)
        assertEquals(1, summary.albumsImported)

        val restored = repo.settings.value
        assertTrue(restored.skipMeteredNetworks)
        assertEquals(20, restored.minBatteryPercent)
        assertTrue(restored.quietHoursEnabled)
        assertEquals(23 * 60 + 15, restored.quietHoursStartMinute)
        assertEquals(6 * 60 + 45, restored.quietHoursEndMinute)
        assertEquals(4, restored.uploadThreads)
        assertEquals("Ocean Blue", restored.colorPreset)
        val importedCamera = restored.folders.first { it.accountEmail == "alice@example.com" }
        assertEquals(FolderMediaFilter.PHOTOS_ONLY, importedCamera.mediaFilter)
        assertEquals(100, importedCamera.maxFileSizeMb)
        assertEquals("AF1QipHoliday2026", repo.getAlbumMediaKey("alice@example.com", "Holiday 2026"))
    }

    @Test
    fun configImportRejectsUnsupportedSchemaAndPathTraversal() {
        val ctx = FakeContext()
        val repo = SettingsRepository(ctx, ctx.getSharedPreferences("bad_import", Context.MODE_PRIVATE))

        val futureSchema = """{"schemaVersion": 99, "settings": {}}"""
        assertTrue(ConfigPortabilityManager.importConfigJson(futureSchema, repo).isFailure)

        val traversal = """
            {
              "schemaVersion": 1,
              "folders": [
                {"path": "/sdcard/../etc/passwd", "displayName": "Bad"},
                {"path": "/sdcard/DCIM/Camera", "displayName": "Camera", "accountEmail": "a@b.com"},
                {"path": "/sdcard/DCIM/Camera", "displayName": "Duplicate", "accountEmail": "a@b.com"}
              ]
            }
        """.trimIndent()
        val result = ConfigPortabilityManager.importConfigJson(traversal, repo).getOrThrow()
        assertEquals(1, result.foldersImported)
        assertEquals(1, result.warnings.size)
    }
}
