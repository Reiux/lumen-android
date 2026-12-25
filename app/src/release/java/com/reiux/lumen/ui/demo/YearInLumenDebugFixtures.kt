package com.reiux.lumen.ui.demo

import androidx.compose.runtime.Composable
import com.reiux.lumen.data.repository.BackupStatsSummary

@Suppress("UnusedParameter")
@Composable
fun YearInLumenDebugFixtureBar(
    selectedMode: YearInLumenFixtureMode,
    onSelectMode: (YearInLumenFixtureMode) -> Unit
) {
    // Debug-only break-ui toggle omitted in release builds.
}

fun resolveYearInLumenDebugStats(
    @Suppress("UnusedParameter") mode: YearInLumenFixtureMode,
    liveStats: BackupStatsSummary
): BackupStatsSummary = liveStats
