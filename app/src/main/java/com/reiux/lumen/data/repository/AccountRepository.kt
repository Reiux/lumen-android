package com.reiux.lumen.data.repository

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.network.GoogleAuthClient
import com.reiux.lumen.util.LumenLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

class AccountRepository(
    context: Context,
    private val authClient: GoogleAuthClient = GoogleAuthClient(),
    sharedPreferencesOverride: SharedPreferences? = null
) {
    // Keep reference to both so we can expose isSecureStorageAvailable
    private val prefsPair = if (sharedPreferencesOverride != null) {
        Pair(sharedPreferencesOverride, true)
    } else {
        createEncryptedSharedPreferences(context)
    }
    
    private val prefs: SharedPreferences = prefsPair.first
    private val stateLock = Any()

    private val _isSecureStorageAvailable = MutableStateFlow(prefsPair.second)
    val isSecureStorageAvailable: StateFlow<Boolean> = _isSecureStorageAvailable.asStateFlow()

    private val _accounts = MutableStateFlow<List<GoogleAccount>>(emptyList())
    val accounts: StateFlow<List<GoogleAccount>> = _accounts.asStateFlow()

    private val _selectedAccount = MutableStateFlow<GoogleAccount?>(null)
    val selectedAccount: StateFlow<GoogleAccount?> = _selectedAccount.asStateFlow()


    init {
        loadAccounts()
    }

    private fun loadAccounts() = synchronized(stateLock) {
        val json = prefs.getString(KEY_ACCOUNTS, null)
        val selectedEmail = prefs.getString(KEY_SELECTED_ACCOUNT, null)

        val list = mutableListOf<GoogleAccount>()
        if (!json.isNullOrEmpty()) {
            try {
                val array = JSONArray(json)
                for (i in 0 until array.length()) {
                    try {
                        val obj = array.getJSONObject(i)
                        val email = obj.getString("email")
                        val cred = obj.getString("credentialString")
                        val displayName = if (!obj.isNull("displayName")) {
                            obj.optString("displayName", "").takeIf { it != "null" && it.isNotEmpty() }
                        } else null
                        val avatarPath = if (!obj.isNull("avatarPath")) {
                            obj.optString("avatarPath", "").takeIf { it != "null" && it.isNotEmpty() }
                        } else null
                        list.add(
                            GoogleAccount(
                                email = email,
                                credentialString = cred,
                                displayName = displayName,
                                avatarPath = avatarPath,
                                androidId = obj.optString("androidId", ""),
                                masterToken = obj.optString("masterToken", "")
                            )
                        )
                    } catch (itemErr: Exception) {
                        LumenLogger.w("Storage") { "Skipping malformed account record at index $i: ${itemErr.javaClass.simpleName}" }
                    }
                }
            } catch (e: Exception) {
                LumenLogger.w("Storage") { "Failed to parse stored accounts JSON: ${e.javaClass.simpleName}" }
            }
        }
        _accounts.value = list
        _selectedAccount.value = list.firstOrNull { it.email.equals(selectedEmail, ignoreCase = true) } ?: list.firstOrNull()
    }

    suspend fun addAccountFromOAuthToken(oauthToken: String): Result<GoogleAccount> {
        return runCatching {
            check(!(com.reiux.lumen.util.HardenedModePolicy.isEnabled && !_isSecureStorageAvailable.value)) {
                "Hardened Mode requires encrypted credential storage, which is unavailable on this device."
            }
            val validatedToken = validateOAuthToken(oauthToken)
            val account = authClient.exchangeOAuthToken(validatedToken)
            authClient.invalidateCache(account.email)
            saveAccount(account)
            account
        }
    }

    suspend fun verifyAndImportCredentialString(credential: String): Result<GoogleAccount> {
        return runCatching {
            check(!(com.reiux.lumen.util.HardenedModePolicy.isEnabled && !_isSecureStorageAvailable.value)) {
                "Hardened Mode requires encrypted credential storage, which is unavailable on this device."
            }
            val account = parseAndValidateCredential(credential, strictMasterToken = true)
            authClient.invalidateCache(account.email)
            try {
                authClient.getBearerToken(account)
            } catch (e: com.reiux.lumen.util.AuthFailureException) {
                throw IllegalArgumentException(
                    "Google rejected this credential (${e.rawDetail ?: e.kind.name}). Check that it is valid and not expired."
                )
            }
            saveAccount(account)
            account
        }
    }

    fun importCredentialString(credential: String): Result<GoogleAccount> {
        return runCatching {
            check(!(com.reiux.lumen.util.HardenedModePolicy.isEnabled && !_isSecureStorageAvailable.value)) {
                "Hardened Mode requires encrypted credential storage, which is unavailable on this device."
            }
            val account = parseAndValidateCredential(credential, strictMasterToken = false)
            authClient.invalidateCache(account.email)
            saveAccount(account)
            account
        }
    }

    private fun parseAndValidateCredential(credential: String, strictMasterToken: Boolean): GoogleAccount {
        val trimmed = credential.trim()
        require(trimmed.isNotEmpty()) { "Credential string cannot be empty." }
        val map = parseQueryString(trimmed)
        val mapByLower = map.entries.associate { (k, v) -> k.lowercase() to v }
        val stripControl = Regex("[\\r\\n\\u0000]")
        val email = mapByLower["email"]?.replace(stripControl, "")?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Missing Email in credential.")
        require(EMAIL_FORMAT_REGEX.matches(email)) {
            "Invalid Email in credential. Expected a valid email address."
        }
        val token = mapByLower["token"]?.replace(stripControl, "")?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("Missing Token in credential.")
        require(TOKEN_CHARS_REGEX.matches(token)) {
            "Invalid Token in credential. Remove spaces or extra text."
        }
        if (strictMasterToken) {
            require(token.startsWith("aas_et/") && token.length >= MIN_TOKEN_LENGTH) {
                "Invalid master Token. Expected a Google master token starting with aas_et/."
            }
        }
        val androidId = mapByLower["androidid"]?.replace(stripControl, "")?.trim() ?: ""
        if (androidId.isNotEmpty()) {
            require(TOKEN_CHARS_REGEX.matches(androidId)) {
                "Invalid androidId in credential."
            }
        }

        val sanitizedEntries = LinkedHashMap<String, String>()
        for ((rawKey, rawValue) in map) {
            val canonicalKey = ALLOWED_CREDENTIAL_KEYS_BY_LOWER[rawKey.lowercase()] ?: continue
            val cleanValue = rawValue.replace(stripControl, "").trim()
            if (cleanValue.isNotEmpty()) {
                sanitizedEntries[canonicalKey] = cleanValue
            }
        }
        sanitizedEntries["Email"] = email
        sanitizedEntries["Token"] = token
        if (androidId.isNotEmpty()) sanitizedEntries["androidId"] = androidId
        if (strictMasterToken && !sanitizedEntries.containsKey("service")) {
            applyDefaultPhotosAuthParams(sanitizedEntries)
        }

        val sanitizedCredential = sanitizedEntries.entries.joinToString("&") { (k, v) ->
            java.net.URLEncoder.encode(k, "UTF-8") + "=" + java.net.URLEncoder.encode(v, "UTF-8")
        }

        return GoogleAccount(
            email = email,
            credentialString = sanitizedCredential,
            androidId = androidId,
            masterToken = token
        )
    }

    private fun applyDefaultPhotosAuthParams(entries: MutableMap<String, String>) {
        entries["service"] = GoogleAuthClient.PHOTOS_SERVICE
        entries.putIfAbsent("source", "android")
        entries.putIfAbsent("oauth2_foreground", "1")
        entries.putIfAbsent("sdk_version", "33")
        entries.putIfAbsent("google_play_services_version", "240913000")
        entries.putIfAbsent("client_sig", GoogleAuthClient.GOOGLE_PHOTOS_SIG)
        entries.putIfAbsent("callerSig", GoogleAuthClient.GOOGLE_PHOTOS_SIG)
        entries.putIfAbsent("device_country", "us")
        entries.putIfAbsent("operatorCountry", "us")
        entries.putIfAbsent("lang", "en_US")
    }

    private fun saveAccount(account: GoogleAccount) = synchronized(stateLock) {
        val current = _accounts.value.toMutableList()
        val index = current.indexOfFirst { it.email.equals(account.email, ignoreCase = true) }
        if (index >= 0) {
            val existing = current[index]
            current[index] = account.copy(
                displayName = existing.displayName ?: account.displayName,
                avatarPath = existing.avatarPath ?: account.avatarPath
            )
        } else {
            current.add(account)
        }
        persist(current, account.email)
    }

    fun selectAccount(email: String) = synchronized(stateLock) {
        val account = _accounts.value.firstOrNull { it.email.equals(email, ignoreCase = true) }
        if (account != null) {
            prefs.edit().putString(KEY_SELECTED_ACCOUNT, account.email).apply()
            _selectedAccount.value = account
        }
    }

    fun updateDisplayName(email: String, displayName: String) = synchronized(stateLock) {
        val current = _accounts.value.map {
            if (it.email.equals(email, ignoreCase = true)) {
                it.copy(displayName = displayName.ifBlank { null })
            } else it
        }
        persist(current, _selectedAccount.value?.email)
    }

    fun updateAvatar(email: String, avatarPath: String?) = synchronized(stateLock) {
        val current = _accounts.value.map {
            if (it.email.equals(email, ignoreCase = true)) {
                it.copy(avatarPath = avatarPath)
            } else it
        }
        persist(current, _selectedAccount.value?.email)
    }

    fun removeAccount(email: String) {
        authClient.invalidateCache(email)
        synchronized(stateLock) {
            val current = _accounts.value.filterNot { it.email.equals(email, ignoreCase = true) }
            val newSelected = if (_selectedAccount.value?.email.equals(email, ignoreCase = true)) {
                current.firstOrNull()?.email
            } else {
                _selectedAccount.value?.email
            }
            persist(current, newSelected)
        }
    }

    private fun persist(list: List<GoogleAccount>, selectedEmail: String?) {
        val array = JSONArray()
        for (acc in list) {
            val obj = JSONObject()
            obj.put("email", acc.email)
            obj.put("credentialString", acc.credentialString)
            obj.put("displayName", acc.displayName ?: JSONObject.NULL)
            obj.put("avatarPath", acc.avatarPath ?: JSONObject.NULL)
            obj.put("androidId", acc.androidId)
            obj.put("masterToken", acc.masterToken)
            array.put(obj)
        }
        prefs.edit()
            .putString(KEY_ACCOUNTS, array.toString())
            .putString(KEY_SELECTED_ACCOUNT, selectedEmail)
            .apply()

        _accounts.value = list
        _selectedAccount.value = list.firstOrNull { it.email.equals(selectedEmail, ignoreCase = true) }
    }

    private fun parseQueryString(query: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val pairs = query.split("&")
        for (pair in pairs) {
            val idx = pair.indexOf("=")
            if (idx > 0) {
                val key = percentDecodePreservingPlus(pair.substring(0, idx))
                val value = percentDecodePreservingPlus(pair.substring(idx + 1))
                map[key] = value
            }
        }
        return map
    }

    companion object {
        private const val KEY_ACCOUNTS = "accounts"
        private const val KEY_SELECTED_ACCOUNT = "selected_account"
        private const val MIN_TOKEN_LENGTH = 20
        private val EMAIL_FORMAT_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
        private val TOKEN_CHARS_REGEX = Regex("^[A-Za-z0-9._~:/+=-]+$")

        private fun percentDecodePreservingPlus(raw: String): String =
            URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")

        fun validateOAuthToken(raw: String): String {
            val cleaned = raw.trim().removePrefix("oauth_token=").trim()
            require(cleaned.isNotEmpty()) { "OAuth token cannot be empty." }
            require(cleaned.startsWith("oauth2_4/") && cleaned.length >= MIN_TOKEN_LENGTH && TOKEN_CHARS_REGEX.matches(cleaned)) {
                "Invalid OAuth token. Paste the full oauth_token value starting with oauth2_4/."
            }
            return cleaned
        }

        fun isValidOAuthTokenFormat(raw: String): Boolean =
            runCatching { validateOAuthToken(raw) }.isSuccess

        fun isValidCredentialFormat(raw: String): Boolean {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || !trimmed.contains('=')) return false
            val pairsByLower = trimmed.split('&').mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null else part.substring(0, idx).lowercase() to part.substring(idx + 1)
            }.toMap()
            val email = pairsByLower["email"]?.let { runCatching { percentDecodePreservingPlus(it) }.getOrNull() }?.trim() ?: return false
            val token = pairsByLower["token"]?.let { runCatching { percentDecodePreservingPlus(it) }.getOrNull() }?.trim() ?: return false
            return EMAIL_FORMAT_REGEX.matches(email) &&
                token.startsWith("aas_et/") &&
                token.length >= MIN_TOKEN_LENGTH &&
                TOKEN_CHARS_REGEX.matches(token)
        }

        private const val LEGACY_PREFS_NAME = "lumen_accounts"

        private val ALLOWED_CREDENTIAL_KEYS = listOf(
            "androidId",
            "app",
            "callerPkg",
            "callerSig",
            "client_sig",
            "device_country",
            "Email",
            "google_play_services_version",
            "lang",
            "oauth2_foreground",
            "operatorCountry",
            "sdk_version",
            "service",
            "source",
            "Token",
            "accountType",
            "has_permission"
        )
        private val ALLOWED_CREDENTIAL_KEYS_BY_LOWER = ALLOWED_CREDENTIAL_KEYS.associateBy { it.lowercase() }

        internal fun createEncryptedSharedPreferences(context: Context): Pair<SharedPreferences, Boolean> {
            val unencryptedPrefs = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)

            return try {
                val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)

                val encryptedPrefs = EncryptedSharedPreferences.create(
                    "lumen_accounts_encrypted",
                    masterKeyAlias,
                    context,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )

                migrateLegacyAccountsIfNeeded(unencryptedPrefs, encryptedPrefs, context)
                Pair(encryptedPrefs, true)
            } catch (e: Exception) {
                LumenLogger.w("Storage") { "EncryptedSharedPreferences initialization failed (${e.javaClass.simpleName}: ${e.message})" }
                Pair(InMemorySharedPreferences(), false)
            }
        }

        // commit() is intentional before deleteSharedPreferences() so clear() is flushed synchronously.
        @SuppressLint("ApplySharedPref")
        internal fun migrateLegacyAccountsIfNeeded(
            unencryptedPrefs: SharedPreferences,
            encryptedPrefs: SharedPreferences,
            context: Context? = null
        ) {
            val legacyJson = unencryptedPrefs.getString(KEY_ACCOUNTS, null)
            val legacySelected = unencryptedPrefs.getString(KEY_SELECTED_ACCOUNT, null)

            if (!legacyJson.isNullOrEmpty()) {
                if (!encryptedPrefs.contains(KEY_ACCOUNTS)) {
                    val editor = encryptedPrefs.edit()
                    editor.putString(KEY_ACCOUNTS, legacyJson)
                    if (legacySelected != null) {
                        editor.putString(KEY_SELECTED_ACCOUNT, legacySelected)
                    }
                    val success = editor.commit()
                    val verifyJson = encryptedPrefs.getString(KEY_ACCOUNTS, null)

                    if (success && verifyJson == legacyJson) {
                        LumenLogger.i("Storage") { "Successfully migrated lumen_accounts to EncryptedSharedPreferences" }
                        unencryptedPrefs.edit().clear().commit()
                        if (context != null) {
                            try {
                                context.deleteSharedPreferences(LEGACY_PREFS_NAME)
                            } catch (_: Exception) {}
                        }
                    } else {
                        LumenLogger.w("Storage") { "EncryptedSharedPreferences migration failed or data mismatch. Leaving legacy data intact." }
                    }
                } else {
                    unencryptedPrefs.edit().clear().commit()
                    if (context != null) {
                        try {
                            context.deleteSharedPreferences(LEGACY_PREFS_NAME)
                        } catch (_: Exception) {}
                    }
                }
            } else if (context != null) {
                try {
                    context.deleteSharedPreferences(LEGACY_PREFS_NAME)
                } catch (_: Exception) {}
            }
        }
    }
}

