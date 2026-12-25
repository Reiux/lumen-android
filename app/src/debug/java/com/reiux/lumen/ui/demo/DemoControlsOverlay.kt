package com.reiux.lumen.ui.demo

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.reiux.lumen.data.model.ActiveAlbumOverride
import com.reiux.lumen.data.model.TripAlbumSheetState
import com.reiux.lumen.data.repository.BackupStatsSummary
import com.reiux.lumen.data.repository.FreeUpSpaceUiState
import com.reiux.lumen.data.repository.ReclaimCandidate
import com.reiux.lumen.data.repository.ReclaimFolderSummary
import com.reiux.lumen.data.repository.ReclaimScanResult
import com.reiux.lumen.ui.MainViewModel
import com.reiux.lumen.ui.components.ExpressiveExtendedFloatingActionButton
import com.reiux.lumen.ui.components.FreeUpSpaceBottomSheet
import com.reiux.lumen.ui.components.LocalMockV14Actions
import com.reiux.lumen.ui.components.MockControlsBottomSheet
import com.reiux.lumen.ui.components.MockV14Actions
import com.reiux.lumen.ui.components.NavDestination
import com.reiux.lumen.ui.components.SeasonalUnlockOverlay
import com.reiux.lumen.ui.components.TripAlbumConfigSheet
import com.reiux.lumen.ui.components.YearInLumenSheet
import com.reiux.lumen.util.EasterEggsManager
import com.reiux.lumen.util.Season
import java.util.Calendar

