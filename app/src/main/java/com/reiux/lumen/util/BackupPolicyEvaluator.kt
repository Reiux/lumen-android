package com.reiux.lumen.util

import android.content.Context
import android.text.format.DateFormat
import com.reiux.lumen.R
import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.BackupSettings
import com.reiux.lumen.data.model.FolderMediaFilter
import java.util.Calendar
import java.util.Locale

data class DeviceConditionSnapshot(
    val isInternetAvailable: Boolean,
    val isWifiConnected: Boolean,
    val isUnmeteredNetwork: Boolean,
    val isCharging: Boolean,
    val batteryPercent: Int
)

sealed class BackupBlockReason {
    object Offline : BackupBlockReason()
    object WaitingForWifi : BackupBlockReason()
    object WaitingForUnmetered : BackupBlockReason()
    object WaitingForCharger : BackupBlockReason()
    data class BatteryTooLow(val minPercent: Int) : BackupBlockReason()
    data class QuietHours(val startMinute: Int, val endMinute: Int) : BackupBlockReason()

    fun toDisplayMessage(context: Context): String = when (this) {
        Offline -> context.getString(R.string.qs_tile_offline)
        WaitingForWifi -> context.getString(R.string.condition_waiting_wifi)
        WaitingForUnmetered -> context.getString(R.string.condition_waiting_unmetered)
        WaitingForCharger -> context.getString(R.string.condition_waiting_charger)
        is BatteryTooLow -> context.getString(R.string.condition_battery_low, minPercent)
        is QuietHours -> context.getString(
            R.string.condition_quiet_hours,
            BackupPolicyEvaluator.formatMinuteOfDay(context, startMinute),
            BackupPolicyEvaluator.formatMinuteOfDay(context, endMinute)
        )
    }
}

object BackupPolicyEvaluator {

    fun isWithinQuietHours(currentMinuteOfDay: Int, startMinute: Int, endMinute: Int): Boolean {
        val m = currentMinuteOfDay.coerceIn(0, 1439)
        val s = startMinute.coerceIn(0, 1439)
        val e = endMinute.coerceIn(0, 1439)
        if (s == e) return false
        return if (s < e) {
            m in s until e
        } else {
            m >= s || m < e
        }
    }

    fun formatMinuteOfDay(context: Context, minuteOfDay: Int): String {
        val clamped = minuteOfDay.coerceIn(0, 1439)
        val hour = clamped / 60
        val minute = clamped % 60
        return try {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
            }
            DateFormat.getTimeFormat(context).format(cal.time)
        } catch (_: Exception) {
            String.format(Locale.US, "%02d:%02d", hour, minute)
        }
    }

    fun evaluate(
        settings: BackupSettings,
        snapshot: DeviceConditionSnapshot,
        isManualTrigger: Boolean,
        currentMinuteOfDay: Int = currentLocalMinuteOfDay()
    ): BackupBlockReason? {
        if (!snapshot.isInternetAvailable) return BackupBlockReason.Offline
        if (settings.wifiOnly && !snapshot.isWifiConnected) return BackupBlockReason.WaitingForWifi
        if (settings.skipMeteredNetworks && !snapshot.isUnmeteredNetwork) {
            return BackupBlockReason.WaitingForUnmetered
        }
        if (settings.chargingOnly && !snapshot.isCharging) return BackupBlockReason.WaitingForCharger
        if (settings.minBatteryPercent > 0 &&
            !snapshot.isCharging &&
            snapshot.batteryPercent in 0 until settings.minBatteryPercent
        ) {
            return BackupBlockReason.BatteryTooLow(settings.minBatteryPercent)
        }
        if (!isManualTrigger &&
            settings.quietHoursEnabled &&
            isWithinQuietHours(currentMinuteOfDay, settings.quietHoursStartMinute, settings.quietHoursEndMinute)
        ) {
            return BackupBlockReason.QuietHours(settings.quietHoursStartMinute, settings.quietHoursEndMinute)
        }
        return null
    }

    private fun currentLocalMinuteOfDay(): Int {
        val cal = Calendar.getInstance()
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }
}

object FolderFilterMatcher {
    private val photoExts = setOf(
        "jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "dng", "raw", "arw", "cr2", "nef", "avif"
    )
    private val videoExts = setOf(
        "mp4", "mkv", "mov", "avi", "3gp", "webm", "m4v", "ts", "mts"
    )

    fun inferMediaType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when {
            ext in photoExts -> "PHOTO"
            ext in videoExts -> "VIDEO"
            else -> "UNKNOWN"
        }
    }

    fun matches(fileName: String, fileSizeBytes: Long, folder: BackupFolder): Boolean {
        if (folder.maxFileSizeMb > 0) {
            val maxBytes = folder.maxFileSizeMb.toLong() * 1024L * 1024L
            if (fileSizeBytes > maxBytes) return false
        }
        return when (folder.mediaFilter) {
            FolderMediaFilter.ALL -> true
            FolderMediaFilter.PHOTOS_ONLY -> inferMediaType(fileName) == "PHOTO"
            FolderMediaFilter.VIDEOS_ONLY -> inferMediaType(fileName) == "VIDEO"
        }
    }
}
