package com.reiux.lumen.data.repository

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.reiux.lumen.data.model.ActiveAlbumOverride
import com.reiux.lumen.data.model.AlbumTargetMode
import com.reiux.lumen.ui.demo.YearInLumenFixtureMode
import com.reiux.lumen.ui.demo.resolveYearInLumenDebugStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripAlbumAndYearStatsTest {

    private class FakeContext : ContextWrapper(null) {
        private val prefs = mutableMapOf<String, FakeSharedPreferences>()
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
            prefs.getOrPut(name ?: "default") { FakeSharedPreferences() }
        override fun getApplicationContext(): Context = this
    }

    @Test
    fun tripAlbumOverrideRespectsTtlAccountScopeAndManualItemPrecedence() {
        val now = 1_766_600_000_000L
        val active = ActiveAlbumOverride("Christmas 2026", expiresAtEpochMs = now + 86_400_000L, accountEmail = "alice@gmail.com")
        val expired = ActiveAlbumOverride("Old Trip", expiresAtEpochMs = now - 1_000L, accountEmail = "alice@gmail.com")

        assertTrue(active.isActive(now))
        assertFalse(expired.isActive(now))

        // Active override routes auto-backed-up items (targetAlbumMode = NONE) for matching account
        val routed = AlbumSyncCoordinator.resolveTripAlbumOverride(
            itemTargetMode = AlbumTargetMode.NONE,
            accountEmail = "ALICE@gmail.com",
            override = active,
            nowEpochMs = now
        )
        assertNotNull(routed)

        // Different account is not hijacked
        assertNull(
            AlbumSyncCoordinator.resolveTripAlbumOverride(
                itemTargetMode = AlbumTargetMode.NONE,
                accountEmail = "bob@gmail.com",
                override = active,
                nowEpochMs = now
            )
        )

        // Explicit manual item target takes precedence over trip override
        assertNull(
            AlbumSyncCoordinator.resolveTripAlbumOverride(
                itemTargetMode = AlbumTargetMode.CUSTOM_NAME,
                accountEmail = "alice@gmail.com",
                override = active,
                nowEpochMs = now
            )
        )

        // Expired override reverts cleanly with no timer needed
        assertNull(
            AlbumSyncCoordinator.resolveTripAlbumOverride(
                itemTargetMode = AlbumTargetMode.NONE,
                accountEmail = "alice@gmail.com",
                override = expired,
                nowEpochMs = now
            )
        )
    }

    @Test
    fun tripAlbumPersistsAndClearsInSettingsRepository() {
        val ctx = FakeContext()
        val prefs = ctx.getSharedPreferences("trip_test", Context.MODE_PRIVATE)
        val repo = SettingsRepository(ctx, prefs)
        val expires = 1_767_300_000_000L

        repo.setActiveAlbumOverride(ActiveAlbumOverride("Tokyo New Year", expires, "alice@gmail.com"))
        val reloaded = SettingsRepository(ctx, prefs).settings.value.activeAlbumOverride
        assertEquals("Tokyo New Year", reloaded?.albumTitle)
        assertEquals(expires, reloaded?.expiresAtEpochMs)
        assertEquals("alice@gmail.com", reloaded?.accountEmail)

        repo.setActiveAlbumOverride(null)
        assertNull(SettingsRepository(ctx, prefs).settings.value.activeAlbumOverride)
    }

    @Test
    fun yearInLumenDebugFixturesCoverEmptyOneDemoAndWorstCase() {
        val live = BackupStatsSummary(year = 2026, totalItems = 12, totalBytes = 100_000L)
        assertEquals(0, resolveYearInLumenDebugStats(YearInLumenFixtureMode.EMPTY, live).totalItems)
        assertEquals(1, resolveYearInLumenDebugStats(YearInLumenFixtureMode.ONE, live).totalItems)
        assertEquals(4_812, resolveYearInLumenDebugStats(YearInLumenFixtureMode.DEMO, live).totalItems)
        val worst = resolveYearInLumenDebugStats(YearInLumenFixtureMode.WORST_CASE, live)
        assertEquals(999_999, worst.totalItems)
        assertTrue(worst.accountBreakdown.first().accountEmail.length > 50)
    }

    @Test
    fun holidayRecapWindowAutoHidesAfterJan3AndRollsRecapYearInJanuary() {
        fun calOf(year: Int, monthOneBased: Int, day: Int) = java.util.Calendar.getInstance().apply {
            set(year, monthOneBased - 1, day, 12, 0, 0)
        }

        assertFalse(com.reiux.lumen.util.EasterEggsManager.isHolidayRecapWindow(calOf(2026, 12, 19)))
        assertTrue(com.reiux.lumen.util.EasterEggsManager.isHolidayRecapWindow(calOf(2026, 12, 20)))
        assertTrue(com.reiux.lumen.util.EasterEggsManager.isHolidayRecapWindow(calOf(2026, 12, 31)))
        assertTrue(com.reiux.lumen.util.EasterEggsManager.isHolidayRecapWindow(calOf(2027, 1, 3)))
        assertFalse(com.reiux.lumen.util.EasterEggsManager.isHolidayRecapWindow(calOf(2027, 1, 4)))

        assertEquals(2026, com.reiux.lumen.util.EasterEggsManager.recapYearForCalendar(calOf(2026, 12, 25)))
        assertEquals(2026, com.reiux.lumen.util.EasterEggsManager.recapYearForCalendar(calOf(2027, 1, 2)))
    }
}