@Composable
fun BoxScope.DemoControlsOverlay(
    context: Context,
    viewModel: MainViewModel,
    isMockMode: Boolean,
    hasCompletedOnboarding: Boolean,
    anyModalOverlayOpen: Boolean,
    simulateOffline: Boolean,
    simulateMissingAlbum: Boolean,
    forcedSeason: String,
    activeSeason: Season,
    useNavRail: Boolean,
    reducedMotion: Boolean,
) {
    var showMockControlsSheet by rememberSaveable { mutableStateOf(false) }
    var hideMockFab by rememberSaveable { mutableStateOf(false) }
    var showMockYearSheet by rememberSaveable { mutableStateOf(false) }
    var showMockFreeUpSheet by rememberSaveable { mutableStateOf(false) }
    var showMockTripSheet by rememberSaveable { mutableStateOf(false) }
    var previewSeasonalUnlock by remember { mutableStateOf<Season?>(null) }
    var mockYearFixtureMode by remember { mutableStateOf(YearInLumenFixtureMode.DEMO) }
    val settings by viewModel.settings.collectAsState()
    val selectedAccount by viewModel.selectedAccount.collectAsState()

    LaunchedEffect(isMockMode) {
        if (!isMockMode) {
            showMockControlsSheet = false
            hideMockFab = false
            showMockYearSheet = false
            showMockFreeUpSheet = false
            showMockTripSheet = false
            previewSeasonalUnlock = null
        }
    }

    val motionScheme = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = isMockMode &&
            !hideMockFab &&
            hasCompletedOnboarding &&
            !anyModalOverlayOpen,
        enter = if (reducedMotion) {
            fadeIn(animationSpec = motionScheme.defaultEffectsSpec())
        } else {
            fadeIn(animationSpec = motionScheme.defaultEffectsSpec()) +
                scaleIn(initialScale = 0.85f, animationSpec = motionScheme.defaultSpatialSpec())
        },
        exit = if (reducedMotion) {
            fadeOut(animationSpec = motionScheme.defaultEffectsSpec())
        } else {
            fadeOut(animationSpec = motionScheme.defaultEffectsSpec()) +
                scaleOut(targetScale = 0.85f, animationSpec = motionScheme.defaultSpatialSpec())
        },
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Bottom))
            .padding(end = 16.dp, bottom = if (!useNavRail) 96.dp else 20.dp)
    ) {
        ExpressiveExtendedFloatingActionButton(
            onClick = { showMockControlsSheet = true },
            icon = { Icon(imageVector = Icons.Rounded.BugReport, contentDescription = "Mock Controls") },
            text = { Text(text = "Mock", fontWeight = FontWeight.SemiBold) },
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
        )
    }

    if (showMockControlsSheet && isMockMode) {
        val v14Actions = buildMockV14Actions(
            forcedSeason = forcedSeason,
            currentOverride = settings.activeAlbumOverride,
            accountEmail = selectedAccount?.email,
            onPreviewYear = {
                mockYearFixtureMode = YearInLumenFixtureMode.DEMO
                showMockYearSheet = true
            },
            onPreviewFreeUp = { showMockFreeUpSheet = true },
            onToggleTrip = { next ->
                viewModel.setActiveAlbumOverride(next)
                if (next != null) viewModel.selectDestination(NavDestination.BACKUP)
            },
            onOpenTripConfig = { showMockTripSheet = true },
            onUpdateSeason = { viewModel.updateForcedSeason(it) },
            onCycleCondition = { viewModel.toggleMockConditionNotice() }
        )
        CompositionLocalProvider(LocalMockV14Actions provides v14Actions) {
            MockControlsBottomSheet(
                simulateOffline = simulateOffline,
                simulateMissingAlbum = simulateMissingAlbum,
                forcedSeason = forcedSeason,
                onDismiss = { showMockControlsSheet = false },
                onHideFab = {
                    showMockControlsSheet = false
                    hideMockFab = true
                },
                onExitMockMode = { viewModel.setMockMode(false) },
                onToggleMockCondition = { viewModel.toggleMockConditionNotice() },
                onAddMockFiles = { viewModel.addMockUploadItems() },
                onToggleSimulateOffline = { viewModel.toggleSimulateOffline() },
                onToggleSimulateMissingAlbum = { viewModel.toggleSimulateMissingAlbum() },
                onSimulateLargeScan = {
                    viewModel.selectDestination(NavDestination.BACKUP)
                    viewModel.simulateMockLargeScan()
                },
                onSimulateBlock = {
                    viewModel.selectDestination(NavDestination.BACKUP)
                    viewModel.simulateMockBlock(it)
                },
                onClearBlock = { viewModel.clearMockBlock() },
                onSimulateUpdateAvailable = { viewModel.simulateUpdateAvailable() },
                onPreviewWhatsNewSheet = { viewModel.previewPostUpdateWhatsNewSheet() },
                onReplayAccountSwipeNudge = {
                    viewModel.selectDestination(NavDestination.BACKUP)
                    viewModel.replayMockAccountSwipeNudge()
                },
                onTriggerCompletionPun = {
                    viewModel.selectDestination(NavDestination.BACKUP)
                    viewModel.triggerMockCompletionPun()
                },
                onCycleEmptyStateVariant = {
                    viewModel.selectDestination(NavDestination.BACKUP)
                    viewModel.cycleMockEmptySubtitle()
                },
                onSelectSeason = { viewModel.updateForcedSeason(it) },
                onTriggerSeasonalGreeting = {
                    showMockControlsSheet = false
                    previewSeasonalUnlock = EasterEggsManager.consumeSeasonalUnlockForOverlay(context, activeSeason, force = true)
                },
                onTriggerLightsOff = { viewModel.triggerMockLightsOff() },
                onTriggerBoldChoice = { EasterEggsManager.triggerLightsOffBoldChoice(context, force = true) },
                onTriggerShakeFlicker = {
                    viewModel.selectDestination(NavDestination.BACKUP)
                    viewModel.triggerMockShakeFlicker()
                },
                onTriggerLateNight = { EasterEggsManager.checkLateNightToast(context, force = true) },
                onTriggerMilestone = { EasterEggsManager.checkMilestoneToast(context, it) }
            )
        }
    }

    DemoV14PreviewSheets(
        previewState = DemoV14PreviewState(
            showYearSheet = showMockYearSheet,
            showFreeUpSheet = showMockFreeUpSheet,
            showTripSheet = showMockTripSheet,
            previewSeasonalUnlock = previewSeasonalUnlock,
            fixtureMode = mockYearFixtureMode,
            currentOverride = settings.activeAlbumOverride,
            accountEmail = selectedAccount?.email
        ),
        callbacks = DemoV14PreviewCallbacks(
            onSelectFixtureMode = { mockYearFixtureMode = it },
            onSaveTripOverride = { viewModel.setActiveAlbumOverride(it) },
            onClearTripOverride = { viewModel.setActiveAlbumOverride(null) },
            onApplySeasonalTheme = { preset ->
                viewModel.updateColorPreset(preset)
                previewSeasonalUnlock = null
            },
            onDismissSeasonalUnlock = { previewSeasonalUnlock = null },
            onDismissYear = { showMockYearSheet = false },
            onDismissFreeUp = { showMockFreeUpSheet = false },
            onDismissTrip = { showMockTripSheet = false }
        )
    )
}

@Immutable
private data class DemoV14PreviewState(
    val showYearSheet: Boolean,
    val showFreeUpSheet: Boolean,
    val showTripSheet: Boolean,
    val previewSeasonalUnlock: Season?,
    val fixtureMode: YearInLumenFixtureMode,
    val currentOverride: ActiveAlbumOverride?,
    val accountEmail: String?
)

