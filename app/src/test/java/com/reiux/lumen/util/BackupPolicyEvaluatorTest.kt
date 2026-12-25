package com.reiux.lumen.util

import com.reiux.lumen.data.model.BackupFolder
import com.reiux.lumen.data.model.BackupSettings
import com.reiux.lumen.data.model.FolderMediaFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupPolicyEvaluatorTest {

    private val idealSnapshot = DeviceConditionSnapshot(
        isInternetAvailable = true,
        isWifiConnected = true,
        isUnmeteredNetwork = true,
        isCharging = true,
        batteryPercent = 85
    )

    @Test
    fun offlineBlocksBeforeOtherRules() {
        val settings = BackupSettings(wifiOnly = true, skipMeteredNetworks = true, chargingOnly = true)
        val reason = BackupPolicyEvaluator.evaluate(
            settings = settings,
            snapshot = idealSnapshot.copy(isInternetAvailable = false),
            isManualTrigger = false,
            currentMinuteOfDay = 12 * 60
        )
        assertEquals(BackupBlockReason.Offline, reason)
    }

    @Test
    fun skipMeteredNetworksBlocksMeteredWifiHotspot() {
        val settings = BackupSettings(wifiOnly = true, skipMeteredNetworks = true)
        val hotspot = idealSnapshot.copy(isWifiConnected = true, isUnmeteredNetwork = false)
        assertEquals(
            BackupBlockReason.WaitingForUnmetered,
            BackupPolicyEvaluator.evaluate(settings, hotspot, isManualTrigger = false, currentMinuteOfDay = 14 * 60)
        )
        assertNull(
            BackupPolicyEvaluator.evaluate(settings, idealSnapshot, isManualTrigger = false, currentMinuteOfDay = 14 * 60)
        )
    }

    @Test
    fun minBatteryFloorBlocksOnBatteryButAllowsWhileCharging() {
        val settings = BackupSettings(wifiOnly = false, chargingOnly = false, minBatteryPercent = 20)
        val lowOnBattery = idealSnapshot.copy(isCharging = false, batteryPercent = 19)
        assertEquals(
            BackupBlockReason.BatteryTooLow(20),
            BackupPolicyEvaluator.evaluate(settings, lowOnBattery, isManualTrigger = false, currentMinuteOfDay = 12 * 60)
        )

        val lowWhileCharging = lowOnBattery.copy(isCharging = true)
        assertNull(
            BackupPolicyEvaluator.evaluate(settings, lowWhileCharging, isManualTrigger = false, currentMinuteOfDay = 12 * 60)
        )

        val atThreshold = lowOnBattery.copy(batteryPercent = 20)
        assertNull(
            BackupPolicyEvaluator.evaluate(settings, atThreshold, isManualTrigger = false, currentMinuteOfDay = 12 * 60)
        )
    }

    @Test
    fun quietHoursWrapMidnightWithMinutePrecisionAndOnlyBlockBackgroundAutoBackup() {
        val start = 23 * 60 + 30
        val end = 6 * 60 + 15
        assertFalse(BackupPolicyEvaluator.isWithinQuietHours(currentMinuteOfDay = 23 * 60 + 29, startMinute = start, endMinute = end))
        assertTrue(BackupPolicyEvaluator.isWithinQuietHours(currentMinuteOfDay = 23 * 60 + 30, startMinute = start, endMinute = end))
        assertTrue(BackupPolicyEvaluator.isWithinQuietHours(currentMinuteOfDay = 0, startMinute = start, endMinute = end))
        assertTrue(BackupPolicyEvaluator.isWithinQuietHours(currentMinuteOfDay = 6 * 60 + 14, startMinute = start, endMinute = end))
        assertFalse(BackupPolicyEvaluator.isWithinQuietHours(currentMinuteOfDay = 6 * 60 + 15, startMinute = start, endMinute = end))

        // Same-day daytime window (09:15 - 17:45)
        assertTrue(BackupPolicyEvaluator.isWithinQuietHours(currentMinuteOfDay = 10 * 60, startMinute = 9 * 60 + 15, endMinute = 17 * 60 + 45))
        assertFalse(BackupPolicyEvaluator.isWithinQuietHours(currentMinuteOfDay = 17 * 60 + 45, startMinute = 9 * 60 + 15, endMinute = 17 * 60 + 45))

        val settings = BackupSettings(
            wifiOnly = false,
            quietHoursEnabled = true,
            quietHoursStartMinute = start,
            quietHoursEndMinute = end
        )
        assertEquals(
            BackupBlockReason.QuietHours(start, end),
            BackupPolicyEvaluator.evaluate(settings, idealSnapshot, isManualTrigger = false, currentMinuteOfDay = 2 * 60)
        )
        // Manual trigger bypasses quiet hours
        assertNull(
            BackupPolicyEvaluator.evaluate(settings, idealSnapshot, isManualTrigger = true, currentMinuteOfDay = 2 * 60)
        )
    }

    @Test
    fun folderFilterMatcherRespectsMediaTypeAndMaxSize() {
        val photosUnder25 = BackupFolder(
            path = "/sdcard/DCIM/Camera",
            displayName = "Camera",
            mediaFilter = FolderMediaFilter.PHOTOS_ONLY,
            maxFileSizeMb = 25
        )
        assertTrue(FolderFilterMatcher.matches("IMG_001.jpg", 5L * 1024 * 1024, photosUnder25))
        assertTrue(FolderFilterMatcher.matches("IMG_002.HEIC", 25L * 1024 * 1024, photosUnder25))
        assertFalse(FolderFilterMatcher.matches("IMG_BIG.dng", 26L * 1024 * 1024, photosUnder25))
        assertFalse(FolderFilterMatcher.matches("VID_001.mp4", 4L * 1024 * 1024, photosUnder25))

        val videosOnly = BackupFolder(
            path = "/sdcard/Movies",
            displayName = "Movies",
            mediaFilter = FolderMediaFilter.VIDEOS_ONLY,
            maxFileSizeMb = 0
        )
        assertTrue(FolderFilterMatcher.matches("CLIP.MP4", 800L * 1024 * 1024, videosOnly))
        assertFalse(FolderFilterMatcher.matches("PHOTO.png", 1024L, videosOnly))
    }
}
