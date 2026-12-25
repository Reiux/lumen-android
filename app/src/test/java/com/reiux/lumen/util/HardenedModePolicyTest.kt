package com.reiux.lumen.util

import android.content.ContextWrapper
import android.content.SharedPreferences
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.repository.ConfigPortabilityManager
import com.reiux.lumen.data.repository.FakeSharedPreferences
import com.reiux.lumen.data.repository.SettingsRepository
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class HardenedModePolicyTest {

    private class DummyContext : ContextWrapper(null) {
        private val prefs = FakeSharedPreferences()
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
    }

    @After
    fun tearDown() {
        HardenedModePolicy.resetForTesting()
    }

    @Test
    fun googleAccountToStringRedactsSecrets() {
        val account = GoogleAccount(
            email = "user@example.com",
            credentialString = "Email=user@example.com&Token=aas_et/SECRET_CREDENTIAL&androidId=1234",
            displayName = "Rei",
            androidId = "1234",
            masterToken = "aas_et/SECRET_MASTER_TOKEN"
        )
        val rendered = account.toString()
        assertFalse(rendered.contains("SECRET_CREDENTIAL"))
        assertFalse(rendered.contains("SECRET_MASTER_TOKEN"))
        assertTrue(rendered.contains("user@example.com"))
    }

    @Test
    fun hostAllowlistPermitsOnlyExactHttps443GoogleHosts() {
        assertTrue(
            HardenedModePolicy.isAllowedGoogleUrl(
                "https://android.clients.google.com/auth".toHttpUrl(),
                HardenedModePolicy.AUTH_ALLOWED_HOSTS
            )
        )
        assertTrue(
            HardenedModePolicy.isAllowedGoogleUrl(
                "https://photos.googleapis.com/data/upload/uploadmedia/interactive".toHttpUrl(),
                HardenedModePolicy.PHOTOS_ALLOWED_HOSTS
            )
        )
        assertTrue(
            HardenedModePolicy.isAllowedGoogleUrl(
                "https://photosdata-pa.googleapis.com/test".toHttpUrl(),
                HardenedModePolicy.PHOTOS_ALLOWED_HOSTS
            )
        )
        assertTrue(
            HardenedModePolicy.isAllowedGoogleUrl(
                "https://photoslibrary.googleapis.com/v1/albums".toHttpUrl(),
                HardenedModePolicy.PHOTOS_ALLOWED_HOSTS
            )
        )

        // Plain HTTP, non-443 port, lookalike suffix, and GitHub must all be rejected
        assertFalse(
            HardenedModePolicy.isAllowedGoogleUrl(
                "http://android.clients.google.com/auth".toHttpUrl(),
                HardenedModePolicy.AUTH_ALLOWED_HOSTS
            )
        )
        assertFalse(
            HardenedModePolicy.isAllowedGoogleUrl(
                "https://android.clients.google.com:8443/auth".toHttpUrl(),
                HardenedModePolicy.AUTH_ALLOWED_HOSTS
            )
        )
        assertFalse(
            HardenedModePolicy.isAllowedGoogleUrl(
                "https://android.clients.google.com.evil.example/auth".toHttpUrl(),
                HardenedModePolicy.AUTH_ALLOWED_HOSTS
            )
        )
        assertFalse(
            HardenedModePolicy.isAllowedGoogleUrl(
                "https://api.github.com/repos/Reiux/lumen-android/releases/latest".toHttpUrl(),
                HardenedModePolicy.PHOTOS_ALLOWED_HOSTS
            )
        )
    }

    @Test
    fun hostGuardInterceptorBlocksNonGoogleHostsOnlyWhenHardenedModeEnabled() {
        val client = OkHttpClient.Builder()
            .addInterceptor(HardenedModePolicy.createHostGuardInterceptor(HardenedModePolicy.AUTH_ALLOWED_HOSTS))
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("ok".toResponseBody())
                    .build()
            }
            .build()

        val nonGoogleReq = Request.Builder().url("https://example.com/probe").build()
        val googleReq = Request.Builder().url("https://android.clients.google.com/auth").build()

        // Off by default: does not interfere with non-Google requests (e.g., localhost tests)
        HardenedModePolicy.isEnabled = false
        client.newCall(nonGoogleReq).execute().use { assertEquals(200, it.code) }

        // Enabled: blocks non-Google host while permitting exact Google auth endpoint
        HardenedModePolicy.isEnabled = true
        client.newCall(googleReq).execute().use { assertEquals(200, it.code) }
        try {
            client.newCall(nonGoogleReq).execute().close()
            fail("Expected Hardened Mode to block non-Google host")
        } catch (expected: IOException) {
            assertTrue(expected.message.orEmpty().contains("Hardened Mode"))
        }
    }

    @Test
    fun enablingHardenedModeLocksDeleteAfterBackupSaveLogsAndConfigImport() {
        val prefs = FakeSharedPreferences()
        val repo = SettingsRepository(DummyContext(), sharedPreferencesOverride = prefs)

        repo.updateDeleteAfterBackup(true)
        repo.updateSaveLogs(true)
        assertTrue(repo.settings.value.deleteAfterBackup)
        assertTrue(repo.settings.value.saveLogsEnabled)

        // Enabling Hardened Mode immediately disables both and blocks re-enabling them
        repo.updateHardenedMode(true)
        assertTrue(repo.settings.value.hardenedMode)
        assertTrue(HardenedModePolicy.isEnabled)
        assertFalse(repo.settings.value.deleteAfterBackup)
        assertFalse(repo.settings.value.saveLogsEnabled)

        repo.updateDeleteAfterBackup(true)
        repo.updateSaveLogs(true)
        assertFalse(repo.settings.value.deleteAfterBackup)
        assertFalse(repo.settings.value.saveLogsEnabled)

        // Config import cannot re-enable deleteAfterBackup while Hardened Mode is active
        val exported = ConfigPortabilityManager.exportConfigJson(
            settings = repo.settings.value.copy(
                hardenedMode = true,
                deleteAfterBackup = true,
                folders = listOf(BackupFolder("/sdcard/DCIM/Camera", "Camera", true, deleteAfterBackup = true))
            ),
            recentAlbums = emptyList()
        )
        val result = ConfigPortabilityManager.importConfigJson(
            rawJson = exported,
            settingsRepository = repo,
            replaceExistingFolders = true,
            allowDeleteAfterBackup = true
        )
        assertTrue(result.isSuccess)
        assertFalse(repo.settings.value.deleteAfterBackup)
        assertFalse(repo.getAllFolders().first().deleteAfterBackup)
    }

    @Test
    fun hardenedEmailRedactionMasksMiddleCharactersSafely() {
        assertEquals("r•••x@gmail.com", HardenedAuthGate.maskEmailForDisplay("reiux@gmail.com"))
        assertEquals("a•@example.com", HardenedAuthGate.maskEmailForDisplay("ab@example.com"))
        assertEquals("•@example.com", HardenedAuthGate.maskEmailForDisplay("a@example.com"))
        assertEquals("••••", HardenedAuthGate.maskEmailForDisplay("invalid"))
    }

    @Test
    fun oauthAndCredentialFormatValidatorsRejectRandomGarbage() {
        val repoCompanion = com.reiux.lumen.data.repository.AccountRepository

        // OAuth tokens must start with oauth2_4/, be >= 20 chars, and contain no whitespace
        assertFalse(repoCompanion.isValidOAuthTokenFormat(""))
        assertFalse(repoCompanion.isValidOAuthTokenFormat("random garbage text"))
        assertFalse(repoCompanion.isValidOAuthTokenFormat("oauth2_4/short"))
        assertFalse(repoCompanion.isValidOAuthTokenFormat("oauth2_4/has spaces inside 1234567890"))
        assertTrue(repoCompanion.isValidOAuthTokenFormat("oauth2_4/0A1B2C3D4E5F6G7H8I9J0K"))
        assertTrue(repoCompanion.isValidOAuthTokenFormat("oauth_token=oauth2_4/0A1B2C3D4E5F6G7H8I9J0K"))

        // Credentials must include a valid email and an aas_et/ master token
        assertFalse(repoCompanion.isValidCredentialFormat("random stuff"))
        assertFalse(repoCompanion.isValidCredentialFormat("Email=notanemail&Token=aas_et/12345678901234567890"))
        assertFalse(repoCompanion.isValidCredentialFormat("Email=user@gmail.com&Token=random_garbage_token_12345"))
        assertTrue(
            repoCompanion.isValidCredentialFormat(
                "Email=user@gmail.com&Token=aas_et/AKppINabcdefgh1234567890&androidId=deadbeef12345678"
            )
        )
    }

    @Test
    fun verifyAndImportCredentialRejectsServerBadAuthAndNeverSavesFakeAccount() {
        val rejectingClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(403)
                    .message("Forbidden")
                    .body("Error=BadAuthentication\n".toResponseBody())
                    .build()
            }
            .build()
        val repo = com.reiux.lumen.data.repository.AccountRepository(
            context = DummyContext(),
            authClient = com.reiux.lumen.data.network.GoogleAuthClient(rejectingClient),
            sharedPreferencesOverride = FakeSharedPreferences()
        )
        val res = kotlinx.coroutines.runBlocking {
            repo.verifyAndImportCredentialString(
                "Email=fake@gmail.com&Token=aas_et/AKppINfakeToken1234567890&androidId=deadbeef12345678"
            )
        }
        assertTrue("Expected server-rejected credential to fail", res.isFailure)
        assertEquals(0, repo.accounts.value.size)

        val acceptingClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("Auth=ya29.verified_bearer_token\nExpiry=9999999999\n".toResponseBody())
                    .build()
            }
            .build()
        val okRepo = com.reiux.lumen.data.repository.AccountRepository(
            context = DummyContext(),
            authClient = com.reiux.lumen.data.network.GoogleAuthClient(acceptingClient),
            sharedPreferencesOverride = FakeSharedPreferences()
        )
        val okRes = kotlinx.coroutines.runBlocking {
            okRepo.verifyAndImportCredentialString(
                "Email=real@gmail.com&Token=aas_et/AKppINrealToken1234567890&androidId=deadbeef12345678"
            )
        }
        assertTrue("Expected verified credential to succeed", okRes.isSuccess)
        assertEquals(1, okRepo.accounts.value.size)
        assertEquals("real@gmail.com", okRepo.accounts.value.first().email)
    }

    @Test
    fun credentialParserPreservesLiteralPlusAndHandlesCaseInsensitiveKeys() {
        val repoCompanion = com.reiux.lumen.data.repository.AccountRepository
        val credWithPlus = "email=user+tag@gmail.com&token=aas_et/AKppIN+abc+def+1234567890&androidId=deadbeef"
        assertTrue(repoCompanion.isValidCredentialFormat(credWithPlus))

        val repo = com.reiux.lumen.data.repository.AccountRepository(
            context = DummyContext(),
            sharedPreferencesOverride = FakeSharedPreferences()
        )
        val parsed = repo.importCredentialString(credWithPlus).getOrThrow()
        assertEquals("user+tag@gmail.com", parsed.email)
        assertEquals("aas_et/AKppIN+abc+def+1234567890", parsed.masterToken)
    }

    @Test
    fun hardenedModeBlocksUpdateRepositoryAndTrustedClockNetworkCalls() {
        HardenedModePolicy.isEnabled = true
        val failingClient = OkHttpClient.Builder()
            .addInterceptor { throw AssertionError("Network must never be called while Hardened Mode is enabled") }
            .build()
        val updateRepo = com.reiux.lumen.data.repository.UpdateRepository(failingClient)
        val checkResult = kotlinx.coroutines.runBlocking { updateRepo.checkForUpdates("1.4.0") }
        assertEquals(null, checkResult)

        val clockRefreshed = kotlinx.coroutines.runBlocking { TrustedClock.refreshFromNetwork(null) }
        assertFalse(clockRefreshed)
    }
}
