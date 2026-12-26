package com.reiux.lumen.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.reiux.lumen.data.model.AccountBlock
import com.reiux.lumen.data.model.ActiveAlbumOverride
import com.reiux.lumen.data.model.AlbumTargetMode
import com.reiux.lumen.data.model.AuthFailureKind
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.BackupSettings
import com.reiux.lumen.data.model.FolderMediaFilter
import com.reiux.lumen.data.model.WhatsNewCatalog
import com.reiux.lumen.util.LumenLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

class SettingsRepository(
    context: Context,
    sharedPreferencesOverride: SharedPreferences? = null
) {
    private val prefs: SharedPreferences = sharedPreferencesOverride ?: context.getSharedPreferences("lumen_settings", Context.MODE_PRIVATE)
    private val prefsLock = Any()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<BackupSettings> = _settings.asStateFlow()

    private val _readWhatsNewIds = MutableStateFlow(loadReadWhatsNewIds())
    val readWhatsNewIds: StateFlow<Set<String>> = _readWhatsNewIds.asStateFlow()

    private fun loadReadWhatsNewIds(): Set<String> = synchronized(prefsLock) {
        prefs.getStringSet(KEY_WHATS_NEW_READ_IDS, null)?.toSet() ?: emptySet()
    }

    private fun loadSettings(): BackupSettings {
        LumenLogger.d("Storage") { "Reading settings from SharedPreferences key='lumen_settings'" }
        val folders = getAllFolders()
        return BackupSettings(
            autoBackupEnabled = prefs.getBoolean(KEY_AUTO_BACKUP, true),
            wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, true),
            skipMeteredNetworks = prefs.getBoolean(KEY_SKIP_METERED_NETWORKS, false),
            chargingOnly = prefs.getBoolean(KEY_CHARGING_ONLY, false),
            minBatteryPercent = prefs.getInt(KEY_MIN_BATTERY_PERCENT, 0).coerceIn(0, 80),
            quietHoursEnabled = prefs.getBoolean(KEY_QUIET_HOURS_ENABLED, false),
            quietHoursStartMinute = loadQuietHoursMinute(KEY_QUIET_HOURS_START_MINUTE, KEY_QUIET_HOURS_START_HOUR, 23 * 60),
            quietHoursEndMinute = loadQuietHoursMinute(KEY_QUIET_HOURS_END_MINUTE, KEY_QUIET_HOURS_END_HOUR, 6 * 60),
            storageSaverQuality = prefs.getBoolean(KEY_STORAGE_SAVER, false),
            useQuota = prefs.getBoolean(KEY_USE_QUOTA, false),
            uploadThreads = prefs.getInt(KEY_UPLOAD_THREADS, 2),
            colorPreset = prefs.getString(KEY_COLOR_PRESET, "Dynamic") ?: "Dynamic",
            notificationsEnabled = prefs.getBoolean(KEY_NOTIFICATIONS, true),
            saveLogsEnabled = if (prefs.getBoolean(KEY_HARDENED_MODE, false)) false else prefs.getBoolean(KEY_SAVE_LOGS, false),
            developerModeUnlocked = prefs.getBoolean(KEY_DEV_MODE, false),
            hasCompletedOnboarding = prefs.getBoolean(KEY_HAS_COMPLETED_ONBOARDING, false),
            hasAcknowledgedAccountRisk = prefs.getBoolean(KEY_HAS_ACKNOWLEDGED_ACCOUNT_RISK, false),
            unlockedPrismTheme = prefs.getBoolean(KEY_UNLOCKED_PRISM, false),
            unlockedMatrixTheme = prefs.getBoolean(KEY_UNLOCKED_MATRIX, false),
            unlockedSpookyTheme = prefs.getBoolean(KEY_UNLOCKED_SPOOKY, false),
            unlockedXmasTheme = prefs.getBoolean(KEY_UNLOCKED_XMAS, false),
            unlockedNewYrTheme = prefs.getBoolean(KEY_UNLOCKED_NEWYR, false),
            forcedSeason = prefs.getString(KEY_FORCED_SEASON, "NONE") ?: "NONE",
            autoCheckUpdates = prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true),
            deleteAfterBackup = if (prefs.getBoolean(KEY_HARDENED_MODE, false)) false else prefs.getBoolean(KEY_DELETE_AFTER_BACKUP, false),
            hardenedMode = prefs.getBoolean(KEY_HARDENED_MODE, false),
            enableBlurEffects = prefs.getBoolean(KEY_ENABLE_BLUR_EFFECTS, true),
            autoSyncAlbums = prefs.getBoolean(KEY_AUTO_SYNC_ALBUMS, true),
            hasShownAccountSwipeNudge = prefs.getBoolean(KEY_HAS_SHOWN_ACCOUNT_SWIPE_NUDGE, false),
            activeAlbumOverride = loadActiveAlbumOverride(),
            folders = folders
        )
    }

    private fun loadQuietHoursMinute(minuteKey: String, legacyHourKey: String, defaultMinute: Int): Int {
        if (prefs.contains(minuteKey)) return prefs.getInt(minuteKey, defaultMinute).coerceIn(0, 1439)
        if (prefs.contains(legacyHourKey)) return (prefs.getInt(legacyHourKey, defaultMinute / 60).coerceIn(0, 23)) * 60
        return defaultMinute
    }

    private fun loadActiveAlbumOverride(): ActiveAlbumOverride? {
        val title = prefs.getString(KEY_TRIP_ALBUM_TITLE, null)?.trim()
        val expiresAt = prefs.getLong(KEY_TRIP_ALBUM_EXPIRES_AT, 0L)
        if (title.isNullOrEmpty() || expiresAt <= 0L) return null
        val email = prefs.getString(KEY_TRIP_ALBUM_ACCOUNT, null)?.trim()?.ifEmpty { null }
        return ActiveAlbumOverride(title, expiresAt, email)
    }

    fun setActiveAlbumOverride(override: ActiveAlbumOverride?) = synchronized(prefsLock) {
        val editor = prefs.edit()
        if (override == null || override.albumTitle.isBlank()) {
            editor.remove(KEY_TRIP_ALBUM_TITLE)
                .remove(KEY_TRIP_ALBUM_EXPIRES_AT)
                .remove(KEY_TRIP_ALBUM_ACCOUNT)
                .apply()
            _settings.update { it.copy(activeAlbumOverride = null) }
        } else {
            val clean = override.copy(albumTitle = override.albumTitle.trim())
            editor.putString(KEY_TRIP_ALBUM_TITLE, clean.albumTitle)
                .putLong(KEY_TRIP_ALBUM_EXPIRES_AT, clean.expiresAtEpochMs)
                .putString(KEY_TRIP_ALBUM_ACCOUNT, clean.accountEmail ?: "")
                .apply()
            _settings.update { it.copy(activeAlbumOverride = clean) }
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) = synchronized(prefsLock) {
        val old = _settings.value.autoCheckUpdates
        prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, enabled).apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_AUTO_CHECK_UPDATES" }
        LumenLogger.i("Settings") { "autoCheckUpdates changed: old=$old -> new=$enabled" }
        _settings.update { it.copy(autoCheckUpdates = enabled) }
    }

    fun updateDeleteAfterBackup(enabled: Boolean) = synchronized(prefsLock) {
        if (enabled && _settings.value.hardenedMode) return
        val old = _settings.value.deleteAfterBackup
        prefs.edit().putBoolean(KEY_DELETE_AFTER_BACKUP, enabled).apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_DELETE_AFTER_BACKUP" }
        LumenLogger.i("Settings") { "deleteAfterBackup changed: old=$old -> new=$enabled" }
        _settings.update { it.copy(deleteAfterBackup = enabled) }
    }

    fun updateHardenedMode(enabled: Boolean) = synchronized(prefsLock) {
        val old = _settings.value.hardenedMode
        val editor = prefs.edit().putBoolean(KEY_HARDENED_MODE, enabled)
        if (enabled) {
            editor.putBoolean(KEY_DELETE_AFTER_BACKUP, false)
            editor.putBoolean(KEY_SAVE_LOGS, false)
        }
        editor.apply()
        com.reiux.lumen.util.HardenedModePolicy.isEnabled = enabled
        LumenLogger.i("Settings") { "hardenedMode changed: old=$old -> new=$enabled" }
        _settings.update {
            if (enabled) {
                it.copy(hardenedMode = true, deleteAfterBackup = false, saveLogsEnabled = false)
            } else {
                it.copy(hardenedMode = false)
            }
        }
    }

    fun updateEnableBlurEffects(enabled: Boolean) = synchronized(prefsLock) {
        val old = _settings.value.enableBlurEffects
        prefs.edit().putBoolean(KEY_ENABLE_BLUR_EFFECTS, enabled).apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_ENABLE_BLUR_EFFECTS" }
        LumenLogger.i("Settings") { "enableBlurEffects changed: old=$old -> new=$enabled" }
        _settings.update { it.copy(enableBlurEffects = enabled) }
    }

    fun updateAutoSyncAlbums(enabled: Boolean) = synchronized(prefsLock) {
        val old = _settings.value.autoSyncAlbums
        prefs.edit().putBoolean(KEY_AUTO_SYNC_ALBUMS, enabled).apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_AUTO_SYNC_ALBUMS" }
        LumenLogger.i("Settings") { "autoSyncAlbums changed: old=$old -> new=$enabled" }
        _settings.update { it.copy(autoSyncAlbums = enabled) }
    }

    fun markAccountSwipeNudgeShown() = synchronized(prefsLock) {
        if (_settings.value.hasShownAccountSwipeNudge) return
        prefs.edit().putBoolean(KEY_HAS_SHOWN_ACCOUNT_SWIPE_NUDGE, true).apply()
        _settings.update { it.copy(hasShownAccountSwipeNudge = true) }
    }

    fun updateDeveloperMode(unlocked: Boolean) = synchronized(prefsLock) {
        val old = _settings.value.developerModeUnlocked
        prefs.edit().putBoolean(KEY_DEV_MODE, unlocked).apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_DEV_MODE" }
        LumenLogger.i("Settings") { "developerModeUnlocked changed: old=$old -> new=$unlocked" }
        _settings.update { it.copy(developerModeUnlocked = unlocked) }
    }

    fun updateSaveLogs(enabled: Boolean) = synchronized(prefsLock) {
        if (enabled && _settings.value.hardenedMode) return
        val old = _settings.value.saveLogsEnabled
        prefs.edit().putBoolean(KEY_SAVE_LOGS, enabled).apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_SAVE_LOGS" }
        LumenLogger.i("Settings") { "saveLogsEnabled changed: old=$old -> new=$enabled" }
        _settings.update { it.copy(saveLogsEnabled = enabled) }
    }

    fun updateAutoBackup(enabled: Boolean) = synchronized(prefsLock) {
        val old = _settings.value.autoBackupEnabled
        prefs.edit().putBoolean(KEY_AUTO_BACKUP, enabled).apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_AUTO_BACKUP" }
        LumenLogger.i("Settings") { "autoBackupEnabled changed: old=$old -> new=$enabled" }
        _settings.update { it.copy(autoBackupEnabled = enabled) }
    }

    fun updateWifiOnly(enabled: Boolean) = synchronized(prefsLock) {
        val old = _settings.value.wifiOnly
        prefs.edit().putBoolean(KEY_WIFI_ONLY, enabled).apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_WIFI_ONLY" }
        LumenLogger.i("Settings") { "wifiOnly changed: old=$old -> new=$enabled" }
        _settings.update { it.copy(wifiOnly = enabled) }
    }

    fun updateChargingOnly(enabled: Boolean) = synchronized(prefsLock) {
        val old = _settings.value.chargingOnly
        prefs.edit().putBoolean(KEY_CHARGING_ONLY, enabled).apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_CHARGING_ONLY" }
        LumenLogger.i("Settings") { "chargingOnly changed: old=$old -> new=$enabled" }
        _settings.update { it.copy(chargingOnly = enabled) }
    }

    fun updateSkipMeteredNetworks(enabled: Boolean) = synchronized(prefsLock) {
        val old = _settings.value.skipMeteredNetworks
        prefs.edit().putBoolean(KEY_SKIP_METERED_NETWORKS, enabled).apply()
        LumenLogger.i("Settings") { "skipMeteredNetworks changed: old=$old -> new=$enabled" }
        _settings.update { it.copy(skipMeteredNetworks = enabled) }
    }

    fun updateMinBatteryPercent(percent: Int) = synchronized(prefsLock) {
        val safe = percent.coerceIn(0, 80)
        val old = _settings.value.minBatteryPercent
        prefs.edit().putInt(KEY_MIN_BATTERY_PERCENT, safe).apply()
        LumenLogger.i("Settings") { "minBatteryPercent changed: old=$old -> new=$safe" }
        _settings.update { it.copy(minBatteryPercent = safe) }
    }

    fun updateQuietHours(
        enabled: Boolean,
        startMinute: Int = _settings.value.quietHoursStartMinute,
        endMinute: Int = _settings.value.quietHoursEndMinute
    ) = synchronized(prefsLock) {
        val safeStart = startMinute.coerceIn(0, 1439)
        val safeEnd = endMinute.coerceIn(0, 1439)
        prefs.edit()
            .putBoolean(KEY_QUIET_HOURS_ENABLED, enabled)
            .putInt(KEY_QUIET_HOURS_START_MINUTE, safeStart)
            .putInt(KEY_QUIET_HOURS_END_MINUTE, safeEnd)
            .putInt(KEY_QUIET_HOURS_START_HOUR, safeStart / 60)
            .putInt(KEY_QUIET_HOURS_END_HOUR, safeEnd / 60)
            .apply()
        LumenLogger.i("Settings") { "quietHours changed: enabled=$enabled window=$safeStart..$safeEnd" }
        _settings.update {
            it.copy(
                quietHoursEnabled = enabled,
                quietHoursStartMinute = safeStart,
                quietHoursEndMinute = safeEnd
            )
        }
    }

    fun updateStorageSaver(enabled: Boolean) = synchronized(prefsLock) {
        val oldSaver = _settings.value.storageSaverQuality
        val oldQuota = _settings.value.useQuota
        val editor = prefs.edit().putBoolean(KEY_STORAGE_SAVER, enabled)
        var newUseQuota = oldQuota
        if (enabled && newUseQuota) {
            newUseQuota = false
            editor.putBoolean(KEY_USE_QUOTA, false)
            LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_USE_QUOTA value=false (exclusive mutex with storage saver)" }
        }
        editor.apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_STORAGE_SAVER" }
        LumenLogger.i("Settings") { "storageSaver changed: old=$oldSaver -> new=$enabled, useQuota: old=$oldQuota -> new=$newUseQuota" }
        _settings.update {
            it.copy(
                storageSaverQuality = enabled,
                useQuota = newUseQuota
            )
        }
    }

    fun updateUseQuota(enabled: Boolean) = synchronized(prefsLock) {
        val oldQuota = _settings.value.useQuota
        val oldSaver = _settings.value.storageSaverQuality
        val editor = prefs.edit().putBoolean(KEY_USE_QUOTA, enabled)
        var newStorageSaver = oldSaver
        if (enabled && newStorageSaver) {
            newStorageSaver = false
            editor.putBoolean(KEY_STORAGE_SAVER, false)
            LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_STORAGE_SAVER value=false (exclusive mutex with use quota)" }
        }
        editor.apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_USE_QUOTA" }
        LumenLogger.i("Settings") { "useQuota changed: old=$oldQuota -> new=$enabled, storageSaver: old=$oldSaver -> new=$newStorageSaver" }
        _settings.update {
            it.copy(
                useQuota = enabled,
                storageSaverQuality = newStorageSaver
            )
        }
    }

    fun updateUploadThreads(threads: Int) = synchronized(prefsLock) {
        val old = _settings.value.uploadThreads
        val safeThreads = threads.coerceIn(1, 20)
        prefs.edit().putInt(KEY_UPLOAD_THREADS, safeThreads).apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_UPLOAD_THREADS" }
        LumenLogger.i("Settings") { "uploadThreads changed: old=$old -> new=$safeThreads" }
        _settings.update { it.copy(uploadThreads = safeThreads) }
    }

    fun updateColorPreset(preset: String) = synchronized(prefsLock) {
        val old = _settings.value.colorPreset
        prefs.edit().putString(KEY_COLOR_PRESET, preset).apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_COLOR_PRESET" }
        LumenLogger.i("Settings") { "colorPreset changed: old='$old' -> new='$preset'" }
        _settings.update { it.copy(colorPreset = preset) }
    }

    fun updateNotifications(enabled: Boolean) = synchronized(prefsLock) {
        val old = _settings.value.notificationsEnabled
        prefs.edit().putBoolean(KEY_NOTIFICATIONS, enabled).apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_NOTIFICATIONS" }
        LumenLogger.i("Settings") { "notificationsEnabled changed: old=$old -> new=$enabled" }
        _settings.update { it.copy(notificationsEnabled = enabled) }
    }

    fun updateHasCompletedOnboarding(completed: Boolean) = synchronized(prefsLock) {
        val old = _settings.value.hasCompletedOnboarding
        prefs.edit().putBoolean(KEY_HAS_COMPLETED_ONBOARDING, completed).apply()
        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_HAS_COMPLETED_ONBOARDING" }
        LumenLogger.i("Settings") { "hasCompletedOnboarding changed: old=$old -> new=$completed" }
        _settings.update { it.copy(hasCompletedOnboarding = completed) }
    }

    fun updateForcedSeason(season: String) = synchronized(prefsLock) {
        val old = _settings.value.forcedSeason
        val editor = prefs.edit().putString(KEY_FORCED_SEASON, season)

        var unlockedSpooky = _settings.value.unlockedSpookyTheme
        var unlockedXmas = _settings.value.unlockedXmasTheme
        var unlockedNewYr = _settings.value.unlockedNewYrTheme

        when (season.uppercase()) {
            "HALLOWEEN" -> {
                editor.putBoolean(KEY_UNLOCKED_SPOOKY, true)
                unlockedSpooky = true
            }
            "CHRISTMAS" -> {
                editor.putBoolean(KEY_UNLOCKED_XMAS, true)
                unlockedXmas = true
            }
            "NEW_YEAR" -> {
                editor.putBoolean(KEY_UNLOCKED_NEWYR, true)
                unlockedNewYr = true
            }
        }
        editor.apply()

        LumenLogger.d("Storage") { "SharedPreferences write key=$KEY_FORCED_SEASON value=$season" }
        LumenLogger.i("Settings") { "forcedSeason changed: old='$old' -> new='$season'" }
        _settings.update {
            it.copy(
                forcedSeason = season,
                unlockedSpookyTheme = unlockedSpooky,
                unlockedXmasTheme = unlockedXmas,
                unlockedNewYrTheme = unlockedNewYr
            )
        }
    }

    fun getLastSeenDarkState(): Boolean? = synchronized(prefsLock) {
        return if (prefs.contains(KEY_LAST_SEEN_DARK)) {
            prefs.getBoolean(KEY_LAST_SEEN_DARK, false)
        } else null
    }

    fun setLastSeenDarkState(isDark: Boolean) = synchronized(prefsLock) {
        prefs.edit().putBoolean(KEY_LAST_SEEN_DARK, isDark).apply()
    }

    fun getBoldChoiceDate(): String? = synchronized(prefsLock) {
        return prefs.getString(KEY_BOLD_CHOICE_DATE, null)
    }

    fun setBoldChoiceDate(dateStr: String) = synchronized(prefsLock) {
        prefs.edit().putString(KEY_BOLD_CHOICE_DATE, dateStr).apply()
    }

    fun getLifetimeUploads(): Long = synchronized(prefsLock) {
        prefs.getLong(KEY_LIFETIME_UPLOADS, 0L)
    }

    fun recordRealUploads(count: Int): Pair<Long, Int?> = synchronized(prefsLock) {
        val oldTotal = prefs.getLong(KEY_LIFETIME_UPLOADS, 0L)
        val newTotal = oldTotal + count
        val editor = prefs.edit().putLong(KEY_LIFETIME_UPLOADS, newTotal)

        var milestoneTriggered: Int? = null
        if (oldTotal < 100 && newTotal >= 100 && !prefs.getBoolean(KEY_MILESTONE_100_SHOWN, false)) {
            milestoneTriggered = 100
            editor.putBoolean(KEY_MILESTONE_100_SHOWN, true)
        } else if (oldTotal < 1000 && newTotal >= 1000 && !prefs.getBoolean(KEY_MILESTONE_1000_SHOWN, false)) {
            milestoneTriggered = 1000
            editor.putBoolean(KEY_MILESTONE_1000_SHOWN, true)
        } else if (oldTotal < 10000 && newTotal >= 10000 && !prefs.getBoolean(KEY_MILESTONE_10000_SHOWN, false)) {
            milestoneTriggered = 10000
            editor.putBoolean(KEY_MILESTONE_10000_SHOWN, true)
        }
        editor.apply()

        return Pair(newTotal, milestoneTriggered)
    }

    fun getLateNightDate(): String? = synchronized(prefsLock) {
        return prefs.getString(KEY_LATE_NIGHT_DATE, null)
    }

    fun setLateNightDate(dateStr: String) = synchronized(prefsLock) {
        prefs.edit().putString(KEY_LATE_NIGHT_DATE, dateStr).apply()
    }

    fun isSeasonalGreetingShown(seasonName: String, year: Int): Boolean = synchronized(prefsLock) {
        val key = "seasonal_greeting_${seasonName}_$year"
        return prefs.getBoolean(key, false)
    }

    fun setSeasonalGreetingShown(seasonName: String, year: Int) = synchronized(prefsLock) {
        val key = "seasonal_greeting_${seasonName}_$year"
        prefs.edit().putBoolean(key, true).apply()
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val v = optString(key)
        return if (v.isEmpty() || v == "null") null else v
    }

    fun parseFoldersJson(jsonStr: String?): List<BackupFolder>? {
        if (jsonStr.isNullOrEmpty()) return null
        return try {
            val list = mutableListOf<BackupFolder>()
            val array = JSONArray(jsonStr)
            for (i in 0 until array.length()) {
                try {
                    val obj = array.getJSONObject(i)
                    val path = obj.optNullableString("path")?.trim()
                    val displayName = obj.optNullableString("displayName")?.trim()
                    if (path.isNullOrEmpty() || displayName.isNullOrEmpty()) continue

                    val modeStr = obj.optNullableString("targetAlbumMode") ?: "NONE"
                    val mode = try { AlbumTargetMode.valueOf(modeStr) } catch (_: Exception) { AlbumTargetMode.NONE }
                    val customName = obj.optNullableString("customAlbumName")
                    val customNickname = obj.optNullableString("customAlbumNickname")
                    val accountEmail = obj.optNullableString("accountEmail")
                    val isMissingAlbum = obj.optBoolean("isMissingAlbum", false)
                    val deleteAfterBackup = obj.optBoolean("deleteAfterBackup", false)
                    val mediaFilterStr = obj.optNullableString("mediaFilter") ?: "ALL"
                    val mediaFilter = try { FolderMediaFilter.valueOf(mediaFilterStr) } catch (_: Exception) { FolderMediaFilter.ALL }
                    val maxFileSizeMb = obj.optInt("maxFileSizeMb", 0).coerceAtLeast(0)
                    list.add(
                        BackupFolder(
                            path = path,
                            displayName = displayName,
                            enabled = obj.optBoolean("enabled", true),
                            includeSubfolders = obj.optBoolean("includeSubfolders", false),
                            targetAlbumMode = mode,
                            customAlbumName = customName,
                            customAlbumNickname = customNickname,
                            accountEmail = accountEmail,
                            isMissingAlbum = isMissingAlbum,
                            deleteAfterBackup = deleteAfterBackup,
                            mediaFilter = mediaFilter,
                            maxFileSizeMb = maxFileSizeMb
                        )
                    )
                } catch (itemErr: Exception) {
                    LumenLogger.w("Storage") { "Skipping malformed folder entry at index $i: ${itemErr.message}" }
                }
            }
            list
        } catch (_: Exception) {
            null
        }
    }

    fun serializeFoldersJson(folders: List<BackupFolder>): String {
        val array = JSONArray()
        for (f in folders) {
            val obj = JSONObject()
            obj.put("path", f.path)
            obj.put("displayName", f.displayName)
            obj.put("enabled", f.enabled)
            obj.put("includeSubfolders", f.includeSubfolders)
            obj.put("targetAlbumMode", f.targetAlbumMode.name)
            obj.put("isMissingAlbum", f.isMissingAlbum)
            obj.put("deleteAfterBackup", f.deleteAfterBackup)
            obj.put("mediaFilter", f.mediaFilter.name)
            obj.put("maxFileSizeMb", f.maxFileSizeMb)
            if (f.customAlbumName != null) {
                obj.put("customAlbumName", f.customAlbumName)
            }
            if (f.customAlbumNickname != null) {
                obj.put("customAlbumNickname", f.customAlbumNickname)
            }
            if (f.accountEmail != null) {
                obj.put("accountEmail", f.accountEmail)
            }
            array.put(obj)
        }
        return array.toString()
    }

    fun getAllFolders(): List<BackupFolder> = synchronized(prefsLock) {
        val json = prefs.getString(KEY_FOLDERS, null)
        val parsed = parseFoldersJson(json)
        if (parsed != null) return parsed

        return listOf(
            BackupFolder("/sdcard/DCIM/Camera", "Camera Roll", true),
            BackupFolder("/sdcard/Pictures/Screenshots", "Screenshots", false),
            BackupFolder("/sdcard/Pictures", "Pictures", false),
            BackupFolder("/sdcard/Download", "Downloads", false)
        )
    }

    fun saveFolders(folders: List<BackupFolder>) = synchronized(prefsLock) {
        val json = serializeFoldersJson(folders)
        prefs.edit().putString(KEY_FOLDERS, json).apply()
        _settings.update { it.copy(folders = folders) }
    }

    private fun matchesAccount(email1: String?, email2: String?): Boolean {
        if (email1.isNullOrBlank() && email2.isNullOrBlank()) return true
        if (email1.isNullOrBlank() || email2.isNullOrBlank()) return false
        return email1.equals(email2, ignoreCase = true)
    }

    private fun matchesFolderPath(path1: String, path2: String): Boolean {
        return Companion.matchesFolderPath(path1, path2)
    }

    fun toggleFolder(path: String, enabled: Boolean) = toggleFolder(path, null, enabled)
    fun toggleFolder(path: String, accountEmail: String?, enabled: Boolean) = synchronized(prefsLock) {
        val current = getAllFolders()
        val updated = current.map {
            val matches = if (accountEmail.isNullOrBlank()) {
                matchesFolderPath(it.path, path)
            } else {
                matchesFolderPath(it.path, path) && matchesAccount(it.accountEmail, accountEmail)
            }
            if (matches) it.copy(enabled = enabled) else it
        }
        saveFolders(updated)
    }

    @JvmOverloads
    fun addFolder(folder: BackupFolder, previousAccountEmail: String? = null) = synchronized(prefsLock) {
        val current = getAllFolders().toMutableList()
        if (previousAccountEmail != null && !matchesAccount(previousAccountEmail, folder.accountEmail)) {
            current.removeAll {
                matchesFolderPath(it.path, folder.path) && matchesAccount(it.accountEmail, previousAccountEmail)
            }
        }
        val index = current.indexOfFirst {
            matchesFolderPath(it.path, folder.path) && matchesAccount(it.accountEmail, folder.accountEmail)
        }
        if (index >= 0) {
            current[index] = folder
        } else {
            current.add(folder)
        }
        saveFolders(current)
    }

    fun removeFolder(path: String) = removeFolder(path, null)
    fun removeFolder(path: String, accountEmail: String?) = synchronized(prefsLock) {
        val current = getAllFolders()
        val updated = current.filterNot {
            matchesFolderPath(it.path, path) && matchesAccount(it.accountEmail, accountEmail)
        }
        saveFolders(updated)
    }

    fun setIncludeSubfolders(path: String, includeSubfolders: Boolean) = setIncludeSubfolders(path, null, includeSubfolders)
    fun setIncludeSubfolders(path: String, accountEmail: String?, includeSubfolders: Boolean) = synchronized(prefsLock) {
        val current = getAllFolders()
        val updated = current.map {
            if (matchesFolderPath(it.path, path) && matchesAccount(it.accountEmail, accountEmail)) it.copy(includeSubfolders = includeSubfolders) else it
        }
        saveFolders(updated)
    }

    fun setFolderDeleteAfterBackup(path: String, accountEmail: String?, deleteAfterBackup: Boolean) = synchronized(prefsLock) {
        val current = getAllFolders()
        val updated = current.map {
            if (matchesFolderPath(it.path, path) && matchesAccount(it.accountEmail, accountEmail)) {
                it.copy(deleteAfterBackup = deleteAfterBackup)
            } else it
        }
        saveFolders(updated)
    }

    fun getFoldersForAccount(email: String?): List<BackupFolder> = synchronized(prefsLock) {
        val all = getAllFolders()
        if (email.isNullOrBlank()) {
            return all.filter { it.accountEmail.isNullOrBlank() }
        }
        return all.filter { it.accountEmail.isNullOrBlank() || it.accountEmail.equals(email, ignoreCase = true) }
    }

    fun saveFoldersForAccount(email: String?, folders: List<BackupFolder>) = synchronized(prefsLock) {
        val all = getAllFolders().toMutableList()
        if (!email.isNullOrBlank()) {
            all.removeAll { !it.accountEmail.isNullOrBlank() && it.accountEmail.equals(email, ignoreCase = true) }
            val formatted = folders.map { if (it.accountEmail.isNullOrBlank()) it.copy(accountEmail = email) else it }
            all.addAll(formatted)
        } else {
            all.removeAll { it.accountEmail.isNullOrBlank() }
            all.addAll(folders)
        }
        saveFolders(all)
    }

    @JvmOverloads
    fun addFolderForAccount(email: String?, folder: BackupFolder, previousAccountEmail: String? = null) = synchronized(prefsLock) {
        val f = if (!email.isNullOrBlank() && folder.accountEmail.isNullOrBlank()) folder.copy(accountEmail = email) else folder
        addFolder(f, previousAccountEmail)
    }

    fun toggleFolderForAccount(email: String?, path: String, enabled: Boolean) = synchronized(prefsLock) {
        val current = getAllFolders()
        val updated = current.map {
            if (matchesFolderPath(it.path, path) && (email.isNullOrBlank() || it.accountEmail.equals(email, ignoreCase = true))) {
                it.copy(enabled = enabled)
            } else it
        }
        saveFolders(updated)
    }

    fun removeFolderForAccount(email: String?, path: String) = synchronized(prefsLock) {
        val current = getAllFolders()
        val updated = current.filterNot {
            matchesFolderPath(it.path, path) && (email.isNullOrBlank() || it.accountEmail.equals(email, ignoreCase = true))
        }
        saveFolders(updated)
    }

    fun setIncludeSubfoldersForAccount(email: String?, path: String, includeSubfolders: Boolean) = synchronized(prefsLock) {
        val current = getAllFolders()
        val updated = current.map {
            if (matchesFolderPath(it.path, path) && (email.isNullOrBlank() || it.accountEmail.equals(email, ignoreCase = true))) {
                it.copy(includeSubfolders = includeSubfolders)
            } else it
        }
        saveFolders(updated)
    }

    @JvmOverloads
    fun updateFolderForAccount(email: String?, folder: BackupFolder, previousAccountEmail: String? = null) =
        addFolderForAccount(email, folder, previousAccountEmail)

    fun getFolderWatermarkId(email: String?, folderPath: String): Long = synchronized(prefsLock) {
        val emailKey = email?.lowercase()?.trim() ?: "default"
        val normalizedKey = "watermark_id_${emailKey}_${normalizeFolderPath(folderPath).hashCode()}"
        val savedNormalized = prefs.getLong(normalizedKey, 0L)
        if (savedNormalized > 0L) return savedNormalized
        val legacyKey = "watermark_id_${emailKey}_${folderPath.hashCode()}"
        return prefs.getLong(legacyKey, 0L)
    }

    fun saveFolderWatermarkId(email: String?, folderPath: String, watermarkId: Long) = synchronized(prefsLock) {
        val emailKey = email?.lowercase()?.trim() ?: "default"
        val normalizedKey = "watermark_id_${emailKey}_${normalizeFolderPath(folderPath).hashCode()}"
        val legacyKey = "watermark_id_${emailKey}_${folderPath.hashCode()}"
        prefs.edit()
            .putLong(normalizedKey, watermarkId)
            .putLong(legacyKey, watermarkId)
            .apply()
    }

    private val _recentAlbumsFlow = MutableStateFlow<List<com.reiux.lumen.data.network.GoogleAlbum>>(emptyList())
    val recentAlbumsFlow: StateFlow<List<com.reiux.lumen.data.network.GoogleAlbum>> = _recentAlbumsFlow.asStateFlow()

    private fun albumKeyPrefName(cleanEmail: String, albumTitle: String): String {
        return "album_key_${cleanEmail}_${albumTitle.lowercase().trim().replace(Regex("\\s+"), "_")}"
    }

    private fun clearAlbumKeysMatching(cleanEmail: String, titlesOrKeys: Set<String>, editor: SharedPreferences.Editor) {
        val prefix = "album_key_${cleanEmail}_"
        val targetsLower = titlesOrKeys.filter { it.isNotBlank() }.map { it.trim() }
        for (target in targetsLower) {
            editor.remove(albumKeyPrefName(cleanEmail, target))
        }
        for ((prefKey, prefVal) in prefs.all) {
            if (prefKey.startsWith(prefix)) {
                val strVal = prefVal as? String
                if (strVal != null && targetsLower.any { it == strVal || it.equals(strVal, ignoreCase = true) }) {
                    editor.remove(prefKey)
                }
            }
        }
    }

    fun getAlbumMediaKey(email: String, albumTitle: String): String? = synchronized(prefsLock) {
        val cleanEmail = email.lowercase().trim()
        val key = albumKeyPrefName(cleanEmail, albumTitle)
        val saved = prefs.getString(key, null)
        if (saved != null && !ALBUM_MEDIA_KEY_REGEX.matches(saved)) {
            prefs.edit().remove(key).apply()
            return null
        }
        return saved
    }

    @JvmOverloads
    fun saveAlbumMediaKey(
        email: String,
        albumTitle: String,
        mediaKey: String,
        previousAccountEmail: String? = null
    ) = synchronized(prefsLock) {
        if (!previousAccountEmail.isNullOrBlank() && !previousAccountEmail.equals(email, ignoreCase = true)) {
            removeRecentAlbum(previousAccountEmail, mediaKey)
            removeRecentAlbum(previousAccountEmail, albumTitle)
        }

        val cleanEmail = email.lowercase().trim()
        val key = albumKeyPrefName(cleanEmail, albumTitle)
        val isRealMediaKey = ALBUM_MEDIA_KEY_REGEX.matches(mediaKey)
        if (isRealMediaKey) {
            prefs.edit().putString(key, mediaKey).apply()
        } else {
            prefs.edit().remove(key).apply()
        }

        // Also save to recent albums list while preserving isMissing and coexisting title/nickname entries
        val recentsKey = "recent_albums_$cleanEmail"
        val existingJson = prefs.getString(recentsKey, "[]") ?: "[]"
        try {
            val array = JSONArray(existingJson)
            val newList = mutableListOf<com.reiux.lumen.data.network.GoogleAlbum>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val t = obj.optString("title")
                val mk = obj.optString("mediaKey")
                val acc = obj.optNullableString("accountEmail")?.lowercase()?.trim() ?: cleanEmail
                val existingMissing = obj.optBoolean("isMissing", false)
                if (t.isNotEmpty() && mk.isNotEmpty() && !t.equals(albumTitle, ignoreCase = true)) {
                    val resolvedMissing = if (isRealMediaKey && mk == mediaKey) false else existingMissing
                    newList.add(
                        com.reiux.lumen.data.network.GoogleAlbum(
                            mediaKey = mk,
                            title = t,
                            accountEmail = acc,
                            isMissing = resolvedMissing
                        )
                    )
                }
            }
            newList.add(
                0,
                com.reiux.lumen.data.network.GoogleAlbum(
                    mediaKey = mediaKey,
                    title = albumTitle,
                    accountEmail = cleanEmail,
                    isMissing = false
                )
            )
            val newArray = JSONArray()
            newList.take(20).forEach { album ->
                val obj = JSONObject()
                obj.put("title", album.title)
                obj.put("mediaKey", album.mediaKey)
                obj.put("accountEmail", album.accountEmail ?: cleanEmail)
                obj.put("isMissing", album.isMissing)
                newArray.put(obj)
            }
            prefs.edit().putString(recentsKey, newArray.toString()).apply()
            _recentAlbumsFlow.value = getRecentAlbums(cleanEmail)
        } catch (e: Exception) {
            LumenLogger.w("Storage") { "Failed to update recent albums: ${e.message}" }
        }

        if (isRealMediaKey) {
            val currentFolders = getAllFolders()
            var changed = false
            val clearedFolders = currentFolders.map { f ->
                val sameAccount = matchesAccount(f.accountEmail, cleanEmail)
                val matchesAlbum = f.customAlbumName == mediaKey ||
                    f.customAlbumName.equals(albumTitle, ignoreCase = true) ||
                    f.customAlbumNickname.equals(albumTitle, ignoreCase = true) ||
                    (f.targetAlbumMode == AlbumTargetMode.AUTO_FOLDER_NAME && f.displayName.equals(albumTitle, ignoreCase = true))
                if (sameAccount && f.isMissingAlbum && matchesAlbum) {
                    changed = true
                    f.copy(isMissingAlbum = false)
                } else f
            }
            if (changed) {
                saveFolders(clearedFolders)
            }
        }
    }

    fun getRecentAlbums(email: String): List<com.reiux.lumen.data.network.GoogleAlbum> = synchronized(prefsLock) {
        val cleanEmail = email.lowercase().trim()
        val recentsKey = "recent_albums_$cleanEmail"
        val existingJson = prefs.getString(recentsKey, "[]") ?: "[]"
        val list = mutableListOf<com.reiux.lumen.data.network.GoogleAlbum>()
        try {
            val array = JSONArray(existingJson)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val t = obj.optString("title")
                val mk = obj.optString("mediaKey")
                val isMissing = obj.optBoolean("isMissing", false)
                val acc = obj.optNullableString("accountEmail")?.lowercase()?.trim()
                    ?: cleanEmail.ifBlank { null }
                if (t.isNotEmpty() && mk.isNotEmpty()) {
                    list.add(com.reiux.lumen.data.network.GoogleAlbum(mediaKey = mk, title = t, accountEmail = acc, isMissing = isMissing))
                }
            }
        } catch (e: Exception) {
            LumenLogger.w("Storage") { "Failed to parse recent albums: ${e.message}" }
        }
        _recentAlbumsFlow.value = list
        return list
    }

    fun markAlbumMissing(email: String, keyOrTitle: String, missing: Boolean = true) = synchronized(prefsLock) {
        val cleanEmail = email.lowercase().trim()
        val recentsKey = "recent_albums_$cleanEmail"
        val existingJson = prefs.getString(recentsKey, "[]") ?: "[]"
        val matchedIdentifiers = mutableSetOf(keyOrTitle)
        try {
            val array = JSONArray(existingJson)
            val newArray = JSONArray()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val t = obj.optString("title")
                val mk = obj.optString("mediaKey")
                if (t.equals(keyOrTitle, ignoreCase = true) || mk == keyOrTitle) {
                    obj.put("isMissing", missing)
                    if (t.isNotEmpty()) matchedIdentifiers.add(t)
                    if (mk.isNotEmpty()) matchedIdentifiers.add(mk)
                }
                newArray.put(obj)
            }
            val editor = prefs.edit().putString(recentsKey, newArray.toString())
            if (missing) {
                clearAlbumKeysMatching(cleanEmail, matchedIdentifiers, editor)
            }
            editor.apply()
            _recentAlbumsFlow.value = getRecentAlbums(email)
            LumenLogger.i("Storage") { "Marked album '$keyOrTitle' as missing=$missing for $email" }
        } catch (e: Exception) {
            if (missing) {
                val editor = prefs.edit()
                clearAlbumKeysMatching(cleanEmail, matchedIdentifiers, editor)
                editor.apply()
            }
            LumenLogger.w("Storage") { "Failed to mark album as missing: ${e.message}" }
        }

        val currentFolders = getAllFolders()
        var foldersChanged = false
        val updatedFolders = currentFolders.map { f ->
            val sameAccount = matchesAccount(f.accountEmail, cleanEmail)
            val matchesAlbum = matchedIdentifiers.any { id ->
                f.customAlbumName.equals(id, ignoreCase = true) ||
                    f.customAlbumNickname.equals(id, ignoreCase = true) ||
                    (f.targetAlbumMode == AlbumTargetMode.AUTO_FOLDER_NAME && f.displayName.equals(id, ignoreCase = true))
            }
            if (sameAccount && matchesAlbum && f.isMissingAlbum != missing) {
                foldersChanged = true
                f.copy(isMissingAlbum = missing)
            } else f
        }
        if (foldersChanged) {
            saveFolders(updatedFolders)
        }
    }

    fun getAllRecentAlbums(emails: Set<String>): List<com.reiux.lumen.data.network.GoogleAlbum> = synchronized(prefsLock) {
        val targetKeys = emails
            .asSequence()
            .map { it.lowercase().trim() }
            .filter { it.isNotEmpty() }
            .map { "recent_albums_$it" }
            .toSet()
        if (targetKeys.isEmpty()) return emptyList()

        val all = mutableListOf<com.reiux.lumen.data.network.GoogleAlbum>()

        for (k in targetKeys) {
            val emailFromKey = k.removePrefix("recent_albums_").trim()
            val existingJson = prefs.getString(k, "[]") ?: "[]"
            try {
                val array = JSONArray(existingJson)
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val t = obj.optString("title")
                    val mk = obj.optString("mediaKey")
                    val acc = obj.optNullableString("accountEmail")?.lowercase()?.trim()
                        ?: emailFromKey.ifBlank { null }
                    val isMissing = obj.optBoolean("isMissing", false)
                    if (t.isNotEmpty() && mk.isNotEmpty()) {
                        all.add(com.reiux.lumen.data.network.GoogleAlbum(mediaKey = mk, title = t, accountEmail = acc, isMissing = isMissing))
                    }
                }
            } catch (e: Exception) {
                LumenLogger.w("Storage") { "Failed to parse recent albums for key $k: ${e.message}" }
            }
        }
        return all.distinctBy { "${it.accountEmail}:${it.mediaKey}:${it.title.lowercase()}" }
    }

    fun removeRecentAlbum(email: String, keyOrTitle: String) = synchronized(prefsLock) {
        val cleanEmail = email.lowercase().trim()
        val recentsKey = "recent_albums_$cleanEmail"
        val existingJson = prefs.getString(recentsKey, "[]") ?: "[]"
        val removedIdentifiers = mutableSetOf(keyOrTitle)
        try {
            val array = JSONArray(existingJson)
            val newArray = JSONArray()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val t = obj.optString("title")
                val mk = obj.optString("mediaKey")
                if (!t.equals(keyOrTitle, ignoreCase = true) && mk != keyOrTitle) {
                    newArray.put(obj)
                } else {
                    if (t.isNotEmpty()) removedIdentifiers.add(t)
                    if (mk.isNotEmpty()) removedIdentifiers.add(mk)
                }
            }
            val editor = prefs.edit().putString(recentsKey, newArray.toString())
            clearAlbumKeysMatching(cleanEmail, removedIdentifiers, editor)
            editor.apply()
            _recentAlbumsFlow.value = getRecentAlbums(email)
            LumenLogger.i("Storage") { "Removed album '$keyOrTitle' from recent albums for $email" }
        } catch (e: Exception) {
            val editor = prefs.edit()
            clearAlbumKeysMatching(cleanEmail, removedIdentifiers, editor)
            editor.apply()
            LumenLogger.w("Storage") { "Failed to remove album from recents: ${e.message}" }
        }
    }

    fun unlockPrismTheme() = synchronized(prefsLock) {
        prefs.edit().putBoolean(KEY_UNLOCKED_PRISM, true).apply()
        _settings.update { it.copy(unlockedPrismTheme = true) }
        updateColorPreset("Prism")
    }

    fun unlockMatrixTheme() = synchronized(prefsLock) {
        prefs.edit().putBoolean(KEY_UNLOCKED_MATRIX, true).apply()
        _settings.update { it.copy(unlockedMatrixTheme = true) }
        updateColorPreset("Matrix")
    }

    fun unlockSeasonalTheme(seasonName: String) = synchronized(prefsLock) {
        val key = when (seasonName.uppercase()) {
            "HALLOWEEN" -> KEY_UNLOCKED_SPOOKY
            "CHRISTMAS" -> KEY_UNLOCKED_XMAS
            "NEW_YEAR" -> KEY_UNLOCKED_NEWYR
            else -> return
        }
        prefs.edit().putBoolean(key, true).apply()
        _settings.update {
            it.copy(
                unlockedSpookyTheme = prefs.getBoolean(KEY_UNLOCKED_SPOOKY, false),
                unlockedXmasTheme = prefs.getBoolean(KEY_UNLOCKED_XMAS, false),
                unlockedNewYrTheme = prefs.getBoolean(KEY_UNLOCKED_NEWYR, false)
            )
        }
    }

    fun syncDebugPresets() = synchronized(prefsLock) {
        prefs.edit()
            .putBoolean(KEY_UNLOCKED_PRISM, true)
            .putBoolean(KEY_UNLOCKED_MATRIX, true)
            .putBoolean(KEY_UNLOCKED_SPOOKY, true)
            .putBoolean(KEY_UNLOCKED_XMAS, true)
            .putBoolean(KEY_UNLOCKED_NEWYR, true)
            .apply()
        _settings.update {
            it.copy(
                unlockedPrismTheme = true,
                unlockedMatrixTheme = true,
                unlockedSpookyTheme = true,
                unlockedXmasTheme = true,
                unlockedNewYrTheme = true
            )
        }
    }

    fun updateHasAcknowledgedAccountRisk(acknowledged: Boolean) = synchronized(prefsLock) {
        prefs.edit().putBoolean(KEY_HAS_ACKNOWLEDGED_ACCOUNT_RISK, acknowledged).apply()
        LumenLogger.i("Settings") { "hasAcknowledgedAccountRisk changed: $acknowledged" }
        _settings.update { it.copy(hasAcknowledgedAccountRisk = acknowledged) }
    }

    fun getLastUpdateCheckMillis(): Long = synchronized(prefsLock) {
        return prefs.getLong(KEY_LAST_UPDATE_CHECK_MILLIS, 0L)
    }

    fun setLastUpdateCheckMillis(millis: Long) = synchronized(prefsLock) {
        prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_MILLIS, millis).apply()
    }

    fun getLastForegroundUpdateCheckMillis(): Long = synchronized(prefsLock) {
        return prefs.getLong(KEY_LAST_FOREGROUND_UPDATE_CHECK_MILLIS, 0L)
    }

    fun setLastForegroundUpdateCheckMillis(millis: Long) = synchronized(prefsLock) {
        prefs.edit().putLong(KEY_LAST_FOREGROUND_UPDATE_CHECK_MILLIS, millis).apply()
    }

    /** Last release version for which an update notification was posted. */
    fun getLastNotifiedUpdateVersion(): String? = synchronized(prefsLock) {
        return prefs.getString(KEY_LAST_NOTIFIED_UPDATE_VERSION, null)
    }

    fun setLastNotifiedUpdateVersion(version: String) = synchronized(prefsLock) {
        prefs.edit().putString(KEY_LAST_NOTIFIED_UPDATE_VERSION, version).apply()
    }

    fun savePendingUpdateInfo(info: com.reiux.lumen.data.model.UpdateInfo) = synchronized(prefsLock) {
        val cleanSha256 = info.expectedSha256?.trim()?.takeIf { it.isNotEmpty() }
        if (!info.isUpdateAvailable ||
            !UpdateRepository.isValidVersionName(info.versionName) ||
            !UpdateRepository.isAllowedInitialDownloadUrl(info.downloadUrl) ||
            (cleanSha256 != null && !UpdateRepository.isValidSha256Hex(cleanSha256))
        ) {
            prefs.edit().remove(KEY_PENDING_UPDATE_INFO_JSON).apply()
            return
        }
        val obj = JSONObject()
        obj.put("versionName", info.versionName.trim())
        obj.put("releaseNotes", info.releaseNotes)
        obj.put("downloadUrl", info.downloadUrl.trim())
        obj.put("savedAtMillis", System.currentTimeMillis())
        if (cleanSha256 != null) {
            obj.put("expectedSha256", cleanSha256.lowercase(java.util.Locale.US))
        }
        prefs.edit().putString(KEY_PENDING_UPDATE_INFO_JSON, obj.toString()).apply()
    }

    fun getPendingUpdateInfo(): com.reiux.lumen.data.model.UpdateInfo? = synchronized(prefsLock) {
        val raw = prefs.getString(KEY_PENDING_UPDATE_INFO_JSON, null)
        if (raw.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(raw)
            if (obj.has("savedAtMillis") && !obj.isNull("savedAtMillis")) {
                val savedAtMillis = obj.optLong("savedAtMillis", -1L)
                val now = System.currentTimeMillis()
                val maxAgeMillis = 12L * 60 * 60 * 1000
                val maxFutureSkewMillis = 5L * 60 * 1000
                if (savedAtMillis <= 0L || now - savedAtMillis > maxAgeMillis || savedAtMillis - now > maxFutureSkewMillis) {
                    prefs.edit().remove(KEY_PENDING_UPDATE_INFO_JSON).apply()
                    return null
                }
            }
            val versionName = obj.optNullableString("versionName")?.trim().orEmpty()
            val releaseNotes = obj.optNullableString("releaseNotes").orEmpty()
            val downloadUrl = obj.optNullableString("downloadUrl")?.trim().orEmpty()
            val sha256 = obj.optNullableString("expectedSha256")?.trim()?.takeIf { it.isNotEmpty() }
            if (!UpdateRepository.isValidVersionName(versionName) ||
                !UpdateRepository.isAllowedInitialDownloadUrl(downloadUrl) ||
                (sha256 != null && !UpdateRepository.isValidSha256Hex(sha256))
            ) {
                prefs.edit().remove(KEY_PENDING_UPDATE_INFO_JSON).apply()
                null
            } else {
                com.reiux.lumen.data.model.UpdateInfo(
                    versionName = versionName,
                    releaseNotes = releaseNotes,
                    downloadUrl = downloadUrl,
                    isUpdateAvailable = true,
                    expectedSha256 = sha256?.lowercase(java.util.Locale.US)
                )
            }
        } catch (_: Exception) {
            prefs.edit().remove(KEY_PENDING_UPDATE_INFO_JSON).apply()
            null
        }
    }

    fun clearPendingUpdateInfo() = synchronized(prefsLock) {
        prefs.edit().remove(KEY_PENDING_UPDATE_INFO_JSON).apply()
    }

    fun getDismissedUpdateVersion(): String? = synchronized(prefsLock) {
        return prefs.getString(KEY_DISMISSED_UPDATE_VERSION, null)
    }

    fun getDismissedUpdateMillis(): Long = synchronized(prefsLock) {
        return prefs.getLong(KEY_DISMISSED_UPDATE_MILLIS, 0L)
    }

    fun setDismissedUpdate(version: String, millis: Long) = synchronized(prefsLock) {
        prefs.edit()
            .putString(KEY_DISMISSED_UPDATE_VERSION, version)
            .putLong(KEY_DISMISSED_UPDATE_MILLIS, millis)
            .apply()
    }

    fun clearDismissedUpdate() = synchronized(prefsLock) {
        prefs.edit()
            .remove(KEY_DISMISSED_UPDATE_VERSION)
            .remove(KEY_DISMISSED_UPDATE_MILLIS)
            .apply()
    }

    fun getReadWhatsNewIds(): Set<String> = _readWhatsNewIds.value

    fun markWhatsNewItemRead(itemId: String) {
        if (itemId.isBlank()) return
        synchronized(prefsLock) {
            val current = prefs.getStringSet(KEY_WHATS_NEW_READ_IDS, null)
            val updated = HashSet<String>(current ?: emptySet())
            if (updated.add(itemId)) {
                prefs.edit().putStringSet(KEY_WHATS_NEW_READ_IDS, updated).apply()
            }
            _readWhatsNewIds.value = updated.toSet()
        }
    }

    fun markAllWhatsNewRead(itemIds: Collection<String>) {
        if (itemIds.isEmpty()) return
        synchronized(prefsLock) {
            val current = prefs.getStringSet(KEY_WHATS_NEW_READ_IDS, null)
            val updated = HashSet<String>(current ?: emptySet())
            if (updated.addAll(itemIds.filter { it.isNotBlank() })) {
                prefs.edit().putStringSet(KEY_WHATS_NEW_READ_IDS, updated).apply()
            }
            _readWhatsNewIds.value = updated.toSet()
        }
    }

    fun getLastSeenWhatsNewVersion(): String? = synchronized(prefsLock) {
        return prefs.getString(KEY_LAST_SEEN_WHATS_NEW_VERSION, null)
    }

    fun setLastSeenWhatsNewVersion(version: String) = synchronized(prefsLock) {
        val normalized = WhatsNewCatalog.normalizeBaseVersion(version)
        if (normalized.isNotBlank()) {
            prefs.edit().putString(KEY_LAST_SEEN_WHATS_NEW_VERSION, normalized).apply()
        }
    }

    fun getAccountBlock(email: String): AccountBlock? = synchronized(prefsLock) {
        val key = "account_block_${email.lowercase()}"
        val valStr = prefs.getString(key, null) ?: return null
        return try {
            val block = if (valStr.startsWith("{")) {
                val obj = JSONObject(valStr)
                val kindStr = obj.optString("kind", "NONE")
                val kind = AuthFailureKind.valueOf(kindStr)
                val ts = obj.optLong("timestamp", System.currentTimeMillis())
                val retryAfterTs = if (obj.has("retryAfterTimestamp") && !obj.isNull("retryAfterTimestamp")) {
                    obj.getLong("retryAfterTimestamp")
                } else null
                val rawDetail = obj.optNullableString("rawDetail")
                AccountBlock(kind, ts, email, retryAfterTs, rawDetail)
            } else {
                val parts = valStr.split("|")
                val kind = AuthFailureKind.valueOf(parts[0])
                val ts = parts[1].toLong()
                val retryAfterTs = parts.getOrNull(2)?.toLongOrNull()?.let { if (it == -1L) null else it }
                val rawDetail = parts.getOrNull(3)?.ifEmpty { null }
                AccountBlock(kind, ts, email, retryAfterTs, rawDetail)
            }

            if (isBlockExpired(block, System.currentTimeMillis())) {
                clearAccountBlock(email)
                null
            } else {
                block
            }
        } catch (_: Exception) {
            null
        }
    }

    fun cleanStaleAccountBlocks(validAccountEmails: Set<String>) = synchronized(prefsLock) {
        val validNormalized = validAccountEmails.map { it.lowercase() }.toSet()
        val allKeys = prefs.all.keys.toSet()
        for (key in allKeys) {
            if (key.startsWith("account_block_")) {
                val emailInKey = key.removePrefix("account_block_")
                if (emailInKey !in validNormalized) {
                    clearAccountBlock(emailInKey)
                    LumenLogger.i("Settings") { "Removed stale account block for $emailInKey" }
                }
            }
        }
    }

    /**
     * Rebinds any saved folders whose assigned accountEmail no longer exists in [validAccountEmails]
     * (e.g., leftover demo/removed accounts) to [fallbackEmail], deduplicating by normalized path.
     */
    fun rebindOrphanedFolders(validAccountEmails: Set<String>, fallbackEmail: String?): Int = synchronized(prefsLock) {
        val validNormalized = validAccountEmails.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val targetEmail = fallbackEmail?.trim()?.takeIf { it.isNotEmpty() }
        val current = getAllFolders()
        val hasOrphan = current.any { f ->
            val assigned = f.accountEmail?.trim()?.lowercase()
            !assigned.isNullOrEmpty() && assigned !in validNormalized
        }
        if (!hasOrphan) return 0

        val existingForTarget = current
            .filter { matchesAccount(it.accountEmail, targetEmail) }
            .map { normalizeFolderPath(it.path) }
            .toMutableSet()

        var reboundCount = 0
        val updated = mutableListOf<BackupFolder>()
        for (folder in current) {
            val assigned = folder.accountEmail?.trim()?.lowercase()
            if (!assigned.isNullOrEmpty() && assigned !in validNormalized) {
                reboundCount++
                val normPath = normalizeFolderPath(folder.path)
                if (existingForTarget.add(normPath)) {
                    updated.add(folder.copy(accountEmail = targetEmail))
                }
            } else {
                updated.add(folder)
            }
        }
        saveFolders(updated)
        LumenLogger.i("Settings") { "Rebound $reboundCount orphaned folder(s) to active account" }
        reboundCount
    }

    fun setAccountBlock(block: AccountBlock) = synchronized(prefsLock) {
        val key = "account_block_${block.accountEmail.lowercase()}"
        val obj = JSONObject()
        obj.put("kind", block.kind.name)
        obj.put("timestamp", block.timestamp)
        obj.put("accountEmail", block.accountEmail)
        if (block.retryAfterTimestamp != null) obj.put("retryAfterTimestamp", block.retryAfterTimestamp)
        if (block.rawDetail != null) obj.put("rawDetail", block.rawDetail)
        prefs.edit().putString(key, obj.toString()).apply()
        LumenLogger.w("Auth") { "Persisted account block for ${block.accountEmail}: ${block.kind}" }
    }

    fun clearAccountBlock(email: String) = synchronized(prefsLock) {
        val key = "account_block_${email.lowercase()}"
        prefs.edit().remove(key).apply()
        LumenLogger.i("Auth") { "Cleared account block for $email" }
    }

    fun removeAccountData(email: String) = synchronized(prefsLock) {
        val cleanEmail = email.lowercase().trim()
        if (cleanEmail.isEmpty()) return

        val currentFolders = getAllFolders()
        val remainingFolders = currentFolders.filterNot {
            it.accountEmail?.trim()?.equals(cleanEmail, ignoreCase = true) == true
        }
        if (remainingFolders.size != currentFolders.size) {
            saveFolders(remainingFolders)
        }

        val albumPrefix = "album_key_${cleanEmail}_"
        val watermarkPrefix = "watermark_id_${cleanEmail}_"
        val recentsKey = "recent_albums_$cleanEmail"
        val blockKey = "account_block_$cleanEmail"
        val rawLowerBlockKey = "account_block_${email.lowercase()}"

        val editor = prefs.edit()
        for (key in prefs.all.keys.toList()) {
            if (key.startsWith(albumPrefix) ||
                key.startsWith(watermarkPrefix) ||
                key == recentsKey ||
                key == blockKey ||
                key == rawLowerBlockKey
            ) {
                editor.remove(key)
            }
        }
        editor.remove(recentsKey)
        editor.remove(blockKey)
        val activeOverride = _settings.value.activeAlbumOverride
        if (activeOverride != null && activeOverride.accountEmail?.trim()?.equals(cleanEmail, ignoreCase = true) == true) {
            editor.remove(KEY_TRIP_ALBUM_TITLE)
                .remove(KEY_TRIP_ALBUM_EXPIRES_AT)
                .remove(KEY_TRIP_ALBUM_ACCOUNT)
            _settings.update { it.copy(activeAlbumOverride = null) }
        }
        editor.apply()

        _recentAlbumsFlow.value = _recentAlbumsFlow.value.filterNot {
            it.accountEmail?.trim()?.equals(cleanEmail, ignoreCase = true) == true
        }
        LumenLogger.i("Settings") { "Purged persisted settings data for removed account ${LumenLogger.redact(cleanEmail)}" }
    }

    fun getDismissedYearInLumenYear(): Int = synchronized(prefsLock) {
        prefs.getInt(KEY_DISMISSED_YEAR_IN_LUMEN_YEAR, 0)
    }

    fun setDismissedYearInLumenYear(year: Int) = synchronized(prefsLock) {
        prefs.edit().putInt(KEY_DISMISSED_YEAR_IN_LUMEN_YEAR, year).apply()
    }

    fun getOrCreateInternalLaunchToken(): String = synchronized(prefsLock) {
        val existing = prefs.getString(KEY_INTERNAL_LAUNCH_TOKEN, null)
        if (!existing.isNullOrBlank() && existing.length >= 32) {
            return existing
        }
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        val created = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        prefs.edit().putString(KEY_INTERNAL_LAUNCH_TOKEN, created).apply()
        return created
    }

    fun isValidInternalLaunchToken(candidate: String?): Boolean = synchronized(prefsLock) {
        if (candidate.isNullOrBlank()) return false
        val expected = prefs.getString(KEY_INTERNAL_LAUNCH_TOKEN, null)
        if (expected.isNullOrBlank()) return false
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            candidate.toByteArray(Charsets.UTF_8)
        )
    }

    companion object {
        fun normalizeFolderPath(path: String): String {
            val normalized = com.reiux.lumen.util.FolderWatcherManager.normalizeStoragePath(path)
            return when {
                normalized == "/storage/emulated/0" -> ""
                normalized.startsWith("/storage/emulated/0/") -> normalized.removePrefix("/storage/emulated/0/")
                else -> normalized
            }
                .trimEnd('/')
                .lowercase(java.util.Locale.ROOT)
        }

        fun matchesFolderPath(path1: String, path2: String): Boolean {
            if (path1 == path2) return true
            return normalizeFolderPath(path1) == normalizeFolderPath(path2)
        }

        fun isBlockExpired(block: AccountBlock, nowMillis: Long = System.currentTimeMillis()): Boolean {
            if (block.kind == AuthFailureKind.RATE_LIMITED && block.retryAfterTimestamp != null) {
                return nowMillis >= block.retryAfterTimestamp
            }
            return false
        }

        private const val KEY_AUTO_BACKUP = "auto_backup"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_SKIP_METERED_NETWORKS = "skip_metered_networks"
        private const val KEY_CHARGING_ONLY = "charging_only"
        private const val KEY_MIN_BATTERY_PERCENT = "min_battery_percent"
        private const val KEY_QUIET_HOURS_ENABLED = "quiet_hours_enabled"
        private const val KEY_QUIET_HOURS_START_HOUR = "quiet_hours_start_hour"
        private const val KEY_QUIET_HOURS_END_HOUR = "quiet_hours_end_hour"
        private const val KEY_QUIET_HOURS_START_MINUTE = "quiet_hours_start_minute"
        private const val KEY_QUIET_HOURS_END_MINUTE = "quiet_hours_end_minute"
        private const val KEY_STORAGE_SAVER = "storage_saver"
        private const val KEY_USE_QUOTA = "use_quota"
        private const val KEY_UPLOAD_THREADS = "upload_threads"
        private const val KEY_COLOR_PRESET = "color_preset"
        private const val KEY_NOTIFICATIONS = "notifications"
        private const val KEY_SAVE_LOGS = "save_logs"
        private const val KEY_DEV_MODE = "developer_mode_unlocked"
        private const val KEY_HAS_COMPLETED_ONBOARDING = "has_completed_onboarding"
        private const val KEY_HAS_ACKNOWLEDGED_ACCOUNT_RISK = "has_acknowledged_account_risk"
        private const val KEY_UNLOCKED_PRISM = "unlocked_prism_theme"
        private const val KEY_UNLOCKED_MATRIX = "unlocked_matrix_theme"
        private const val KEY_UNLOCKED_SPOOKY = "unlocked_spooky_theme"
        private const val KEY_UNLOCKED_XMAS = "unlocked_xmas_theme"
        private const val KEY_UNLOCKED_NEWYR = "unlocked_newyr_theme"
        private const val KEY_FORCED_SEASON = "forced_season"
        private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
        private const val KEY_DELETE_AFTER_BACKUP = "delete_after_backup"
        private const val KEY_HARDENED_MODE = "hardened_mode"
        private const val KEY_ENABLE_BLUR_EFFECTS = "enable_blur_effects"
        private const val KEY_AUTO_SYNC_ALBUMS = "auto_sync_albums"
        private const val KEY_HAS_SHOWN_ACCOUNT_SWIPE_NUDGE = "has_shown_account_swipe_nudge"
        private const val KEY_LAST_SEEN_DARK = "last_seen_dark"
        private const val KEY_BOLD_CHOICE_DATE = "last_bold_choice_date"
        private const val KEY_LIFETIME_UPLOADS = "lifetime_uploads"
        private const val KEY_MILESTONE_100_SHOWN = "milestone_100_shown"
        private const val KEY_MILESTONE_1000_SHOWN = "milestone_1000_shown"
        private const val KEY_MILESTONE_10000_SHOWN = "milestone_10000_shown"
        private const val KEY_LATE_NIGHT_DATE = "last_late_night_date"
        private const val KEY_LAST_UPDATE_CHECK_MILLIS = "last_update_check_millis"
        private const val KEY_LAST_FOREGROUND_UPDATE_CHECK_MILLIS = "last_foreground_update_check_millis"
        private const val KEY_LAST_NOTIFIED_UPDATE_VERSION = "last_notified_update_version"
        private const val KEY_PENDING_UPDATE_INFO_JSON = "pending_update_info_json"
        private const val KEY_DISMISSED_UPDATE_VERSION = "dismissed_update_version"
        private const val KEY_DISMISSED_UPDATE_MILLIS = "dismissed_update_millis"
        private const val KEY_WHATS_NEW_READ_IDS = "whats_new_read_ids"
        private const val KEY_LAST_SEEN_WHATS_NEW_VERSION = "last_seen_whats_new_version"
        private const val KEY_FOLDERS = "folders"
        private const val KEY_TRIP_ALBUM_TITLE = "trip_album_title"
        private const val KEY_TRIP_ALBUM_EXPIRES_AT = "trip_album_expires_at"
        private const val KEY_TRIP_ALBUM_ACCOUNT = "trip_album_account"
        private const val KEY_DISMISSED_YEAR_IN_LUMEN_YEAR = "dismissed_year_in_lumen_year"

        const val APERTURE_CALIBRATION_THRESHOLD = 10_000L

        internal val ALBUM_MEDIA_KEY_REGEX = Regex("^AF1Qip[A-Za-z0-9_-]{8,128}$")

        fun defaultStarterFolders(): List<BackupFolder> = listOf(
            BackupFolder("/sdcard/DCIM/Camera", "Camera Roll", false),
            BackupFolder("/sdcard/Pictures/Screenshots", "Screenshots", false),
            BackupFolder("/sdcard/Pictures", "Pictures", false),
            BackupFolder("/sdcard/Download", "Downloads", false)
        )
        private const val KEY_INTERNAL_LAUNCH_TOKEN = "internal_launch_token"
    }
}