internal class InMemorySharedPreferences : SharedPreferences {
    private val lock = Any()
    private val data = mutableMapOf<String, Any?>()

    override fun getAll(): Map<String, *> = synchronized(lock) { HashMap(data) }
    override fun getString(key: String, defValue: String?): String? = synchronized(lock) { data[key] as? String ?: defValue }
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? = synchronized(lock) {
        (data[key] as? Set<String>)?.let { HashSet(it) } ?: defValues
    }
    override fun getInt(key: String, defValue: Int): Int = synchronized(lock) { data[key] as? Int ?: defValue }
    override fun getLong(key: String, defValue: Long): Long = synchronized(lock) { data[key] as? Long ?: defValue }
    override fun getFloat(key: String, defValue: Float): Float = synchronized(lock) { data[key] as? Float ?: defValue }
    override fun getBoolean(key: String, defValue: Boolean): Boolean = synchronized(lock) { data[key] as? Boolean ?: defValue }
    override fun contains(key: String): Boolean = synchronized(lock) { data.containsKey(key) }
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    override fun edit(): SharedPreferences.Editor = EditorImpl()

    private inner class EditorImpl : SharedPreferences.Editor {
        private val changes = mutableMapOf<String, Any?>()
        private val removes = mutableSetOf<String>()
        private var clear = false

        override fun putString(key: String, value: String?): SharedPreferences.Editor = synchronized(this) {
            if (value == null) { removes.add(key); changes.remove(key) } else { changes[key] = value; removes.remove(key) }
            this
        }
        override fun putStringSet(key: String, values: Set<String>?): SharedPreferences.Editor = synchronized(this) {
            if (values == null) { removes.add(key); changes.remove(key) } else { changes[key] = HashSet(values); removes.remove(key) }
            this
        }
        override fun putInt(key: String, value: Int): SharedPreferences.Editor = synchronized(this) { changes[key] = value; removes.remove(key); this }
        override fun putLong(key: String, value: Long): SharedPreferences.Editor = synchronized(this) { changes[key] = value; removes.remove(key); this }
        override fun putFloat(key: String, value: Float): SharedPreferences.Editor = synchronized(this) { changes[key] = value; removes.remove(key); this }
        override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = synchronized(this) { changes[key] = value; removes.remove(key); this }
        override fun remove(key: String): SharedPreferences.Editor = synchronized(this) { removes.add(key); changes.remove(key); this }
        override fun clear(): SharedPreferences.Editor = synchronized(this) { clear = true; changes.clear(); removes.clear(); this }

        override fun commit(): Boolean {
            apply()
            return true
        }

        override fun apply() {
            val shouldClear: Boolean
            val removesSnapshot: List<String>
            val changesSnapshot: List<Pair<String, Any?>>
            synchronized(this) {
                shouldClear = clear
                removesSnapshot = removes.toList()
                changesSnapshot = changes.entries.map { it.key to it.value }
            }
            synchronized(lock) {
                if (shouldClear) data.clear()
                for (key in removesSnapshot) data.remove(key)
                for ((key, value) in changesSnapshot) data[key] = value
            }
        }
    }
}
