package com.reiux.lumen.data.repository

import androidx.compose.runtime.Immutable
import com.reiux.lumen.BuildConfig
import com.reiux.lumen.data.model.AlbumTargetMode
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.BackupSettings
import com.reiux.lumen.data.model.FolderMediaFilter
import com.reiux.lumen.data.network.GoogleAlbum
import com.reiux.lumen.ui.components.isAllowedBackupFolderPath
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

data class ConfigImportSummary(
    val foldersImported: Int,
    val albumsImported: Int,
    val warnings: List<String> = emptyList()
)

@Immutable
data class ParsedConfigSettings(
    val autoBackupEnabled: Boolean? = null,
    val wifiOnly: Boolean? = null,
    val skipMeteredNetworks: Boolean? = null,
    val chargingOnly: Boolean? = null,
    val minBatteryPercent: Int? = null,
    val quietHoursEnabled: Boolean? = null,
    val quietHoursStartMinute: Int = 23 * 60,
    val quietHoursEndMinute: Int = 6 * 60,
    val storageSaverQuality: Boolean? = null,
    val useQuota: Boolean? = null,
    val uploadThreads: Int? = null,
    val colorPreset: String? = null,
    val notificationsEnabled: Boolean? = null,
    val deleteAfterBackup: Boolean? = null,
    val hardenedMode: Boolean? = null,
    val enableBlurEffects: Boolean? = null,
    val autoSyncAlbums: Boolean? = null,
    val autoCheckUpdates: Boolean? = null
)

@Immutable
data class ConfigImportPreview(
    val settings: ParsedConfigSettings,
    val folders: List<BackupFolder>,
    val albums: List<GoogleAlbum>,
    val warnings: List<String>,
    val requestsGlobalDeleteAfterBackup: Boolean,
    val foldersRequestingDeleteAfterBackup: Int
)

object ConfigPortabilityManager {
    const val CURRENT_SCHEMA_VERSION = 1
    const val MAX_CONFIG_BYTES = 1024 * 1024
    const val MAX_FOLDERS = 100
    const val MAX_ALBUMS = 200
    private const val MAX_STRING_LEN = 512

