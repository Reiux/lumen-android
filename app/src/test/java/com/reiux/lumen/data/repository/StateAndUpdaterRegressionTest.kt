package com.reiux.lumen.data.repository

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.reiux.lumen.BuildConfig
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class StateAndUpdaterRegressionTest {

    private class TestContext : ContextWrapper(null) {
        private val prefsMap = mutableMapOf<String, SharedPreferences>()
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            return prefsMap.getOrPut(name ?: "default") { FakeSharedPreferences() }
        }
        override fun getApplicationContext(): Context = this
    }

    private class ThreadSafeFakeSharedPreferences : SharedPreferences {
        private val data = ConcurrentHashMap<String, Any>()

        override fun getAll(): Map<String, *> = HashMap(data)
        override fun getString(key: String, defValue: String?): String? = data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? = data[key] as? Set<String> ?: defValues
        override fun getInt(key: String, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val changes = mutableMapOf<String, Any?>()
            private val removes = mutableSetOf<String>()
            private var clear = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor = apply {
                if (value == null) { removes.add(key); changes.remove(key) } else { changes[key] = value; removes.remove(key) }
            }
            override fun putStringSet(key: String, values: Set<String>?): SharedPreferences.Editor = apply {
                if (values == null) { removes.add(key); changes.remove(key) } else { changes[key] = values; removes.remove(key) }
            }
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply { changes[key] = value; removes.remove(key) }
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply { changes[key] = value; removes.remove(key) }
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply { changes[key] = value; removes.remove(key) }
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = apply { changes[key] = value; removes.remove(key) }
            override fun remove(key: String): SharedPreferences.Editor = apply { removes.add(key); changes.remove(key) }
            override fun clear(): SharedPreferences.Editor = apply { clear = true; changes.clear(); removes.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clear) data.clear()
                for (k in removes) data.remove(k)
                for ((k, v) in changes) {
                    if (v == null) data.remove(k) else data[k] = v
                }
            }
        }
    }

    @Test
    fun inMemorySharedPreferences_concurrentReadsAndWrites_doNotThrowOrCorrupt() {
        val prefs = InMemorySharedPreferences()
        val threads = 8
        val iterations = 1000
        val executor = Executors.newFixedThreadPool(threads)
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(threads)
        val error = AtomicReference<Throwable?>(null)

        for (t in 0 until threads) {
            executor.submit {
                try {
                    startLatch.await()
                    for (i in 0 until iterations) {
                        val key = "k_${t}_${i % 50}"
                        prefs.edit().putString(key, "v_$i").apply()
                        prefs.getAll()
                        prefs.getString(key, null)
                        if (i % 10 == 0) {
                            prefs.edit().remove("k_${t}_${(i + 1) % 50}").apply()
                        }
                    }
                } catch (tr: Throwable) {
                    error.compareAndSet(null, tr)
                } finally {
                    doneLatch.countDown()
                }
            }
        }

        startLatch.countDown()
        assertTrue(doneLatch.await(15, TimeUnit.SECONDS))
        executor.shutdownNow()
        val thrown = error.get()
        if (thrown != null) {
            throw AssertionError("Concurrent InMemorySharedPreferences access threw: ${thrown::class.java.simpleName}: ${thrown.message}", thrown)
        }
    }

    @Test
    fun accountRepository_concurrentAccountMutations_doNotLoseUpdates() {
        val dummyContext = TestContext()
        val repo = AccountRepository(
            context = dummyContext,
            sharedPreferencesOverride = ThreadSafeFakeSharedPreferences()
        )

        val accountCount = 24
        val executor = Executors.newFixedThreadPool(8)
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(accountCount)
        val error = AtomicReference<Throwable?>(null)

        for (i in 0 until accountCount) {
            executor.submit {
                try {
                    startLatch.await()
                    val email = "user$i@example.com"
                    val res = repo.importCredentialString("Email=$email&Token=tok_$i&androidId=aid_$i")
                    assertTrue(res.isSuccess)
                    repo.updateDisplayName(email, "User $i")
                } catch (tr: Throwable) {
                    error.compareAndSet(null, tr)
                } finally {
                    doneLatch.countDown()
                }
            }
        }

        startLatch.countDown()
        assertTrue(doneLatch.await(15, TimeUnit.SECONDS))
        executor.shutdownNow()
        val thrown = error.get()
        if (thrown != null) {
            throw AssertionError("Concurrent AccountRepository mutations threw: ${thrown.message}", thrown)
        }

        val accounts = repo.accounts.value
        assertEquals("Expected all $accountCount accounts without lost updates", accountCount, accounts.size)
        for (i in 0 until accountCount) {
            val acc = accounts.firstOrNull { it.email == "user$i@example.com" }
            assertNotNull("Missing account user$i@example.com", acc)
            assertEquals("User $i", acc?.displayName)
        }
    }

    @Test
    fun settingsRepository_removeAccountData_preservesRemainingAccountsRecentAlbumsFlow() {
        val dummyContext = TestContext()
        val prefs = dummyContext.getSharedPreferences("lumen_settings", Context.MODE_PRIVATE)
        val settingsRepo = SettingsRepository(context = dummyContext, sharedPreferencesOverride = prefs)

        settingsRepo.saveAlbumMediaKey("a@example.com", "Album A", "AF1QipAlbumA")
        settingsRepo.saveAlbumMediaKey("b@example.com", "Album B", "AF1QipAlbumB")

        // Active flow currently holds Account B's recent albums
        val bAlbumsBefore = settingsRepo.getRecentAlbums("b@example.com")
        assertEquals(1, bAlbumsBefore.size)
        assertEquals(1, settingsRepo.recentAlbumsFlow.value.size)
        assertEquals("Album B", settingsRepo.recentAlbumsFlow.value.first().title)

        // Removing Account A must NOT wipe Account B's albums from _recentAlbumsFlow
        settingsRepo.removeAccountData("a@example.com")

        val flowAfter = settingsRepo.recentAlbumsFlow.value
        assertEquals(1, flowAfter.size)
        assertEquals("Album B", flowAfter.first().title)
        assertEquals("b@example.com", flowAfter.first().accountEmail)
    }

    @Test
    fun updateRepository_webFallback_extractsExpectedSha256FromReleaseNotes() {
        val expectedAssetName = if (BuildConfig.DEBUG) "lumen-test-debug.apk" else "lumen-release.apk"
        val expectedSha = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

        val fallbackClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                when {
                    url == "https://api.github.com/repos/Reiux/lumen-android/releases/latest" -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(403)
                            .message("rate limit exceeded")
                            .body("""{"message":"API rate limit exceeded"}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    }
                    url == "https://github.com/Reiux/lumen-android/releases/latest" && req.method == "HEAD" -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(302)
                            .message("Found")
                            .header("Location", "https://github.com/Reiux/lumen-android/releases/tag/v1.4.0")
                            .body(ByteArray(0).toResponseBody(null))
                            .build()
                    }
                    url == "https://github.com/Reiux/lumen-android/releases/download/v1.4.0/$expectedAssetName" && req.method == "HEAD" -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(302)
                            .message("Found")
                            .header("Location", "https://release-assets.githubusercontent.com/lumen/$expectedAssetName")
                            .body(ByteArray(0).toResponseBody(null))
                            .build()
                    }
                    url == "https://raw.githubusercontent.com/Reiux/lumen-android/v1.4.0/.github/release-notes/v1.4.0.md" -> {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body("# Lumen 1.4.0\n$expectedSha  $expectedAssetName\n".toResponseBody("text/plain".toMediaType()))
                            .build()
                    }
                    else -> error("Unexpected request: ${req.method} $url")
                }
            })
            .build()

        val repo = UpdateRepository(fallbackClient)
        val update = runBlocking { repo.checkForUpdates("1.3.4") }

        assertNotNull(update)
        assertEquals(expectedSha, update!!.expectedSha256)
    }
}
