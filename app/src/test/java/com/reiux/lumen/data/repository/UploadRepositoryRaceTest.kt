package com.reiux.lumen.data.repository

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.reiux.lumen.data.model.AlbumTargetMode
import com.reiux.lumen.data.model.AuthFailureKind
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.network.GoogleAuthClient
import com.reiux.lumen.data.network.GooglePhotosClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class UploadRepositoryRaceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class TestContext(private val cacheRoot: File) : ContextWrapper(null) {
        private val prefsMap = mutableMapOf<String, FakeSharedPreferences>()
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            return prefsMap.getOrPut(name ?: "default") { FakeSharedPreferences() }
        }
        override fun getCacheDir(): File = cacheRoot
        override fun getFilesDir(): File = cacheRoot
        override fun getApplicationContext(): Context = this
    }

    private fun buildResponse(
        request: okhttp3.Request,
        code: Int,
        body: String,
        contentType: String = "text/plain"
    ): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Mock")
            .body(body.toResponseBody(contentType.toMediaType()))
            .build()
    }

    private fun jvmSha1(file: File): com.reiux.lumen.util.Sha1Result {
        val digest = java.security.MessageDigest.getInstance("SHA-1").digest(file.readBytes())
        val b64 = java.util.Base64.getEncoder().encodeToString(digest)
        return com.reiux.lumen.util.Sha1Result(digest, b64)
    }

    private fun createAccountRepo(ctx: Context, account: GoogleAccount): AccountRepository {
        val prefs = ctx.getSharedPreferences("lumen_accounts", Context.MODE_PRIVATE)
        val json = org.json.JSONArray().put(
            org.json.JSONObject().apply {
                put("email", account.email)
                put("credentialString", account.credentialString)
                put("displayName", account.displayName)
                put("androidId", account.androidId)
                put("masterToken", account.masterToken)
            }
        ).toString()
        prefs.edit().putString("accounts", json).putString("selected_account", account.email).commit()
        return AccountRepository(context = ctx, sharedPreferencesOverride = prefs)
    }

    @Test
    fun remoteDedupTokenExpiredRetry_signInRequired_triggersAccountBlock_inUploadQueue() {
        val cacheRoot = tempFolder.newFolder("cache_exp1_upload")
        val mediaDir = tempFolder.newFolder("media_exp1_upload")
        val file1 = File(mediaDir, "photo1.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val file2 = File(mediaDir, "photo2.jpg").apply { writeBytes(byteArrayOf(5, 6, 7, 8)) }

        val ctx = TestContext(cacheRoot)
        val settingsRepo = SettingsRepository(
            context = ctx,
            sharedPreferencesOverride = ctx.getSharedPreferences("lumen_settings", Context.MODE_PRIVATE)
        )
        settingsRepo.updateWifiOnly(false)
        settingsRepo.updateChargingOnly(false)
        settingsRepo.updateUploadThreads(1)
        val account = GoogleAccount("user@example.com", "Token=dummy&androidId=1234", "User")
        val accountRepo = createAccountRepo(ctx, account)

        val authCalls = AtomicInteger(0)
        val authHttp = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val callNum = authCalls.incrementAndGet()
                val now = System.currentTimeMillis() / 1000
                if (callNum == 1) {
                    buildResponse(chain.request(), 200, "Auth=token_1\nExpiry=${now + 3600}\n")
                } else {
                    buildResponse(chain.request(), 403, "Error=BadAuthentication\n")
                }
            }
            .build()

        val photosHttp = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                // Simulate TOKEN_EXPIRED on remote dedup lookup
                buildResponse(chain.request(), 401, "Unauthorized")
            }
            .build()

        val uploadRepo = UploadRepository(
            context = ctx,
            settingsRepository = settingsRepo,
            accountRepository = accountRepo,
            authClient = GoogleAuthClient(authHttp),
            photosClient = GooglePhotosClient(photosHttp),
            isInternetAvailable = { true },
            calculateSha1 = ::jvmSha1
        )

        uploadRepo.enqueueFiles(listOf(file1, file2), account, storageSaver = false)
        uploadRepo.startQueue(account, storageSaver = false)

        val deadline = System.currentTimeMillis() + 10_000L
        while (uploadRepo.isUploading.value && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
        }

        val block = uploadRepo.getAccountBlock("user@example.com")
        val qState = uploadRepo.queue.value.joinToString { "${it.status}:${it.error}" }
        assertNotNull("Expected account block (authCalls=${authCalls.get()}, queue=[$qState])", block)
        assertEquals(AuthFailureKind.SIGN_IN_REQUIRED, block?.kind)
        assertEquals("Should not re-attempt auth for 2nd queued item after account is blocked", 2, authCalls.get())
    }

    @Test
    fun remoteDedupTokenExpiredRetry_rateLimited_triggersAccountBlock_inAlbumSync() {
        val cacheRoot = tempFolder.newFolder("cache_exp1_sync")
        val mediaDir = tempFolder.newFolder("media_exp1_sync")
        File(mediaDir, "photo1.jpg").apply { writeBytes(byteArrayOf(11, 12, 13, 14)) }

        val ctx = TestContext(cacheRoot)
        val settingsRepo = SettingsRepository(
            context = ctx,
            sharedPreferencesOverride = ctx.getSharedPreferences("lumen_settings", Context.MODE_PRIVATE)
        )
        val account = GoogleAccount("syncuser@example.com", "Token=dummy&androidId=1234", "SyncUser")
        val accountRepo = createAccountRepo(ctx, account)

        val authCalls = AtomicInteger(0)
        val authHttp = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val n = authCalls.incrementAndGet()
                val now = System.currentTimeMillis() / 1000
                buildResponse(chain.request(), 200, "Auth=token_$n\nExpiry=${now + 3600}\n")
            }
            .build()

        val photosCalls = AtomicInteger(0)
        val photosHttp = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val n = photosCalls.incrementAndGet()
                if (n == 1) {
                    buildResponse(chain.request(), 401, "Unauthorized")
                } else {
                    buildResponse(chain.request(), 429, "Rate limit exceeded")
                }
            }
            .build()

        val uploadRepo = UploadRepository(
            context = ctx,
            settingsRepository = settingsRepo,
            accountRepository = accountRepo,
            authClient = GoogleAuthClient(authHttp),
            photosClient = GooglePhotosClient(photosHttp),
            isInternetAvailable = { true },
            calculateSha1 = ::jvmSha1
        )

        val folder = BackupFolder(
            path = mediaDir.absolutePath,
            displayName = "TestAlbum",
            enabled = true,
            accountEmail = account.email,
            targetAlbumMode = AlbumTargetMode.AUTO_FOLDER_NAME
        )
        uploadRepo.syncFoldersToAlbums(listOf(folder))

        val deadline = System.currentTimeMillis() + 10_000L
        while (uploadRepo.albumSyncState.value !is AlbumSyncState.Done && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
        }

        val block = uploadRepo.getAccountBlock(account.email)
        assertNotNull(
            "Expected account block (authCalls=${authCalls.get()}, photosCalls=${photosCalls.get()}, state=${uploadRepo.albumSyncState.value}, accounts=${accountRepo.accounts.value.size})",
            block
        )
        assertEquals(AuthFailureKind.RATE_LIMITED, block?.kind)
    }

    @Test
    fun cancelAlbumSyncAndImmediateRestart_staleFinallyDoesNotClobberNewSync() {
        val cacheRoot = tempFolder.newFolder("cache_exp2")
        val dir1 = tempFolder.newFolder("album_1").also { File(it, "img1.jpg").writeBytes(byteArrayOf(1, 2, 3)) }
        val dir2 = tempFolder.newFolder("album_2").also { File(it, "img2.jpg").writeBytes(byteArrayOf(4, 5, 6)) }
        val dir3 = tempFolder.newFolder("album_3").also { File(it, "img3.jpg").writeBytes(byteArrayOf(7, 8, 9)) }

        val ctx = TestContext(cacheRoot)
        val settingsRepo = SettingsRepository(
            context = ctx,
            sharedPreferencesOverride = ctx.getSharedPreferences("lumen_settings", Context.MODE_PRIVATE)
        )
        val account = GoogleAccount("race@example.com", "Token=dummy&androidId=1234", "RaceUser")
        val accountRepo = createAccountRepo(ctx, account)

        val authHttp = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val now = System.currentTimeMillis() / 1000
                buildResponse(chain.request(), 200, "Auth=token_ok\nExpiry=${now + 3600}\n")
            }
            .build()

        val sync1Entered = CountDownLatch(1)
        val sync1Release = CountDownLatch(1)
        val sync2Entered = CountDownLatch(1)
        val sync2Release = CountDownLatch(1)
        val photosCalls = AtomicInteger(0)

        val photosHttp = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                when (photosCalls.incrementAndGet()) {
                    1 -> {
                        // Sync 1 (album_1)
                        sync1Entered.countDown()
                        sync1Release.await(5, TimeUnit.SECONDS)
                        buildResponse(chain.request(), 200, "")
                    }
                    2 -> {
                        // Sync 2 first folder (album_2)
                        sync2Entered.countDown()
                        sync2Release.await(5, TimeUnit.SECONDS)
                        buildResponse(chain.request(), 200, "")
                    }
                    else -> {
                        // Sync 2 second folder (album_3)
                        buildResponse(chain.request(), 200, "")
                    }
                }
            }
            .build()

        val uploadRepo = UploadRepository(
            context = ctx,
            settingsRepository = settingsRepo,
            accountRepository = accountRepo,
            authClient = GoogleAuthClient(authHttp),
            photosClient = GooglePhotosClient(photosHttp),
            isInternetAvailable = { true },
            calculateSha1 = ::jvmSha1
        )

        val folder1 = BackupFolder(dir1.absolutePath, "Album 1", enabled = true, accountEmail = account.email, targetAlbumMode = AlbumTargetMode.AUTO_FOLDER_NAME)
        val folder2 = BackupFolder(dir2.absolutePath, "Album 2", enabled = true, accountEmail = account.email, targetAlbumMode = AlbumTargetMode.AUTO_FOLDER_NAME)
        val folder3 = BackupFolder(dir3.absolutePath, "Album 3", enabled = true, accountEmail = account.email, targetAlbumMode = AlbumTargetMode.AUTO_FOLDER_NAME)

        // Start Sync 1 and wait until it is in-flight inside HTTP call
        uploadRepo.syncFoldersToAlbums(listOf(folder1))
        assertTrue("Sync 1 should enter HTTP call", sync1Entered.await(5, TimeUnit.SECONDS))

        // Cancel Sync 1 and immediately start Sync 2 with two folders
        uploadRepo.cancelAlbumSync()
        uploadRepo.syncFoldersToAlbums(listOf(folder2, folder3))
        assertTrue("Sync 2 should enter HTTP call", sync2Entered.await(5, TimeUnit.SECONDS))

        // Release Sync 1 so its finally block executes while Sync 2 is still running
        sync1Release.countDown()
        Thread.sleep(200)

        // Release Sync 2 and wait for completion
        sync2Release.countDown()
        val deadline = System.currentTimeMillis() + 10_000L
        while (uploadRepo.albumSyncState.value !is AlbumSyncState.Done && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
        }

        val state = uploadRepo.albumSyncState.value
        assertTrue("Expected AlbumSyncState.Done, got $state", state is AlbumSyncState.Done)
        val done = state as AlbumSyncState.Done
        assertEquals("Both folders in Sync 2 should complete without being clobbered by Sync 1's finally", 2, done.folderCount)
        assertEquals(2, done.notInCloudCount)
    }

    @Test
    fun remoteDedupMutex_doesNotSerializeInFlightHttpCalls() {
        val cacheRoot = tempFolder.newFolder("cache_exp3")
        val mediaDir = tempFolder.newFolder("media_exp3")
        val files = (1..3).map { i ->
            File(mediaDir, "concurrent_$i.jpg").apply { writeBytes(byteArrayOf(i.toByte(), 20, 30)) }
        }

        val ctx = TestContext(cacheRoot)
        val settingsRepo = SettingsRepository(
            context = ctx,
            sharedPreferencesOverride = ctx.getSharedPreferences("lumen_settings", Context.MODE_PRIVATE)
        )
        settingsRepo.updateWifiOnly(false)
        settingsRepo.updateChargingOnly(false)
        val account = GoogleAccount("conc@example.com", "Token=dummy&androidId=1234", "ConcUser")
        val accountRepo = createAccountRepo(ctx, account)

        val authHttp = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val now = System.currentTimeMillis() / 1000
                buildResponse(chain.request(), 200, "Auth=token_conc\nExpiry=${now + 3600}\n")
            }
            .build()

        // Both worker #1 and worker #2 must be able to enter findRemoteMediaByHash concurrently.
        // If remoteDedupMutex were held across the HTTP call, worker #2 would block waiting for worker #1,
        // causing allEntered.await() to time out.
        val concurrentWorkersEntered = CountDownLatch(2)
        val sawConcurrentOverlap = java.util.concurrent.atomic.AtomicBoolean(false)

        val photosHttp = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                if (chain.request().url.toString().contains("hash", ignoreCase = true) ||
                    chain.request().url.toString().contains("photos", ignoreCase = true)
                ) {
                    concurrentWorkersEntered.countDown()
                    if (concurrentWorkersEntered.await(2, TimeUnit.SECONDS)) {
                        sawConcurrentOverlap.set(true)
                    }
                }
                // Return 401 -> SIGN_IN_REQUIRED? No, return 403 AccountDisabled to stop queue cleanly after dedup
                buildResponse(chain.request(), 403, "AccountDisabled")
            }
            .build()

        val uploadRepo = UploadRepository(
            context = ctx,
            settingsRepository = settingsRepo,
            accountRepository = accountRepo,
            authClient = GoogleAuthClient(authHttp),
            photosClient = GooglePhotosClient(photosHttp),
            isInternetAvailable = { true },
            calculateSha1 = ::jvmSha1
        )

        uploadRepo.enqueueFiles(files, account, storageSaver = false)
        uploadRepo.startQueue(account, storageSaver = false)

        val deadline = System.currentTimeMillis() + 10_000L
        while (uploadRepo.isUploading.value && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
        }

        assertTrue("Expected at least 2 workers to execute remote dedup HTTP calls concurrently", sawConcurrentOverlap.get())
    }
}