    fun readBoundedUtf8Stream(input: InputStream, maxBytes: Int = MAX_CONFIG_BYTES): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw IOException("Config file exceeds ${maxBytes / 1024} KB limit")
            }
            out.write(buf, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /**
     * Serializes an explicit allowlist of non-sensitive preferences, folder rules, and saved album links.
     * Never reads or emits OAuth credentials, master tokens, or internal launch tokens.
     */
    fun exportConfigJson(
        settings: BackupSettings,
        recentAlbums: List<GoogleAlbum>,
        exportedAtEpochMs: Long = System.currentTimeMillis()
    ): String {
        val root = JSONObject().apply {
            put("schemaVersion", CURRENT_SCHEMA_VERSION)
            put("exportedAtEpochMs", exportedAtEpochMs)
            put("appVersion", BuildConfig.VERSION_NAME)
            put("settings", serializeSettingsAllowlist(settings))
            put("folders", serializeFoldersAllowlist(settings.folders))
            put("albums", serializeAlbumsAllowlist(recentAlbums))
        }
        return root.toString(2)
    }

    fun parseImportPreview(
        rawJson: String,
        currentSettings: BackupSettings,
        appPrivatePrefixes: Set<String> = emptySet()
    ): Result<ConfigImportPreview> = runCatching {
        require(rawJson.toByteArray(Charsets.UTF_8).size <= MAX_CONFIG_BYTES) {
            "Config file exceeds ${MAX_CONFIG_BYTES / 1024} KB limit"
        }
        val root = JSONObject(rawJson)
        val version = root.optInt("schemaVersion", -1)
        require(version in 1..CURRENT_SCHEMA_VERSION) {
            "Unsupported config schemaVersion=$version (supported: 1..$CURRENT_SCHEMA_VERSION)"
        }

        val warnings = mutableListOf<String>()
        val parsedSettings = root.optJSONObject("settings")?.let {
            parseSettingsJson(it, currentSettings, warnings)
        } ?: ParsedConfigSettings()
        val folders = parseImportedFolders(root.optJSONArray("folders"), appPrivatePrefixes, warnings)
        val albums = parseImportedAlbums(root.optJSONArray("albums"), warnings)

        ConfigImportPreview(
            settings = parsedSettings,
            folders = folders,
            albums = albums,
            warnings = warnings,
            requestsGlobalDeleteAfterBackup = parsedSettings.deleteAfterBackup == true,
            foldersRequestingDeleteAfterBackup = folders.count { it.deleteAfterBackup }
        )
    }

    fun applyImportPreview(
        preview: ConfigImportPreview,
        settingsRepository: SettingsRepository,
        replaceExistingFolders: Boolean = false,
        allowDeleteAfterBackup: Boolean = false
    ): ConfigImportSummary {
        val effectiveHardened = preview.settings.hardenedMode ?: settingsRepository.settings.value.hardenedMode
        val effectiveAllowDelete = allowDeleteAfterBackup && !effectiveHardened
        applyNetworkAndPolicySettings(preview.settings, settingsRepository)
        applyStorageAndUiSettings(preview.settings, settingsRepository, effectiveAllowDelete)

        val safeFolders = preview.folders.map { folder ->
            if (effectiveAllowDelete) folder else folder.copy(deleteAfterBackup = false)
        }
        if (safeFolders.isNotEmpty()) {
            val targetFolders = if (replaceExistingFolders) {
                safeFolders
            } else {
                mergeFolders(settingsRepository.getAllFolders(), safeFolders)
            }
            settingsRepository.saveFolders(targetFolders)
        }

        var albumsApplied = 0
        for (album in preview.albums) {
            val email = album.accountEmail ?: continue
            settingsRepository.saveAlbumMediaKey(email, album.title, album.mediaKey)
            albumsApplied++
        }
        return ConfigImportSummary(
            foldersImported = safeFolders.size,
            albumsImported = albumsApplied,
            warnings = preview.warnings
        )
    }

    fun importConfigJson(
        rawJson: String,
        settingsRepository: SettingsRepository,
        replaceExistingFolders: Boolean = false,
        allowDeleteAfterBackup: Boolean = false,
        appPrivatePrefixes: Set<String> = emptySet()
    ): Result<ConfigImportSummary> = parseImportPreview(
        rawJson = rawJson,
        currentSettings = settingsRepository.settings.value,
        appPrivatePrefixes = appPrivatePrefixes
    ).map { preview ->
        applyImportPreview(preview, settingsRepository, replaceExistingFolders, allowDeleteAfterBackup)
    }

    private fun serializeSettingsAllowlist(s: BackupSettings): JSONObject = JSONObject().apply {
        put("autoBackupEnabled", s.autoBackupEnabled)
        put("wifiOnly", s.wifiOnly)
        put("skipMeteredNetworks", s.skipMeteredNetworks)
        put("chargingOnly", s.chargingOnly)
        put("minBatteryPercent", s.minBatteryPercent)
        put("quietHoursEnabled", s.quietHoursEnabled)
        put("quietHoursStartMinute", s.quietHoursStartMinute)
        put("quietHoursEndMinute", s.quietHoursEndMinute)
        put("quietHoursStartHour", s.quietHoursStartMinute / 60)
        put("quietHoursEndHour", s.quietHoursEndMinute / 60)
        put("storageSaverQuality", s.storageSaverQuality)
        put("useQuota", s.useQuota)
        put("uploadThreads", s.uploadThreads)
        put("colorPreset", s.colorPreset)
        put("notificationsEnabled", s.notificationsEnabled)
        put("deleteAfterBackup", s.deleteAfterBackup)
        put("hardenedMode", s.hardenedMode)
        put("enableBlurEffects", s.enableBlurEffects)
        put("autoSyncAlbums", s.autoSyncAlbums)
        put("autoCheckUpdates", s.autoCheckUpdates)
    }

    private fun serializeFoldersAllowlist(folders: List<BackupFolder>): JSONArray {
        val arr = JSONArray()
        for (f in folders) {
            arr.put(
                JSONObject().apply {
                    put("path", f.path)
                    put("displayName", f.displayName)
                    put("enabled", f.enabled)
                    put("includeSubfolders", f.includeSubfolders)
                    put("targetAlbumMode", f.targetAlbumMode.name)
                    put("deleteAfterBackup", f.deleteAfterBackup)
                    put("mediaFilter", f.mediaFilter.name)
                    put("maxFileSizeMb", f.maxFileSizeMb)
                    f.customAlbumName?.let { put("customAlbumName", it) }
                    f.customAlbumNickname?.let { put("customAlbumNickname", it) }
                    f.accountEmail?.let { put("accountEmail", it) }
                }
            )
        }
        return arr
    }

    private fun serializeAlbumsAllowlist(albums: List<GoogleAlbum>): JSONArray {
        val arr = JSONArray()
        for (a in albums) {
            if (a.mediaKey.isBlank() || a.title.isBlank()) continue
            arr.put(
                JSONObject().apply {
                    put("mediaKey", a.mediaKey)
                    put("title", a.title)
                    a.accountEmail?.let { put("accountEmail", it) }
                }
            )
        }
        return arr
    }

    private fun parseSettingsJson(
        obj: JSONObject,
        currentSettings: BackupSettings,
        warnings: MutableList<String>
    ): ParsedConfigSettings {
        val startMin = readQuietHoursMinute(obj, "quietHoursStartMinute", "quietHoursStartHour", 23)
        val endMin = readQuietHoursMinute(obj, "quietHoursEndMinute", "quietHoursEndHour", 6)
        val requestedPreset = resolveRequestedColorPreset(obj, currentSettings, warnings)
        return ParsedConfigSettings(
            autoBackupEnabled = obj.optBooleanOrNull("autoBackupEnabled"),
            wifiOnly = obj.optBooleanOrNull("wifiOnly"),
            skipMeteredNetworks = obj.optBooleanOrNull("skipMeteredNetworks"),
            chargingOnly = obj.optBooleanOrNull("chargingOnly"),
            minBatteryPercent = obj.optIntOrNull("minBatteryPercent"),
            quietHoursEnabled = obj.optBooleanOrNull("quietHoursEnabled"),
            quietHoursStartMinute = startMin,
            quietHoursEndMinute = endMin,
            storageSaverQuality = obj.optBooleanOrNull("storageSaverQuality"),
            useQuota = obj.optBooleanOrNull("useQuota"),
            uploadThreads = obj.optIntOrNull("uploadThreads"),
            colorPreset = requestedPreset,
            notificationsEnabled = obj.optBooleanOrNull("notificationsEnabled"),
            deleteAfterBackup = obj.optBooleanOrNull("deleteAfterBackup"),
            hardenedMode = obj.optBooleanOrNull("hardenedMode"),
            enableBlurEffects = obj.optBooleanOrNull("enableBlurEffects"),
            autoSyncAlbums = obj.optBooleanOrNull("autoSyncAlbums"),
            autoCheckUpdates = obj.optBooleanOrNull("autoCheckUpdates")
        )
    }

    private fun parseImportedFolders(
        array: JSONArray?,
        appPrivatePrefixes: Set<String>,
        warnings: MutableList<String>
    ): List<BackupFolder> {
        if (array == null) return emptyList()
        val limit = minOf(array.length(), MAX_FOLDERS)
        if (array.length() > MAX_FOLDERS) warnings.add("Truncated folders to $MAX_FOLDERS entries")
        val seenKeys = HashSet<String>()
        val result = mutableListOf<BackupFolder>()
        for (i in 0 until limit) {
            val obj = array.optJSONObject(i) ?: continue
            val path = obj.optString("path", "").trim()
            val name = obj.optString("displayName", "").trim().take(MAX_STRING_LEN)
            if (!isSafeImportFolderPath(path, appPrivatePrefixes) || name.isEmpty()) {
                warnings.add("Skipped invalid or restricted folder entry #$i")
                continue
            }
            val accountEmail = obj.optString("accountEmail", "").trim().take(MAX_STRING_LEN).ifEmpty { null }
            val dedupKey = "${SettingsRepository.normalizeFolderPath(path)}|${accountEmail?.lowercase().orEmpty()}"
            if (!seenKeys.add(dedupKey)) continue
            result.add(buildFolderFromJson(obj, path, name, accountEmail))
        }
        return result
    }

    internal fun isSafeImportFolderPath(path: String, appPrivatePrefixes: Set<String> = emptySet()): Boolean {
        if (path.isEmpty() || path.length > MAX_STRING_LEN) return false
        if (path.contains('\u0000') || path.contains("..") || !path.startsWith("/")) return false
        val clean = path.replace('\\', '/').lowercase()
        if (clean == "/data" || clean.startsWith("/data/")) return false
        if (appPrivatePrefixes.any { prefix ->
                val p = prefix.replace('\\', '/').trimEnd('/').lowercase()
                p.isNotEmpty() && (clean == p || clean.startsWith("$p/"))
            }
        ) {
            return false
        }
        return isAllowedBackupFolderPath(path)
    }

    private fun buildFolderFromJson(
        obj: JSONObject,
        path: String,
        displayName: String,
        accountEmail: String?
    ): BackupFolder {
        val mode = try {
            AlbumTargetMode.valueOf(obj.optString("targetAlbumMode", "NONE"))
        } catch (_: Exception) {
            AlbumTargetMode.NONE
        }
        val mediaFilter = try {
            FolderMediaFilter.valueOf(obj.optString("mediaFilter", "ALL"))
        } catch (_: Exception) {
            FolderMediaFilter.ALL
        }
        val rawCustomName = obj.optString("customAlbumName", "").trim().take(MAX_STRING_LEN).ifEmpty { null }
        val safeCustomName = if (rawCustomName != null && rawCustomName.startsWith("AF1Qip") && !SettingsRepository.ALBUM_MEDIA_KEY_REGEX.matches(rawCustomName)) {
            null
        } else {
            rawCustomName
        }
        return BackupFolder(
            path = path,
            displayName = displayName,
            enabled = obj.optBoolean("enabled", true),
            includeSubfolders = obj.optBoolean("includeSubfolders", false),
            targetAlbumMode = mode,
            customAlbumName = safeCustomName,
            customAlbumNickname = obj.optString("customAlbumNickname", "").trim().take(MAX_STRING_LEN).ifEmpty { null },
            accountEmail = accountEmail,
            deleteAfterBackup = obj.optBoolean("deleteAfterBackup", false),
            mediaFilter = mediaFilter,
            maxFileSizeMb = obj.optInt("maxFileSizeMb", 0).coerceIn(0, 10_000)
        )
    }

    private fun parseImportedAlbums(
        array: JSONArray?,
        warnings: MutableList<String>
    ): List<GoogleAlbum> {
        if (array == null) return emptyList()
        val limit = minOf(array.length(), MAX_ALBUMS)
        if (array.length() > MAX_ALBUMS) warnings.add("Truncated albums to $MAX_ALBUMS entries")
        val albums = mutableListOf<GoogleAlbum>()
        for (i in 0 until limit) {
            val obj = array.optJSONObject(i) ?: continue
            val key = obj.optString("mediaKey", "").trim()
            val title = obj.optString("title", "").trim().take(MAX_STRING_LEN)
            val email = obj.optString("accountEmail", "").trim().take(MAX_STRING_LEN)
            if (!SettingsRepository.ALBUM_MEDIA_KEY_REGEX.matches(key) || title.isEmpty() || email.isEmpty()) {
                warnings.add("Skipped invalid album entry #$i")
                continue
            }
            albums.add(GoogleAlbum(mediaKey = key, title = title, accountEmail = email))
        }
        return albums
    }
}

