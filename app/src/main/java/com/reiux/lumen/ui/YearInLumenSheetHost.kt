package com.reiux.lumen.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.reiux.lumen.data.repository.BackupStatsSummary
import com.reiux.lumen.ui.components.YearInLumenSheet
import com.reiux.lumen.ui.demo.YearInLumenFixtureMode
import com.reiux.lumen.ui.demo.resolveYearInLumenDebugStats
import com.reiux.lumen.util.EasterEggsManager

@Composable
internal fun YearInLumenSheetHost(
    visible: Boolean,
    isMockMode: Boolean,
    onLoadStats: suspend (Int) -> BackupStatsSummary,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val verifiedEpochMs by com.reiux.lumen.util.TrustedClock.verifiedEpochMs.collectAsState()
    val recapYear = remember(verifiedEpochMs) { EasterEggsManager.recapYearForCalendar() }
    var liveStats by remember(recapYear) { mutableStateOf(BackupStatsSummary(year = recapYear)) }

    val currentOnLoadStats by rememberUpdatedState(onLoadStats)
    LaunchedEffect(visible, recapYear) {
        liveStats = currentOnLoadStats(recapYear)
    }

    val stats = remember(isMockMode, liveStats) {
        if (isMockMode) resolveYearInLumenDebugStats(YearInLumenFixtureMode.DEMO, liveStats) else liveStats
    }

    YearInLumenSheet(
        stats = stats,
        onDismiss = onDismiss
    )
}
