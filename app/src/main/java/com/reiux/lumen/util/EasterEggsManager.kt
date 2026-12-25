package com.reiux.lumen.util

import android.content.Context
import android.widget.Toast
import com.reiux.lumen.R
import com.reiux.lumen.data.repository.SettingsRepository
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class Season {
    NONE,
    HALLOWEEN,
    CHRISTMAS,
    NEW_YEAR
}

object EasterEggsManager {

    private fun resolveSettingsRepo(context: Context): SettingsRepository {
        return (context.applicationContext as? com.reiux.lumen.LumenApplication)?.settingsRepository
            ?: SettingsRepository(context.applicationContext ?: context)
    }

    fun resolveActiveSeason(forcedSeasonStr: String): Season {
        return when (forcedSeasonStr.uppercase()) {
            "HALLOWEEN" -> Season.HALLOWEEN
            "CHRISTMAS" -> Season.CHRISTMAS
            "NEW_YEAR" -> Season.NEW_YEAR
            "NONE" -> getCalendarSeason()
            else -> getCalendarSeason()
        }
    }

    internal fun getCalendarSeason(cal: Calendar? = TrustedClock.verifiedCalendar()): Season {
        if (cal == null) return Season.NONE
        val month = cal.get(Calendar.MONTH) + 1 // 1-based month (Calendar.MONTH is 0-based)
        val day = cal.get(Calendar.DAY_OF_MONTH)

        return when {
            month == 10 && day in 24..31 -> Season.HALLOWEEN
            month == 12 && day in 20..26 -> Season.CHRISTMAS
            (month == 12 && day == 31) || (month == 1 && day in 1..2) -> Season.NEW_YEAR
            else -> Season.NONE
        }
    }

    /**
     * Holiday recap & event-album window: starts Dec 20 (same day as Christmas theme)
     * through Jan 3 inclusive; auto-hides starting Jan 4.
     * Fails closed when [cal] is null (unverified or tampered device clock).
     */
    fun isHolidayRecapWindow(cal: Calendar? = TrustedClock.verifiedCalendar()): Boolean {
        if (cal == null) return false
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        return (month == 12 && day >= 20) || (month == 1 && day <= 3)
    }

    /**
     * Automatically tracks the recap year without hardcoding:
     * Dec 20–31 shows that year (e.g. 2026, then 2027 next Dec 20);
     * Jan 1–3 summarizes the year that just ended (year - 1).
     */
    fun recapYearForCalendar(cal: Calendar? = TrustedClock.verifiedCalendar()): Int {
        val effective = cal ?: Calendar.getInstance()
        val year = effective.get(Calendar.YEAR)
        return if (effective.get(Calendar.MONTH) == Calendar.JANUARY) year - 1 else year
    }