private val BASE_COLOR_PRESET_NAMES = setOf(
    "Dynamic", "Ocean Blue", "Emerald Green", "Sunset Coral", "Royal Purple"
)

private fun mergeFolders(existing: List<BackupFolder>, incoming: List<BackupFolder>): List<BackupFolder> {
    val merged = LinkedHashMap<String, BackupFolder>()
    for (f in existing) merged[folderKey(f)] = f
    for (f in incoming) merged[folderKey(f)] = f
    return merged.values.toList()
}

private fun folderKey(folder: BackupFolder): String =
    "${SettingsRepository.normalizeFolderPath(folder.path)}|${folder.accountEmail?.lowercase().orEmpty()}"

private fun JSONObject.optBooleanOrNull(key: String): Boolean? =
    if (has(key)) optBoolean(key, false) else null

private fun JSONObject.optIntOrNull(key: String): Int? =
    if (has(key)) optInt(key, 0) else null

private fun readQuietHoursMinute(obj: JSONObject, minuteKey: String, legacyHourKey: String, defaultHour: Int): Int {
    val raw = if (obj.has(minuteKey)) {
        obj.optInt(minuteKey, defaultHour * 60)
    } else {
        obj.optInt(legacyHourKey, defaultHour).coerceIn(0, 23) * 60
    }
    return raw.coerceIn(0, 1439)
}

