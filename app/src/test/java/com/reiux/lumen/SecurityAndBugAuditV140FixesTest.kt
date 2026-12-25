package com.reiux.lumen

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.net.TestUri
import android.net.Uri
import com.reiux.lumen.data.model.ActiveAlbumOverride
import com.reiux.lumen.data.model.AuthFailureKind
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.BackupSettings
import com.reiux.lumen.data.repository.AccountBlockController
import com.reiux.lumen.data.repository.AccountRepository
import com.reiux.lumen.data.repository.ConfigPortabilityManager
import com.reiux.lumen.data.repository.FakeSharedPreferences
import com.reiux.lumen.data.repository.ReclaimCandidate
import com.reiux.lumen.data.repository.ReclaimGuardInput
import com.reiux.lumen.data.repository.ReclaimRejectReason
import com.reiux.lumen.data.repository.ReclaimScanResult
import com.reiux.lumen.data.repository.SettingsRepository
import com.reiux.lumen.data.repository.SpaceReclamationManager
import com.reiux.lumen.data.repository.UpdateRepository
import com.reiux.lumen.ui.components.ApkSigningSnapshot
import com.reiux.lumen.ui.components.ApkUpgradeValidationInput
import com.reiux.lumen.ui.components.extractFromUrl
import com.reiux.lumen.ui.components.isAllowedGoogleSignInNavigationUri
import com.reiux.lumen.ui.components.validateApkUpgrade
import com.reiux.lumen.ui.screens.QualityHighlightTarget
import com.reiux.lumen.ui.screens.resolveQualityHighlightTarget
import com.reiux.lumen.util.MediaFileReader
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class SecurityAndBugAuditV140FixesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeContext : ContextWrapper(null) {
        private val prefs = mutableMapOf<String, FakeSharedPreferences>()
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
            prefs.getOrPut(name ?: "default") { FakeSharedPreferences() }
        override fun getApplicationContext(): Context = this
        override fun getSystemService(name: String): Any? = null
    }

    @Test
    fun configImportBlocksPrivateDirsAndroidDataOversizedFilesAndLockedThemes() {
        val ctx = FakeContext()
        val repo = SettingsRepository(ctx, ctx.getSharedPreferences("sec_import", Context.MODE_PRIVATE))
        repo.saveFolders(listOf(BackupFolder("/sdcard/DCIM/Camera", "Camera", enabled = true, accountEmail = "a@b.com")))

        // S3: Oversized stream rejected before OOM
        val tooBig = ByteArray(ConfigPortabilityManager.MAX_CONFIG_BYTES + 16) { 'a'.code.toByte() }
        var threw = false
        try {
            ConfigPortabilityManager.readBoundedUtf8Stream(ByteArrayInputStream(tooBig))
        } catch (_: IOException) {
            threw = true
        }
        assertTrue("Expected IOException for >1 MiB config stream", threw)

        // S1 + S2 + S6: Disallowed paths, malformed mediaKey, locked Prism theme, deleteAfterBackup opt-in
        val hostileJson = """
            {
              "schemaVersion": 1,
              "settings": {
                "colorPreset": "Prism",
                "deleteAfterBackup": true
              },
              "folders": [
                {"path": "/data/user/0/com.reiux.lumen/files/avatars", "displayName": "Avatars", "deleteAfterBackup": true},
                {"path": "/sdcard/Android/data/com.other.app/files", "displayName": "AppData", "deleteAfterBackup": true},
                {"path": "relative/path", "displayName": "Rel"},
                {"path": "/sdcard/Pictures/Trips", "displayName": "Trips", "accountEmail": "a@b.com", "deleteAfterBackup": true}
              ],
              "albums": [
                {"mediaKey": "AF1QipBad Key With Spaces!", "title": "Bad", "accountEmail": "a@b.com"},
                {"mediaKey": "AF1QipValidKey12345678", "title": "Good", "accountEmail": "a@b.com"}
              ]
            }
        """.trimIndent()

        val preview = ConfigPortabilityManager.parseImportPreview(
            rawJson = hostileJson,
            currentSettings = repo.settings.value,
            appPrivatePrefixes = setOf("/data/user/0/com.reiux.lumen")
        ).getOrThrow()

        assertEquals(1, preview.folders.size)
        assertEquals("/sdcard/Pictures/Trips", preview.folders.first().path)
        assertEquals(1, preview.albums.size)
        assertEquals("AF1QipValidKey12345678", preview.albums.first().mediaKey)
        assertNull("Locked Prism theme must be rejected", preview.settings.colorPreset)
        assertTrue(preview.requestsGlobalDeleteAfterBackup)
        assertEquals(1, preview.foldersRequestingDeleteAfterBackup)

        // Applying with default safe flags merges folders and keeps deleteAfterBackup OFF
        ConfigPortabilityManager.applyImportPreview(
            preview = preview,
            settingsRepository = repo,
            replaceExistingFolders = false,
            allowDeleteAfterBackup = false
        )
        assertFalse(repo.settings.value.deleteAfterBackup)
        assertEquals(2, repo.settings.value.folders.size)
        assertTrue(repo.settings.value.folders.none { it.deleteAfterBackup })

        // S2: Empty folders array must never wipe existing folders
        val emptyFoldersJson = """{"schemaVersion": 1, "folders": []}"""
        ConfigPortabilityManager.importConfigJson(emptyFoldersJson, repo, replaceExistingFolders = true).getOrThrow()
        assertEquals(2, repo.settings.value.folders.size)
    }

    @Test
    fun spaceReclamationBlocksDisallowedPathsAndSubtractsTrashedBatchesAccurately() {
        val root = tempFolder.newFolder("reclaim_test")
        val androidData = File(root, "Android/data/pkg/files").apply { mkdirs() }
        val forbidden = File(androidData, "secret.jpg").apply { writeBytes(ByteArray(64)) }

        assertEquals(
            ReclaimRejectReason.DISALLOWED_PATH,
            SpaceReclamationManager.evaluateSafetyGuard(
                ReclaimGuardInput(forbidden, "a@b.com", "", emptySet(), emptyList())
            )
        )

        val scan = ReclaimScanResult(
            candidates = listOf(
                ReclaimCandidate("/sdcard/DCIM/1.jpg", "1.jpg", "Camera", 1000L, null),
                ReclaimCandidate("/sdcard/DCIM/2.jpg", "2.jpg", "Camera", 2000L, null)
            ),
            totalBytes = 3000L
        )
        val after = scan.withoutTrashedPaths(setOf("/sdcard/DCIM/1.jpg"))
        assertEquals(1, after.candidates.size)
        assertEquals(2000L, after.totalBytes)
    }

    @Test
    fun accountRemovalClearsTripAlbumAndAccountBlockClearsOnSwitch() {
        val ctx = FakeContext()
        val repo = SettingsRepository(ctx, ctx.getSharedPreferences("acct_cleanup", Context.MODE_PRIVATE))
        repo.setActiveAlbumOverride(ActiveAlbumOverride("Holidays 2026", System.currentTimeMillis() + 86_400_000L, "alice@gmail.com"))
        assertNotNull(repo.settings.value.activeAlbumOverride)

        repo.removeAccountData("alice@gmail.com")
        assertNull(repo.settings.value.activeAlbumOverride)

        // B8: Switching from blocked account A to unblocked account B clears _accountBlock
        val blockController = AccountBlockController(ctx, repo)
        blockController.recordBlockAndNotify("alice@gmail.com", AuthFailureKind.SIGN_IN_REQUIRED)
        assertNotNull(blockController.accountBlock.value)
        assertNull(blockController.getAccountBlock("bob@gmail.com"))
        assertNull(blockController.accountBlock.value)

        // B8: Dismissed Year in Lumen year persists
        assertEquals(0, repo.getDismissedYearInLumenYear())
        repo.setDismissedYearInLumenYear(2026)
        assertEquals(2026, repo.getDismissedYearInLumenYear())

        // Orphaned folder auto-rebind: folders left on removed/mock accounts rebind to active account without duplicating
        repo.saveFolders(
            listOf(
                BackupFolder("/sdcard/DCIM/Camera", "Camera Roll", enabled = true, accountEmail = "alex.rivera@gmail.com"),
                BackupFolder("/sdcard/Pictures/Screenshots", "Screenshots", enabled = true, accountEmail = "amia@gmail.com")
            )
        )
        val rebound = repo.rebindOrphanedFolders(setOf("amia@gmail.com"), "amia@gmail.com")
        assertEquals(1, rebound)
        val camera = repo.getFoldersForAccount("amia@gmail.com").first { it.displayName == "Camera Roll" }
        assertTrue(camera.enabled)
        assertEquals("amia@gmail.com", camera.accountEmail)
    }

    @Test
    fun legacySecurityFixesEnforceCredentialSanitizationPickerRegexTagRegexAndTopLevelUrlToken() {
        // Legacy #4: AccountRepository strips CR/LF/NUL from Email/Token/androidId
        val ctx = FakeContext()
        val accountRepo = AccountRepository(ctx, sharedPreferencesOverride = ctx.getSharedPreferences("acc", Context.MODE_PRIVATE))
        val imported = accountRepo.importCredentialString(
            "Email=alice@gmail.com%0D%0A&Token=aas_et/tok%0A123&androidId=deadbeef%0D%0AX-Evil:1"
        ).getOrThrow()
        assertFalse(imported.email.contains('\r') || imported.email.contains('\n'))
        assertFalse(imported.masterToken.contains('\n'))
        assertFalse(imported.androidId.contains('\r') || imported.androidId.contains('\n'))

        // Legacy #5: Anchored local Photo Picker regex rejects cloudpicker spoofing
        assertTrue(MediaFileReader.isLocalPhotoPickerPath("/picker/0/com.android.providers.media.local/media/1000012345"))
        assertTrue(MediaFileReader.isLocalPhotoPickerPath("/picker_get_content/0/com.android.providers.media.photopicker/media/42"))
        assertFalse(MediaFileReader.isLocalPhotoPickerPath("/picker/0/com.google.android.apps.photos.cloudpicker/media/123?x=com.android.providers.media.local"))

        // Legacy #3: extractFromUrl ignores nested oauth_token inside continue= query parameter
        val nested = "https://accounts.google.com/ServiceLogin?continue=https://evil.example/?oauth_token=ATTACKER_TOK"
        assertNull(extractFromUrl(nested))
        val direct = "https://accounts.google.com/EmbeddedSetup?foo=1&oauth_token=REAL_TOKEN_123#done"
        assertEquals("REAL_TOKEN_123", extractFromUrl(direct))

        // Legacy #1: extractTagFromReleaseRedirect rejects encoded slashes / query / bad chars
        val base = "https://github.com/Reiux/lumen-android/releases/latest".toHttpUrl()
        assertEquals("v1.4.0", UpdateRepository.extractTagFromReleaseRedirect(base, "/Reiux/lumen-android/releases/tag/v1.4.0"))
        assertNull(UpdateRepository.extractTagFromReleaseRedirect(base, "/Reiux/lumen-android/releases/tag/v1.4.0%2Fevil"))
    }

    @Test
    fun legacyL1_updateRepositoryFailsClosedWithoutVerifiedSha256() {
        val assetName = if (BuildConfig.DEBUG) "lumen-test-debug.apk" else "lumen-release.apk"
        val noDigestJson = """
            {
              "tag_name": "v99.1.0",
              "body": "Release notes with no checksum",
              "assets": [
                {
                  "name": "$assetName",
                  "browser_download_url": "https://github.com/Reiux/lumen-android/releases/download/v99.1.0/$assetName"
                }
              ]
            }
        """.trimIndent()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(noDigestJson.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val repo = UpdateRepository(client)
        val info = runBlocking { repo.checkForUpdates("1.0.0") }
        assertNotNull(info)
        assertFalse("Release without SHA-256 digest must not advertise an update", info!!.isUpdateAvailable)

        val dest = File(tempFolder.newFolder("upd_fail_closed"), "lumen.apk")
        var blocked = false
        try {
            runBlocking {
                repo.downloadUpdate(
                    "https://github.com/Reiux/lumen-android/releases/download/v99.1.0/$assetName",
                    dest
                ).collect()
            }
        } catch (_: SecurityException) {
            blocked = true
        }
        assertTrue("downloadUpdate must fail closed when expected SHA-256 is missing", blocked)
        assertFalse(dest.exists())
    }

    @Test
    fun legacyL3b_googleSignInNavigationRestrictsHostsPortUserInfoAndBackslash() {
        fun navUri(raw: String, scheme: String?, host: String?, port: Int = -1, userInfo: String? = null): Uri =
            TestUri(raw, scheme, host, "/", portValue = port, userInfoValue = userInfo)

        assertTrue(isAllowedGoogleSignInNavigationUri(navUri("https://accounts.google.com/EmbeddedSetup", "https", "accounts.google.com")))
        assertTrue(isAllowedGoogleSignInNavigationUri(navUri("https://myaccount.google.com/security", "https", "myaccount.google.com", 443)))
        assertTrue(isAllowedGoogleSignInNavigationUri(navUri("https://accounts.google.co.uk/ServiceLogin", "https", "accounts.google.co.uk")))

        assertFalse(isAllowedGoogleSignInNavigationUri(navUri("https://sites.google.com/view/phish", "https", "sites.google.com")))
        assertFalse(isAllowedGoogleSignInNavigationUri(navUri("https://script.google.com/macros/s/evil", "https", "script.google.com")))
        assertFalse(isAllowedGoogleSignInNavigationUri(navUri("http://accounts.google.com/EmbeddedSetup", "http", "accounts.google.com")))
        assertFalse(isAllowedGoogleSignInNavigationUri(navUri("https://accounts.google.com:8443/EmbeddedSetup", "https", "accounts.google.com", 8443)))
        assertFalse(isAllowedGoogleSignInNavigationUri(navUri("https://user:pass@accounts.google.com/", "https", "accounts.google.com", -1, "user:pass")))
        assertFalse(isAllowedGoogleSignInNavigationUri(navUri("https://accounts.google.com\\@evil.com", "https", "accounts.google.com")))
    }

    @Test
    fun legacyL5b_mediaFileReaderParameterizesLikeGuardsPrivateFilesAndReservesConcurrentStagingBudget() {
        // 1. Parameterized MediaStore LIKE selection (no SQL interpolation)
        val (selSub, argsSub) = MediaFileReader.buildMediaStoreFolderSelection(
            folderPath = "/sdcard/DCIM/O'Connor_100%",
            includeSubfolders = true,
            pendingFilter = ""
        )
        assertTrue(selSub.contains("LIKE ? ESCAPE '\\'"))
        assertFalse(selSub.contains("O'Connor"))
        assertEquals(1, argsSub.size)
        assertEquals("/sdcard/DCIM/O'Connor\\_100\\%/%", argsSub[0])

        val (selFlat, argsFlat) = MediaFileReader.buildMediaStoreFolderSelection(
            folderPath = "/sdcard/DCIM/Camera",
            includeSubfolders = false,
            pendingFilter = ""
        )
        assertEquals(2, argsFlat.size)
        assertTrue(selFlat.contains("NOT LIKE ? ESCAPE '\\'"))
        assertEquals("/sdcard/DCIM/Camera/%/%", argsFlat[1])

        // 2. Direct file read guards allow staging & external files, block private dirs and symlinks
        val appRoot = tempFolder.newFolder("app_sandbox")
        val filesDir = File(appRoot, "files").apply { mkdirs() }
        val cacheDir = File(appRoot, "cache").apply { mkdirs() }
        val stagingFile = File(File(cacheDir, "staging/stg_1").apply { mkdirs() }, "ok.jpg").apply { writeBytes(ByteArray(16)) }
        val privateAvatar = File(filesDir, "avatar.jpg").apply { writeBytes(ByteArray(16)) }
        val privateLog = File(File(cacheDir, "logs").apply { mkdirs() }, "lumen.log").apply { writeBytes(ByteArray(16)) }
        val externalDir = tempFolder.newFolder("external_dcim")
        val externalPhoto = File(externalDir, "IMG_1.jpg").apply { writeBytes(ByteArray(16)) }
        val symlinkToPrivate = File(externalDir, "link.jpg")
        Files.createSymbolicLink(symlinkToPrivate.toPath(), privateAvatar.toPath())

        val ctx = object : ContextWrapper(null) {
            override fun getFilesDir(): File = filesDir
            override fun getCacheDir(): File = cacheDir
        }
        assertTrue(MediaFileReader.isAllowedDirectReadableFile(ctx, stagingFile))
        assertTrue(MediaFileReader.isAllowedDirectReadableFile(ctx, externalPhoto))
        assertFalse(MediaFileReader.isAllowedDirectReadableFile(ctx, privateAvatar))
        assertFalse(MediaFileReader.isAllowedDirectReadableFile(ctx, privateLog))
        assertFalse(MediaFileReader.isAllowedDirectReadableFile(ctx, symlinkToPrivate))

        // 3. Concurrent staging budget reservation prevents two streams from exceeding maxTotalStagingBytes
        val stagingRoot = tempFolder.newFolder("concurrent_staging")
        val enteredCopy = CountDownLatch(1)
        val allowFinish = CountDownLatch(1)
        val blockingStream = object : InputStream() {
            private var emitted = 0
            override fun read(): Int {
                if (emitted == 0) {
                    enteredCopy.countDown()
                    allowFinish.await(5, TimeUnit.SECONDS)
                }
                return if (emitted++ < 400) 0x55 else -1
            }
        }
        val firstResult = AtomicReference<File?>()
        val t1 = Thread {
            firstResult.set(
                MediaFileReader.stageBoundedStreamToDir(
                    uniqueStagingDir = File(stagingRoot, "stg_t1"),
                    fileName = "first.jpg",
                    occurrenceIndex = 0,
                    input = blockingStream,
                    stagingRoot = stagingRoot,
                    maxFileBytes = 400L,
                    maxTotalStagingBytes = 600L,
                    minFreeReserveBytes = 0L
                )
            )
        }
        t1.start()
        assertTrue("First staging stream should start copying", enteredCopy.await(5, TimeUnit.SECONDS))

        // While t1 holds a 400-byte reservation in a 600-byte total cap, a 300-byte second stream must fail
        val secondResult = MediaFileReader.stageBoundedStreamToDir(
            uniqueStagingDir = File(stagingRoot, "stg_t2"),
            fileName = "second.jpg",
            occurrenceIndex = 0,
            input = ByteArrayInputStream(ByteArray(300) { 0x33 }),
            stagingRoot = stagingRoot,
            maxFileBytes = 400L,
            maxTotalStagingBytes = 600L,
            minFreeReserveBytes = 0L
        )
        allowFinish.countDown()
        t1.join(5_000L)

        assertNotNull(firstResult.get())
        assertNull("Second concurrent stream exceeding remaining reserved budget must be rejected", secondResult)
    }

    @Test
    fun legacyL6_validateApkUpgradeEnforcesExactPackageNoDowngradeAndStrictSigning() {
        val certA = "a".repeat(64)
        val certB = "b".repeat(64)
        val singleA = ApkSigningSnapshot(setOf(certA), setOf(certA), hasMultipleSigners = false)
        val singleB = ApkSigningSnapshot(setOf(certB), setOf(certB), hasMultipleSigners = false)
        val rotatedAB = ApkSigningSnapshot(setOf(certB), setOf(certA, certB), hasMultipleSigners = false)
        val multiAB = ApkSigningSnapshot(setOf(certA, certB), setOf(certA, certB), hasMultipleSigners = true)
        val multiAOnly = ApkSigningSnapshot(setOf(certA), setOf(certA), hasMultipleSigners = true)

        // Exact package + monotonic version + matching single signer -> allowed
        assertNull(
            validateApkUpgrade(
                ApkUpgradeValidationInput("com.reiux.lumen", "com.reiux.lumen", 20L, 19L, singleA, singleA)
            )
        )
        // Valid v3 key rotation (archive history includes installed current signer) -> allowed
        assertNull(
            validateApkUpgrade(
                ApkUpgradeValidationInput("com.reiux.lumen", "com.reiux.lumen", 20L, 19L, rotatedAB, singleA)
            )
        )
        // Package variant mismatch (.dev vs release) -> rejected
        assertNotNull(
            validateApkUpgrade(
                ApkUpgradeValidationInput("com.reiux.lumen", "com.reiux.lumen.dev", 20L, 19L, singleA, singleA)
            )
        )
        // Downgrade -> rejected
        assertNotNull(
            validateApkUpgrade(
                ApkUpgradeValidationInput("com.reiux.lumen", "com.reiux.lumen", 18L, 19L, singleA, singleA)
            )
        )
        // Multi-signer partial overlap -> rejected (must match exact signer set)
        assertNotNull(
            validateApkUpgrade(
                ApkUpgradeValidationInput("com.reiux.lumen", "com.reiux.lumen", 20L, 19L, multiAB, multiAOnly)
            )
        )
        // Different single signer without rotation lineage -> rejected
        assertNotNull(
            validateApkUpgrade(
                ApkUpgradeValidationInput("com.reiux.lumen", "com.reiux.lumen", 20L, 19L, singleB, singleA)
            )
        )
    }

    @Test
    fun qualitySpecTagTargetMapsOriginalStorageSaverAndQuotaModes() {
        assertEquals(QualityHighlightTarget.BOTH, resolveQualityHighlightTarget(storageSaverQuality = false, useQuota = false))
        assertEquals(QualityHighlightTarget.STORAGE_SAVER, resolveQualityHighlightTarget(storageSaverQuality = true, useQuota = false))
        assertEquals(QualityHighlightTarget.USE_QUOTA, resolveQualityHighlightTarget(storageSaverQuality = false, useQuota = true))
        assertEquals(QualityHighlightTarget.USE_QUOTA, resolveQualityHighlightTarget(storageSaverQuality = true, useQuota = true))
    }

    @Test
    fun prismUnlockRequires5000BackupsAndStaysOptIn() {
        val ctx = FakeContext()
        val repo = SettingsRepository(ctx, ctx.getSharedPreferences("prism_prestige", Context.MODE_PRIVATE))
        assertFalse(repo.settings.value.unlockedPrismTheme)
        assertEquals(5_000L, SettingsRepository.PRISM_OVERDRIVE_MIN_BACKUPS)

        val (after999, m999) = repo.recordRealUploads(999)
        assertEquals(999L, after999)
        assertEquals(100, m999)
        assertFalse("Prism must not auto-unlock before 1,000 uploads", repo.settings.value.unlockedPrismTheme)

        val (after1000, m1000) = repo.recordRealUploads(1)
        assertEquals(1000L, after1000)
        assertEquals(1000, m1000)
        assertFalse("Prism must not auto-unlock at 1,000 uploads", repo.settings.value.unlockedPrismTheme)

        val (after5000, _) = repo.recordRealUploads(4000)
        assertEquals(5000L, after5000)
        assertEquals(5000L, repo.getLifetimeUploads())
        assertFalse("Prism must stay opt-in even after 5,000 uploads", repo.settings.value.unlockedPrismTheme)

        repo.unlockPrismTheme()
        assertTrue("Explicit opt-in unlock must persist Prism", repo.settings.value.unlockedPrismTheme)

        val repo2 = SettingsRepository(ctx, ctx.getSharedPreferences("dev_all_themes", Context.MODE_PRIVATE))
        repo2.unlockAllThemes()
        assertTrue(repo2.settings.value.unlockedPrismTheme)
        assertTrue(repo2.settings.value.unlockedMatrixTheme)
        assertTrue(repo2.settings.value.unlockedSpookyTheme)
        assertTrue(repo2.settings.value.unlockedXmasTheme)
        assertTrue(repo2.settings.value.unlockedNewYrTheme)
    }
}