    fun triggerLightsOffBoldChoice(context: Context, force: Boolean = false) {
        if (force) {
            LumenLogger.i("EasterEgg") { "Triggered 'Bold choice.' Toast (forced)" }
            Toast.makeText(context, context.getString(R.string.toast_bold_choice), Toast.LENGTH_SHORT).show()
            return
        }

        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        if (hour in 0..3) { // 00:00-03:59
            val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val repo = resolveSettingsRepo(context)
            if (repo.getBoldChoiceDate() != todayStr) {
                repo.setBoldChoiceDate(todayStr)
                LumenLogger.i("EasterEgg") { "Triggered 'Bold choice.' Toast for late night switch to light theme" }
                Toast.makeText(context, context.getString(R.string.toast_bold_choice), Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun getCompletionTitle(context: Context, force: Boolean = false, forcedIndex: Int? = null): String {
        val puns = listOf(
            R.string.completion_pun_1,
            R.string.completion_pun_2,
            R.string.completion_pun_3,
            R.string.completion_pun_4,
            R.string.completion_pun_5
        )

        if (force || kotlin.random.Random.nextInt(20) == 0) {
            val index = forcedIndex ?: kotlin.random.Random.nextInt(puns.size)
            val resId = puns[index.coerceIn(0, puns.size - 1)]
            val punText = context.getString(resId)
            LumenLogger.i("EasterEgg") { "Triggered completion pun: '$punText'" }
            return punText
        }
        return context.getString(R.string.completion_default_title)
    }

    fun checkMilestoneToast(context: Context, milestone: Int) {
        val resId = when (milestone) {
            100 -> R.string.toast_milestone_100
            1000 -> R.string.toast_milestone_1000
            10000 -> R.string.toast_milestone_10000
            else -> R.string.toast_milestone_100
        }
        val text = context.getString(resId)
        LumenLogger.i("EasterEgg") { "Triggered milestone $milestone Toast: '$text'" }
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    fun checkLateNightToast(context: Context, force: Boolean = false) {
        if (force) {
            val text = context.getString(R.string.toast_late_night)
            LumenLogger.i("EasterEgg") { "Triggered late night Toast (forced): '$text'" }
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            return
        }

        val cal = Calendar.getInstance()
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        if (hour in 2..4) { // 02:00-04:59
            val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val repo = resolveSettingsRepo(context)
            if (repo.getLateNightDate() != todayStr) {
                repo.setLateNightDate(todayStr)
                val text = context.getString(R.string.toast_late_night)
                LumenLogger.i("EasterEgg") { "Triggered late night Toast: '$text'" }
                Toast.makeText(context, text, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun getEmptyStateSubtitle(context: Context, force: Boolean = false, forcedIndex: Int? = null): String {
        val defaultSubtitle = context.getString(R.string.empty_state_default_subtitle)
        val variants = listOf(
            R.string.empty_state_variant_1,
            R.string.empty_state_variant_2,
            R.string.empty_state_variant_3,
            R.string.empty_state_variant_4,
            R.string.empty_state_variant_5
        )

        if (force || kotlin.random.Random.nextInt(20) == 0) {
            val index = forcedIndex ?: kotlin.random.Random.nextInt(variants.size)
            val resId = variants[index.coerceIn(0, variants.size - 1)]
            val variantText = context.getString(resId)
            LumenLogger.i("EasterEgg") { "Triggered empty state variant: '$variantText'" }
            return variantText
        }

        return defaultSubtitle
    }

    private fun greetingStringRes(season: Season): Int = when (season) {
        Season.HALLOWEEN -> R.string.seasonal_greeting_halloween
        Season.CHRISTMAS -> R.string.seasonal_greeting_christmas
        Season.NEW_YEAR -> R.string.seasonal_greeting_new_year
        Season.NONE -> R.string.seasonal_greeting_halloween
    }

    /**
     * Unlocks the verified seasonal theme permanently and returns the [Season] once per
     * season/year so the UI can present the frosted seasonal unlock overlay.
     * Fails closed when [TrustedClock] is unverified or tampered.
     */
    fun consumeSeasonalUnlockForOverlay(
        context: Context,
        season: Season,
        force: Boolean = false
    ): Season? {
        if (force) return if (season == Season.NONE) Season.CHRISTMAS else season
        if (season == Season.NONE) return null

        val verifiedCal = TrustedClock.verifiedCalendar(context) ?: return null
        if (getCalendarSeason(verifiedCal) != season) return null

        val currentYear = verifiedCal.get(Calendar.YEAR)
        val repo = resolveSettingsRepo(context)
        repo.unlockSeasonalTheme(season.name)
        if (repo.isSeasonalGreetingShown(season.name, currentYear)) return null

        repo.setSeasonalGreetingShown(season.name, currentYear)
        LumenLogger.i("EasterEgg") { "Unlocked seasonal theme overlay for ${season.name} ($currentYear)" }
        return season
    }

    fun checkSeasonalGreeting(context: Context, season: Season, force: Boolean = false) {
        val unlocked = consumeSeasonalUnlockForOverlay(context, season, force = force) ?: return
        val text = context.getString(greetingStringRes(unlocked))
        LumenLogger.i("EasterEgg") { "Triggered seasonal greeting for ${unlocked.name}: '$text'" }
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }
}

/**
 * Ambient seasonal overlays follow the applied seasonal theme year-round,
 * only auto-showing the calendar season when the user is on Dynamic (or Mock forcedSeason).
 * Prevents snow/bats/sparkles from clashing on top of Matrix, Prism, or solid themes.
 */
fun resolveAmbientOverlaySeason(
    colorPreset: String,
    forcedSeason: String,
    calendarSeason: Season
): Season = when {
    forcedSeason.equals("HALLOWEEN", ignoreCase = true) -> Season.HALLOWEEN
    forcedSeason.equals("CHRISTMAS", ignoreCase = true) -> Season.CHRISTMAS
    forcedSeason.equals("NEW_YEAR", ignoreCase = true) -> Season.NEW_YEAR
    colorPreset.equals("Spooky", ignoreCase = true) -> Season.HALLOWEEN
    colorPreset.equals("Christmas", ignoreCase = true) -> Season.CHRISTMAS
    colorPreset.equals("New Year", ignoreCase = true) -> Season.NEW_YEAR
    colorPreset.equals("Dynamic", ignoreCase = true) -> calendarSeason
    else -> Season.NONE
}

fun presetNameForSeason(season: Season): String? = when (season) {
    Season.HALLOWEEN -> "Spooky"
    Season.CHRISTMAS -> "Christmas"
    Season.NEW_YEAR -> "New Year"
    Season.NONE -> null
}