@Immutable
private data class DemoV14PreviewCallbacks(
    val onSelectFixtureMode: (YearInLumenFixtureMode) -> Unit,
    val onSaveTripOverride: (ActiveAlbumOverride) -> Unit,
    val onClearTripOverride: () -> Unit,
    val onApplySeasonalTheme: (String) -> Unit,
    val onDismissSeasonalUnlock: () -> Unit,
    val onDismissYear: () -> Unit,
    val onDismissFreeUp: () -> Unit,
    val onDismissTrip: () -> Unit
)

@Suppress("LongParameterList")
private fun buildMockV14Actions(
    forcedSeason: String,
    currentOverride: ActiveAlbumOverride?,
    accountEmail: String?,
    onPreviewYear: () -> Unit,
    onPreviewFreeUp: () -> Unit,
    onToggleTrip: (ActiveAlbumOverride?) -> Unit,
    onOpenTripConfig: () -> Unit,
    onUpdateSeason: (String) -> Unit,
    onCycleCondition: () -> Unit
): MockV14Actions {
    val tripActive = currentOverride?.isActive() == true
    val isNewYear = forcedSeason.equals("NEW_YEAR", ignoreCase = true)
    return MockV14Actions(
        isTripAlbumActive = tripActive,
        isNewYearSparkleActive = isNewYear,
        onPreviewYearInLumen = onPreviewYear,
        onPreviewFreeUpSpace = onPreviewFreeUp,
        onToggleTripAlbum = {
            if (tripActive) {
                onToggleTrip(null)
            } else {
                val year = Calendar.getInstance().get(Calendar.YEAR)
                val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L
                onToggleTrip(ActiveAlbumOverride("Holidays $year", System.currentTimeMillis() + sevenDaysMs, accountEmail))
            }
        },
        onOpenTripAlbumConfig = onOpenTripConfig,
        onToggleNewYearSparkle = { onUpdateSeason(if (isNewYear) "NONE" else "NEW_YEAR") },
        onCyclePolicyCondition = onCycleCondition
    )
}

@Composable
private fun DemoV14PreviewSheets(
    previewState: DemoV14PreviewState,
    callbacks: DemoV14PreviewCallbacks
) {
    if (previewState.showYearSheet) {
        val year = remember { Calendar.getInstance().get(Calendar.YEAR) }
        val stats = remember(previewState.fixtureMode, year) {
            resolveYearInLumenDebugStats(previewState.fixtureMode, BackupStatsSummary(year = year))
        }
        YearInLumenSheet(
            stats = stats,
            onDismiss = callbacks.onDismissYear,
            debugFixtureBar = {
                YearInLumenDebugFixtureBar(
                    selectedMode = previewState.fixtureMode,
                    onSelectMode = callbacks.onSelectFixtureMode
                )
            }
        )
    }

    if (previewState.showFreeUpSheet) {
        val mockScan = remember { buildMockReclaimScanResult() }
        FreeUpSpaceBottomSheet(
            state = FreeUpSpaceUiState(isScanning = false, hasAccount = true, scanResult = mockScan),
            onDismiss = callbacks.onDismissFreeUp,
            onTrashComplete = { _, _ -> }
        )
    }

    if (previewState.showTripSheet) {
        TripAlbumConfigSheet(
            state = TripAlbumSheetState(previewState.currentOverride, previewState.accountEmail),
            onSave = callbacks.onSaveTripOverride,
            onClear = callbacks.onClearTripOverride,
            onDismiss = callbacks.onDismissTrip
        )
    }

    previewState.previewSeasonalUnlock?.let { season ->
        SeasonalUnlockOverlay(
            season = season,
            onApplyTheme = callbacks.onApplySeasonalTheme,
            onDismiss = callbacks.onDismissSeasonalUnlock
        )
    }
}

private fun buildMockReclaimScanResult(): ReclaimScanResult {
    val sampleCandidates = List(148) { idx ->
        val isCamera = idx < 116
        ReclaimCandidate(
            filePath = if (isCamera) "/sdcard/DCIM/Camera/IMG_2026_$idx.jpg" else "/sdcard/Pictures/Screenshots/SCR_$idx.png",
            fileName = if (isCamera) "IMG_2026_$idx.jpg" else "SCR_$idx.png",
            folderDisplayName = if (isCamera) "Camera Roll" else "Screenshots",
            fileSize = if (isCamera) 15_200_000L else 3_100_000L,
            mediaStoreUri = null
        )
    }
    return ReclaimScanResult(
        candidates = sampleCandidates,
        folderSummaries = listOf(
            ReclaimFolderSummary("Camera Roll", 116, 116L * 15_200_000L),
            ReclaimFolderSummary("Screenshots", 32, 32L * 3_100_000L)
        ),
        totalBytes = (116L * 15_200_000L) + (32L * 3_100_000L)
    )
}
