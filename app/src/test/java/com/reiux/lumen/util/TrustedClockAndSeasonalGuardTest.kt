package com.reiux.lumen.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class TrustedClockAndSeasonalGuardTest {

    @After
    fun tearDown() {
        TrustedClock.resetForTesting()
    }

    private fun utcCal(year: Int, month1Based: Int, day: Int, hour: Int = 12): Calendar =
        Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(year, month1Based - 1, day, hour, 0, 0)
        }

    @Test
    fun offlineOrUnverifiedClockFailsClosedForSeasonalAndRecapWindows() {
        TrustedClock.resetForTesting()
        assertNull(TrustedClock.currentVerifiedEpochMs())
        assertEquals(Season.NONE, EasterEggsManager.getCalendarSeason(null))
        assertFalse(EasterEggsManager.isHolidayRecapWindow(null))

        // Anchor from an older boot cannot be reused offline after reboot
        val dec25Ms = utcCal(2026, 12, 25).timeInMillis
        val oldBootAnchor = TrustedTimeAnchor(serverEpochMs = dec25Ms, elapsedRealtimeMs = 10_000L, bootCount = 4)
        assertNull(
            TrustedClock.resolveTrustedEpochMs(
                anchor = oldBootAnchor,
                currentElapsedMs = 12_000L,
                currentBootCount = 5,
                wallClockMs = dec25Ms
            )
        )
    }

    @Test
    fun tamperedPhoneClockToHalloweenChristmasOrNewYearIsBlocked() {
        val realMayMs = utcCal(2026, 5, 15).timeInMillis
        val anchor = TrustedTimeAnchor(serverEpochMs = realMayMs, elapsedRealtimeMs = 5_000L, bootCount = 2)

        for (spoofed in listOf(
            utcCal(2026, 10, 31).timeInMillis,
            utcCal(2026, 12, 25).timeInMillis,
            utcCal(2026, 12, 31).timeInMillis,
            utcCal(2027, 1, 1).timeInMillis
        )) {
            val verified = TrustedClock.resolveTrustedEpochMs(
                anchor = anchor,
                currentElapsedMs = 65_000L,
                currentBootCount = 2,
                wallClockMs = spoofed
            )
            assertNull("Spoofed phone date must be rejected", verified)
        }

        // Small forward bump (e.g. Dec 19 23:00 -> Dec 20 01:00) still evaluates server-anchored Dec 19!
        val dec19LateMs = utcCal(2026, 12, 19, hour = 23).timeInMillis
        val dec20EarlyMs = utcCal(2026, 12, 20, hour = 1).timeInMillis
        val dec19Anchor = TrustedTimeAnchor(serverEpochMs = dec19LateMs, elapsedRealtimeMs = 1_000L, bootCount = 2)
        val verifiedMs = TrustedClock.resolveTrustedEpochMs(
            anchor = dec19Anchor,
            currentElapsedMs = 1_500L,
            currentBootCount = 2,
            wallClockMs = dec20EarlyMs
        )
        assertNotNull(verifiedMs)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = verifiedMs!! }
        assertEquals(Season.NONE, EasterEggsManager.getCalendarSeason(cal))
        assertFalse(EasterEggsManager.isHolidayRecapWindow(cal))
    }

    @Test
    fun recapWindowAlignsWithChristmasStartAndAutoIncrementsYearEveryYear() {
        // Dec 19 -> hidden; Dec 20 (Christmas theme starts) -> visible with current year; Jan 3 -> previous year; Jan 4 -> hidden
        for (year in listOf(2026, 2027, 2028, 2030)) {
            val dec19 = utcCal(year, 12, 19)
            val dec20 = utcCal(year, 12, 20)
            val dec25 = utcCal(year, 12, 25)
            val jan2Next = utcCal(year + 1, 1, 2)
            val jan3Next = utcCal(year + 1, 1, 3)
            val jan4Next = utcCal(year + 1, 1, 4)

            assertEquals(Season.NONE, EasterEggsManager.getCalendarSeason(dec19))
            assertFalse(EasterEggsManager.isHolidayRecapWindow(dec19))

            assertEquals(Season.CHRISTMAS, EasterEggsManager.getCalendarSeason(dec20))
            assertTrue(EasterEggsManager.isHolidayRecapWindow(dec20))
            assertEquals(year, EasterEggsManager.recapYearForCalendar(dec20))

            assertEquals(Season.CHRISTMAS, EasterEggsManager.getCalendarSeason(dec25))
            assertTrue(EasterEggsManager.isHolidayRecapWindow(dec25))
            assertEquals(year, EasterEggsManager.recapYearForCalendar(dec25))

            assertEquals(Season.NEW_YEAR, EasterEggsManager.getCalendarSeason(jan2Next))
            assertTrue(EasterEggsManager.isHolidayRecapWindow(jan2Next))
            assertEquals(year, EasterEggsManager.recapYearForCalendar(jan2Next))

            assertTrue(EasterEggsManager.isHolidayRecapWindow(jan3Next))
            assertEquals(year, EasterEggsManager.recapYearForCalendar(jan3Next))

            assertFalse(EasterEggsManager.isHolidayRecapWindow(jan4Next))
        }
    }

    @Test
    fun httpDateHeaderParserAcceptsValidRfc1123AndRejectsGarbageOrPre2024() {
        val parsed = TrustedClock.parseHttpDateMillis("Fri, 25 Dec 2026 06:00:00 GMT")
        assertNotNull(parsed)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = parsed!! }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.DECEMBER, cal.get(Calendar.MONTH))
        assertEquals(25, cal.get(Calendar.DAY_OF_MONTH))

        assertNull(TrustedClock.parseHttpDateMillis("Thu, 01 Jan 1970 00:00:00 GMT"))
        assertNull(TrustedClock.parseHttpDateMillis("not-a-date"))
        assertNull(TrustedClock.parseHttpDateMillis(null))
    }

    @Test
    fun recapEligibilityRequiresBackupRecordedBeforeDecember20() {
        val utc = TimeZone.getTimeZone("UTC")
        val dec19Sec = utcCal(2026, 12, 19, hour = 23).timeInMillis / 1000L
        val dec20Sec = utcCal(2026, 12, 20, hour = 0).timeInMillis / 1000L
        val dec25Sec = utcCal(2026, 12, 25, hour = 8).timeInMillis / 1000L

        assertFalse(com.reiux.lumen.data.repository.isTimestampBeforeRecapCutoff(0L, 2026, utc))
        assertTrue(com.reiux.lumen.data.repository.isTimestampBeforeRecapCutoff(dec19Sec, 2026, utc))
        assertFalse(com.reiux.lumen.data.repository.isTimestampBeforeRecapCutoff(dec20Sec, 2026, utc))
        assertFalse(com.reiux.lumen.data.repository.isTimestampBeforeRecapCutoff(dec25Sec, 2026, utc))
        // A December 25, 2026 backup DOES qualify the user for next year's 2027 recap
        assertTrue(com.reiux.lumen.data.repository.isTimestampBeforeRecapCutoff(dec25Sec, 2027, utc))
    }

    @Test
    fun ambientSeasonalOverlayFollowsAppliedThemeAndDoesNotClashWithMatrixOrPrism() {
        // Unlocked seasonal themes carry their signature atmosphere year-round (off-season)
        assertEquals(Season.CHRISTMAS, resolveAmbientOverlaySeason("Christmas", "NONE", Season.NONE))
        assertEquals(Season.HALLOWEEN, resolveAmbientOverlaySeason("Spooky", "NONE", Season.NONE))
        assertEquals(Season.NEW_YEAR, resolveAmbientOverlaySeason("New Year", "NONE", Season.NONE))

        // Non-Dynamic bespoke/solid themes suppress calendar holiday overlays so snow never clashes over Matrix/Prism
        for (preset in listOf("Matrix", "Prism", "Blue", "Green", "Coral", "Purple")) {
            assertEquals(Season.NONE, resolveAmbientOverlaySeason(preset, "NONE", Season.CHRISTMAS))
            assertEquals(Season.NONE, resolveAmbientOverlaySeason(preset, "NONE", Season.HALLOWEEN))
            assertEquals(Season.NONE, resolveAmbientOverlaySeason(preset, "NONE", Season.NEW_YEAR))
        }

        // Dynamic theme follows the verified calendar season
        assertEquals(Season.CHRISTMAS, resolveAmbientOverlaySeason("Dynamic", "NONE", Season.CHRISTMAS))
        assertEquals(Season.NONE, resolveAmbientOverlaySeason("Dynamic", "NONE", Season.NONE))

        // Debug forcedSeason overrides any preset for previewing
        assertEquals(Season.HALLOWEEN, resolveAmbientOverlaySeason("Matrix", "HALLOWEEN", Season.NONE))
        assertEquals(Season.NEW_YEAR, resolveAmbientOverlaySeason("Prism", "NEW_YEAR", Season.CHRISTMAS))

        // Preset names map cleanly for SeasonalUnlockOverlay "Apply theme"
        assertEquals("Spooky", presetNameForSeason(Season.HALLOWEEN))
        assertEquals("Christmas", presetNameForSeason(Season.CHRISTMAS))
        assertEquals("New Year", presetNameForSeason(Season.NEW_YEAR))
        assertNull(presetNameForSeason(Season.NONE))
    }
}