private fun resolveRequestedColorPreset(
    obj: JSONObject,
    current: BackupSettings,
    warnings: MutableList<String>
): String? {
    if (!obj.has("colorPreset")) return null
    val raw = obj.optString("colorPreset", "").trim().take(64)
    val allowed = BASE_COLOR_PRESET_NAMES.any { it.equals(raw, ignoreCase = true) } || when (raw.lowercase()) {
        "prism" -> current.unlockedPrismTheme
        "matrix" -> current.unlockedMatrixTheme
        "spooky" -> current.unlockedSpookyTheme
        "xmas" -> current.unlockedXmasTheme
        "newyr" -> current.unlockedNewYrTheme
        else -> false
    }
    if (!allowed && raw.isNotEmpty()) warnings.add("Ignored locked or unknown theme preset '$raw'")
    return if (allowed) raw else null
}

private fun applyNetworkAndPolicySettings(s: ParsedConfigSettings, repo: SettingsRepository) {
    s.autoBackupEnabled?.let { repo.updateAutoBackup(it) }
    s.wifiOnly?.let { repo.updateWifiOnly(it) }
    s.skipMeteredNetworks?.let { repo.updateSkipMeteredNetworks(it) }
    s.chargingOnly?.let { repo.updateChargingOnly(it) }
    s.minBatteryPercent?.let { repo.updateMinBatteryPercent(it) }
    s.quietHoursEnabled?.let { repo.updateQuietHours(it, s.quietHoursStartMinute, s.quietHoursEndMinute) }
}

private fun applyStorageAndUiSettings(
    s: ParsedConfigSettings,
    repo: SettingsRepository,
    allowDeleteAfterBackup: Boolean
) {
    val useQuota = s.useQuota == true
    s.useQuota?.let { repo.updateUseQuota(it) }
    s.storageSaverQuality?.let { repo.updateStorageSaver(it && !useQuota) }
    s.uploadThreads?.let { repo.updateUploadThreads(it) }
    s.colorPreset?.let { repo.updateColorPreset(it) }
    s.notificationsEnabled?.let { repo.updateNotifications(it) }
    s.hardenedMode?.let { repo.updateHardenedMode(it) }
    if (allowDeleteAfterBackup) s.deleteAfterBackup?.let { repo.updateDeleteAfterBackup(it) }
    s.enableBlurEffects?.let { repo.updateEnableBlurEffects(it) }
    s.autoSyncAlbums?.let { repo.updateAutoSyncAlbums(it) }
    s.autoCheckUpdates?.let { repo.setAutoCheckUpdates(it) }
}
