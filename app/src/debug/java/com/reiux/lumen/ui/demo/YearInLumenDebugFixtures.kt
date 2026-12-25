package com.reiux.lumen.ui.demo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.reiux.lumen.data.repository.AccountStatsBreakdown
import com.reiux.lumen.data.repository.BackupStatsSummary
import com.reiux.lumen.ui.components.ExpressiveFilterChip

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun YearInLumenDebugFixtureBar(
    selectedMode: YearInLumenFixtureMode,
    onSelectMode: (YearInLumenFixtureMode) -> Unit,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        YearInLumenFixtureMode.entries.forEach { mode ->
            ExpressiveFilterChip(
                selected = selectedMode == mode,
                onClick = { onSelectMode(mode) },
                label = { Text(mode.label) }
            )
        }
    }
}

fun resolveYearInLumenDebugStats(mode: YearInLumenFixtureMode, liveStats: BackupStatsSummary): BackupStatsSummary {
    val year = liveStats.year
    return when (mode) {
        YearInLumenFixtureMode.LIVE -> liveStats
        YearInLumenFixtureMode.EMPTY -> BackupStatsSummary(year = year)
        YearInLumenFixtureMode.ONE -> singleItemStats(year)
        YearInLumenFixtureMode.DEMO -> demoStats(year)
        YearInLumenFixtureMode.WORST_CASE -> worstCaseStats(year)
    }
}

private fun singleItemStats(year: Int) = BackupStatsSummary(
    year = year,
    totalItems = 1,
    totalBytes = 4_200_000L,
    yearItems = 1,
    yearBytes = 4_200_000L,
    photoCount = 1,
    busiestMonthIndex = 11,
    busiestMonthCount = 1,
    accountBreakdown = listOf(AccountStatsBreakdown("jo@lumen.dev", 1, 4_200_000L))
)

private fun demoStats(year: Int) = BackupStatsSummary(
    year = year,
    totalItems = 4_812,
    totalBytes = 28_600_000_000L,
    yearItems = 3_940,
    yearBytes = 23_100_000_000L,
    photoCount = 3_412,
    videoCount = 528,
    legacyVerifiedCount = 872,
    dedupSavedCount = 415,
    dedupSavedBytes = 3_450_000_000L,
    busiestMonthIndex = 11,
    busiestMonthCount = 612,
    accountBreakdown = listOf(
        AccountStatsBreakdown("alex.rivera@gmail.com", 3_910, 22_400_000_000L),
        AccountStatsBreakdown("photos.vault@gmail.com", 902, 6_200_000_000L)
    )
)

private fun worstCaseStats(year: Int) = BackupStatsSummary(
    year = year,
    totalItems = 999_999,
    totalBytes = 1_560_000_000_000L,
    yearItems = 999_999,
    yearBytes = 1_560_000_000_000L,
    photoCount = 875_420,
    videoCount = 124_579,
    legacyVerifiedCount = 240_000,
    dedupSavedCount = 88_104,
    dedupSavedBytes = 192_400_000_000L,
    busiestMonthIndex = 8,
    busiestMonthCount = 142_881,
    accountBreakdown = listOf(
        AccountStatsBreakdown("bartholomew.fitzgerald@northwind-industries-holdings.example.com", 742_100, 1_120_000_000_000L),
        AccountStatsBreakdown("aleksandra.wisniewska-kowalczyk.archive@university-research.edu.pl", 257_899, 440_000_000_000L)
    )
)
