package com.reiux.lumen.ui

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowMetricsCalculator
import com.reiux.lumen.R
import com.reiux.lumen.data.model.BackupSettings
import com.reiux.lumen.data.model.GoogleAccount
import com.reiux.lumen.data.model.WhatsNewCatalog
import com.reiux.lumen.data.network.GoogleAlbum
import com.reiux.lumen.ui.components.DevDiagnosticsDialog
import com.reiux.lumen.ui.components.ExpressiveNavBar
import com.reiux.lumen.ui.components.ExpressiveNavRail
import com.reiux.lumen.ui.components.FallingSnowOverlay
import com.reiux.lumen.ui.components.FlyingBatOverlay
import com.reiux.lumen.ui.components.FoldPosture
import com.reiux.lumen.ui.components.HardenedAccountsGateHost
import com.reiux.lumen.ui.components.LocalBlurEffectsEnabled
import com.reiux.lumen.ui.components.LocalFoldPosture
import com.reiux.lumen.ui.components.ManualUploadDestinationDialog
import com.reiux.lumen.ui.components.NavDestination
import com.reiux.lumen.ui.components.NewYearSparkleOverlay
import com.reiux.lumen.ui.components.PredictiveBackScreenContainer
import com.reiux.lumen.ui.components.SeasonalUnlockAutoTrigger
import com.reiux.lumen.ui.components.SeasonalUnlockOverlay
import com.reiux.lumen.ui.components.TripAlbumConfigSheet
import com.reiux.lumen.ui.components.UpdateBottomSheet
import com.reiux.lumen.ui.demo.DemoControlsOverlay
import com.reiux.lumen.ui.screens.AboutScreen
import com.reiux.lumen.ui.screens.AccountsScreen
import com.reiux.lumen.ui.screens.AlbumsScreen
import com.reiux.lumen.ui.screens.BackupActions
import com.reiux.lumen.ui.screens.BackupScreen
import com.reiux.lumen.ui.screens.BackupUiState
import com.reiux.lumen.ui.screens.DeviceFoldersScreen
import com.reiux.lumen.ui.screens.FoldersScreen
import com.reiux.lumen.ui.screens.OnboardingScreen
import com.reiux.lumen.ui.screens.PostUpdateWhatsNewSheet
import com.reiux.lumen.ui.screens.SettingsScreen
import com.reiux.lumen.ui.screens.WhatsNewScreen
import com.reiux.lumen.util.EasterEggsManager
import com.reiux.lumen.util.LumenLogger
import com.reiux.lumen.util.MediaFileReader
import com.reiux.lumen.util.Season
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Stable
internal class AppShellOverlayState {
    var showDevDiagnostics by mutableStateOf(false)
    var showAboutScreen by mutableStateOf(false)
    var showWhatsNewScreen by mutableStateOf(false)
    var showAlbumsScreen by mutableStateOf(false)
    var showDeviceFoldersScreen by mutableStateOf(false)
    var pendingPickMediaNonce by mutableIntStateOf(0)
    var predictiveBackProgress by mutableFloatStateOf(0f)

    val anyFullScreenOverlayOpen: Boolean
        get() = showAboutScreen || showWhatsNewScreen || showDeviceFoldersScreen || showAlbumsScreen

    fun closeAllFullScreenOverlays() {
        showAboutScreen = false
        showWhatsNewScreen = false
        showAlbumsScreen = false
        showDeviceFoldersScreen = false
    }
}

@Composable
internal fun rememberFoldPosture(activity: Activity): FoldPosture {
    val density = LocalDensity.current
    val posture by produceState(initialValue = FoldPosture(), key1 = activity) {
        WindowInfoTracker.getOrCreate(activity)
            .windowLayoutInfo(activity)
            .collect { layoutInfo ->
                val foldingFeature = layoutInfo.displayFeatures
                    .filterIsInstance<FoldingFeature>()
                    .firstOrNull()
                val isTabletop = foldingFeature != null &&
                    foldingFeature.state == FoldingFeature.State.HALF_OPENED &&
                    foldingFeature.orientation == FoldingFeature.Orientation.HORIZONTAL
                val isBookMode = foldingFeature != null &&
                    foldingFeature.state == FoldingFeature.State.HALF_OPENED &&
                    foldingFeature.orientation == FoldingFeature.Orientation.VERTICAL
                val windowHeightPx = WindowMetricsCalculator.getOrCreate()
                    .computeCurrentWindowMetrics(activity)
                    .bounds
                    .height()
                value = FoldPosture(
                    isTabletop = isTabletop,
                    isBookMode = isBookMode,
                    hingeTopDp = if (foldingFeature != null) with(density) { foldingFeature.bounds.top.toDp() } else 0.dp,
                    hingeHeightDp = if (foldingFeature != null) with(density) { foldingFeature.bounds.height().toDp() } else 0.dp,
                    windowHeightDp = with(density) { windowHeightPx.toDp() }
                )
            }
    }
    return posture
}

@Composable
internal fun LumenAppShell(
    activity: Activity,
    viewModel: MainViewModel,
    settings: BackupSettings,
    activeSeason: Season,
    onClearIntentActionExtras: () -> Unit,
    onClearShareIntentExtras: () -> Unit,
) {
    val reducedMotion = remember {
        Settings.Global.getFloat(
            activity.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) == 0f
    }
    val foldPosture = rememberFoldPosture(activity)
    var showYearInLumenSheet by rememberSaveable { mutableStateOf(false) }
    var showTripAlbumSheet by rememberSaveable { mutableStateOf(false) }
    var pendingSeasonalUnlock by remember { mutableStateOf<Season?>(null) }
    var pendingQualityHighlight by remember { mutableStateOf<com.reiux.lumen.ui.screens.QualityHighlightRequest?>(null) }
    val selectedAccountForShell by viewModel.selectedAccount.collectAsState()
    val basePolicyCallbacks = rememberSettingsPolicyCallbacks(
        activity = activity,
        viewModel = viewModel,
        selectedAccountEmail = selectedAccountForShell?.email,
        onOpenYearInLumen = {
            if (viewModel.isMockMode.value || EasterEggsManager.isHolidayRecapWindow()) {
                showYearInLumenSheet = true
            }
        },
        onOpenTripAlbum = {
            if (viewModel.isMockMode.value || EasterEggsManager.isHolidayRecapWindow()) {
                showTripAlbumSheet = true
            }
        }
    )
    val isMockModeShell by viewModel.isMockMode.collectAsState()
    val policyCallbacks = remember(basePolicyCallbacks, pendingQualityHighlight, viewModel, isMockModeShell) {
        basePolicyCallbacks.copy(
            onOpenQualitySettings = { target ->
                pendingQualityHighlight = com.reiux.lumen.ui.screens.QualityHighlightRequest(target)
                viewModel.selectDestination(NavDestination.SETTINGS)
            },
            pendingQualityHighlight = pendingQualityHighlight,
            onConsumeQualityHighlight = { pendingQualityHighlight = null },
            isMockMode = isMockModeShell
        )
    }

    CompositionLocalProvider(
        LocalBlurEffectsEnabled provides (settings.enableBlurEffects && !settings.hardenedMode),
        LocalFoldPosture provides foldPosture,
        com.reiux.lumen.ui.screens.LocalBackupPolicyCallbacks provides policyCallbacks
    ) {
        var showDevDiagnostics by rememberSaveable { mutableStateOf(false) }
        var showAboutScreen by rememberSaveable { mutableStateOf(false) }
        var showWhatsNewScreen by rememberSaveable { mutableStateOf(false) }
        var showAlbumsScreen by rememberSaveable { mutableStateOf(false) }
        var showDeviceFoldersScreen by rememberSaveable { mutableStateOf(false) }
        var pendingPickMediaNonce by rememberSaveable { mutableIntStateOf(0) }
        var predictiveBackProgress by remember { mutableFloatStateOf(0f) }

        val overlayState = remember { AppShellOverlayState() }
        overlayState.showDevDiagnostics = showDevDiagnostics
        overlayState.showAboutScreen = showAboutScreen
        overlayState.showWhatsNewScreen = showWhatsNewScreen
        overlayState.showAlbumsScreen = showAlbumsScreen
        overlayState.showDeviceFoldersScreen = showDeviceFoldersScreen
        overlayState.pendingPickMediaNonce = pendingPickMediaNonce
        overlayState.predictiveBackProgress = predictiveBackProgress

        val shortcutAction by viewModel.pendingShortcutAction.collectAsState()
        LaunchedEffect(shortcutAction, settings.hasCompletedOnboarding) {
            val action = shortcutAction ?: return@LaunchedEffect
            if (!settings.hasCompletedOnboarding) return@LaunchedEffect
            viewModel.setPendingShortcutAction(null)
            onClearIntentActionExtras()
            showAboutScreen = false
            showWhatsNewScreen = false
            showAlbumsScreen = false
            showDeviceFoldersScreen = false
            viewModel.selectDestination(NavDestination.BACKUP)
            when (action) {
                "shortcut_sync" -> viewModel.startBackup()
                "shortcut_pick" -> pendingPickMediaNonce++
            }
        }

        val configuration = LocalConfiguration.current
        val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        // Bottom NavigationBar in portrait (including unfolded book mode) AND in Tabletop posture
        // (so all 4 tabs stay on the flat bottom half instead of straddling the horizontal hinge);
        // NavigationRail in normal landscape.
        val useNavRail = isLandscape && !foldPosture.isTabletop

        val widthDp = configuration.screenWidthDp
        val heightDp = configuration.screenHeightDp
        val widthClass = when {
            widthDp < 600 -> "Compact"
            widthDp < 840 -> "Medium"
            else -> "Expanded"
        }

        val isDarkNow = isSystemInDarkTheme()
        var lastDarkState by remember { mutableStateOf(viewModel.getLastSeenDarkState()) }
        var playLightsOffAnim by remember { mutableStateOf(false) }
        val mockLightsOffNonce by viewModel.mockLightsOffNonce.collectAsState()

        LaunchedEffect(mockLightsOffNonce) {
            if (mockLightsOffNonce > 0) playLightsOffAnim = true
        }

        LaunchedEffect(isDarkNow) {
            val prevDark = lastDarkState
            if (prevDark != null) {
                if (!prevDark && isDarkNow) {
                    playLightsOffAnim = true
                    LumenLogger.i("EasterEgg") { "Triggered 'Lights off' radial dim overlay" }
                } else if (prevDark && !isDarkNow) {
                    EasterEggsManager.triggerLightsOffBoldChoice(activity)
                }
            }
            lastDarkState = isDarkNow
            viewModel.setLastSeenDarkState(isDarkNow)
        }

        LaunchedEffect(useNavRail, widthDp, heightDp, foldPosture.isTabletop) {
            LumenLogger.i("Layout") {
                "Window layout: width=${widthDp}dp height=${heightDp}dp class=$widthClass tabletop=${foldPosture.isTabletop} mode=${if (useNavRail) "NavRail (Landscape)" else "NavBar (Portrait)"}"
            }
        }

        val selectedDestination by viewModel.selectedDestination.collectAsState()
        val isMockMode by viewModel.isMockMode.collectAsState()
        val isShowcaseMode by viewModel.isShowcaseMode.collectAsState()
        val simulateOffline by viewModel.simulateOffline.collectAsState()
        val simulateMissingAlbum by viewModel.simulateMissingAlbum.collectAsState()
        val showUpdateSheet by viewModel.showUpdateSheet.collectAsState()
        val updateInfo by viewModel.updateInfo.collectAsState()
        val updateDownloadProgress by viewModel.updateDownloadProgress.collectAsState()
        val updateDownloadError by viewModel.updateDownloadError.collectAsState()
        val showPostUpdateWhatsNewSheet by viewModel.showPostUpdateWhatsNewSheet.collectAsState()
        val incomingShareBatch by viewModel.incomingShareBatch.collectAsState()
        val queuedShareReplacement by viewModel.queuedShareReplacement.collectAsState()
        val accounts by viewModel.accounts.collectAsState()
        val selectedAccount by viewModel.selectedAccount.collectAsState()
        val remoteAlbums by viewModel.remoteAlbums.collectAsState()
        val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
        val readWhatsNewIds by viewModel.readWhatsNewIds.collectAsState()
        val hasUnreadWhatsNew = remember(readWhatsNewIds) { WhatsNewCatalog.hasUnread(readWhatsNewIds) }

        if (showUpdateSheet && updateInfo != null) {
            UpdateBottomSheet(
                updateInfo = updateInfo!!,
                isDownloading = updateDownloadProgress >= 0,
                downloadProgress = updateDownloadProgress,
                downloadError = updateDownloadError,
                onDismiss = { viewModel.dismissUpdateSheet() },
                onUpdateClick = { viewModel.startUpdateDownload(activity) }
            )
        }

        if (showPostUpdateWhatsNewSheet && !showUpdateSheet && incomingShareBatch == null) {
            WhatsNewCatalog.releases.firstOrNull()?.let { latestRelease ->
                PostUpdateWhatsNewSheet(
                    release = latestRelease,
                    onSeeAll = {
                        viewModel.dismissPostUpdateWhatsNewSheet()
                        showAboutScreen = true
                        showWhatsNewScreen = true
                    },
                    onDismiss = { viewModel.dismissPostUpdateWhatsNewSheet() }
                )
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            LumenPrimaryContent(
                activity = activity,
                viewModel = viewModel,
                settings = settings,
                selectedDestination = selectedDestination,
                useNavRail = useNavRail,
                reducedMotion = reducedMotion,
                predictiveBackProgress = predictiveBackProgress,
                pendingPickMediaNonce = pendingPickMediaNonce,
                showAlbumsScreen = showAlbumsScreen,
                hasUnreadWhatsNew = hasUnreadWhatsNew,
                onConsumedPickMedia = { pendingPickMediaNonce = 0 },
                onOpenAlbums = { showAlbumsScreen = true },
                onOpenDeviceFolders = { showDeviceFoldersScreen = true },
                onOpenDevDiagnostics = { showDevDiagnostics = true },
                onOpenAbout = { showAboutScreen = true },
            )

            LumenLightsOffOverlay(
                visible = playLightsOffAnim && !settings.hardenedMode,
                reducedMotion = reducedMotion,
                onFinished = { playLightsOffAnim = false }
            )

            LumenFullScreenOverlays(
                activity = activity,
                viewModel = viewModel,
                settings = settings,
                accounts = accounts,
                selectedAccount = selectedAccount,
                remoteAlbums = remoteAlbums,
                readWhatsNewIds = readWhatsNewIds,
                hasUnreadWhatsNew = hasUnreadWhatsNew,
                isDemoMode = isMockMode || isShowcaseMode,
                reducedMotion = reducedMotion,
                showAboutScreen = showAboutScreen,
                showWhatsNewScreen = showWhatsNewScreen,
                showDeviceFoldersScreen = showDeviceFoldersScreen,
                showAlbumsScreen = showAlbumsScreen,
                onProgressUpdate = { predictiveBackProgress = it },
                onSetAbout = { showAboutScreen = it },
                onSetWhatsNew = { showWhatsNewScreen = it },
                onSetDeviceFolders = { showDeviceFoldersScreen = it },
                onSetAlbums = { showAlbumsScreen = it },
            )

            if (showDevDiagnostics) {
                DevDiagnosticsDialog(
                    selectedAccount = selectedAccount,
                    onRunLoggingSelfTest = { viewModel.runLoggingSelfTest() },
                    onDismiss = { showDevDiagnostics = false }
                )
            }

            if (incomingShareBatch != null && !showAlbumsScreen) {
                LumenShareBatchHost(
                    context = activity,
                    viewModel = viewModel,
                    batch = incomingShareBatch!!,
                    pendingReplacement = queuedShareReplacement,
                    accounts = accounts,
                    selectedAccount = selectedAccount,
                    remoteAlbums = remoteAlbums,
                    isOnline = isOnline && !simulateOffline,
                    onOpenAlbumManager = { showAlbumsScreen = true },
                    onClearShareIntentExtras = onClearShareIntentExtras
                )
            }

            DemoControlsOverlay(
                context = activity,
                viewModel = viewModel,
                isMockMode = isMockMode,
                hasCompletedOnboarding = settings.hasCompletedOnboarding,
                anyModalOverlayOpen = overlayState.anyFullScreenOverlayOpen,
                simulateOffline = simulateOffline,
                simulateMissingAlbum = simulateMissingAlbum,
                forcedSeason = settings.forcedSeason,
                activeSeason = activeSeason,
                useNavRail = useNavRail,
                reducedMotion = reducedMotion,
            )

            SeasonalUnlockAutoTrigger(
                context = activity,
                activeSeason = if (settings.hardenedMode) Season.NONE else activeSeason,
                hasCompletedOnboarding = settings.hasCompletedOnboarding,
                isMockMode = isMockMode,
                onUnlockReady = { pendingSeasonalUnlock = it }
            )
            pendingSeasonalUnlock?.let { unlockedSeason ->
                SeasonalUnlockOverlay(
                    season = unlockedSeason,
                    onApplyTheme = { presetName ->
                        viewModel.updateColorPreset(presetName)
                        pendingSeasonalUnlock = null
                    },
                    onDismiss = { pendingSeasonalUnlock = null }
                )
            }

            YearInLumenSheetHost(
                visible = showYearInLumenSheet,
                isMockMode = isMockMode,
                onLoadStats = { year -> viewModel.loadBackupStats(year) },
                onDismiss = { showYearInLumenSheet = false }
            )
            if (showTripAlbumSheet) {
                TripAlbumConfigSheet(
                    state = com.reiux.lumen.data.model.TripAlbumSheetState(
                        currentOverride = settings.activeAlbumOverride,
                        accountEmail = selectedAccount?.email
                    ),
                    onSave = { viewModel.setActiveAlbumOverride(it) },
                    onClear = { viewModel.setActiveAlbumOverride(null) },
                    onDismiss = { showTripAlbumSheet = false }
                )
            }

            val ambientSeason = remember(settings.colorPreset, settings.forcedSeason, activeSeason, settings.hardenedMode) {
                if (settings.hardenedMode) {
                    Season.NONE
                } else {
                    com.reiux.lumen.util.resolveAmbientOverlaySeason(
                        colorPreset = settings.colorPreset,
                        forcedSeason = settings.forcedSeason,
                        calendarSeason = activeSeason
                    )
                }
            }
            FallingSnowOverlay(enabled = ambientSeason == Season.CHRISTMAS)
            FlyingBatOverlay(enabled = ambientSeason == Season.HALLOWEEN)
            NewYearSparkleOverlay(enabled = ambientSeason == Season.NEW_YEAR)
        }
    }
}

@Composable
private fun LumenPrimaryContent(
    activity: Activity,
    viewModel: MainViewModel,
    settings: BackupSettings,
    selectedDestination: NavDestination,
    useNavRail: Boolean,
    reducedMotion: Boolean,
    predictiveBackProgress: Float,
    pendingPickMediaNonce: Int,
    showAlbumsScreen: Boolean,
    hasUnreadWhatsNew: Boolean,
    onConsumedPickMedia: () -> Unit,
    onOpenAlbums: () -> Unit,
    onOpenDeviceFolders: () -> Unit,
    onOpenDevDiagnostics: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val motionScheme = MaterialTheme.motionScheme
    val tabTransitionSpec: AnimatedContentTransitionScope<NavDestination>.() -> ContentTransform = {
        if (reducedMotion) {
            fadeIn(animationSpec = motionScheme.fastEffectsSpec()) togetherWith
                fadeOut(animationSpec = motionScheme.fastEffectsSpec())
        } else {
            val isForward = NavDestination.entries.indexOf(targetState) >
                NavDestination.entries.indexOf(initialState)
            (fadeIn(animationSpec = motionScheme.fastEffectsSpec()) +
                slideInHorizontally(animationSpec = motionScheme.fastSpatialSpec()) { fullWidth ->
                    val offset = (fullWidth * 0.04f).toInt()
                    if (isForward) offset else -offset
                })
                .togetherWith(
                    fadeOut(animationSpec = motionScheme.fastEffectsSpec()) +
                        slideOutHorizontally(animationSpec = motionScheme.fastSpatialSpec()) { fullWidth ->
                            val offset = (fullWidth * 0.04f).toInt()
                            if (isForward) -offset else offset
                        }
                )
        }
    }

    val underlyingBlurDp = if (settings.enableBlurEffects && !settings.hardenedMode) {
        (predictiveBackProgress * 6).dp
    } else {
        0.dp
    }
    val isMatrixActive = com.reiux.lumen.ui.components.isMatrixThemeActive()
    val rootSurfaceColor = if (isMatrixActive) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.surface
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .then(
                if (underlyingBlurDp > 0.dp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Modifier.blur(underlyingBlurDp)
                } else Modifier
            )
    ) {
        com.reiux.lumen.ui.components.MatrixDigitalRainBackdrop(modifier = Modifier.fillMaxSize())
        AnimatedContent(
            targetState = settings.hasCompletedOnboarding,
            transitionSpec = {
                val enter = if (reducedMotion) {
                    fadeIn(animationSpec = motionScheme.slowEffectsSpec())
                } else {
                    fadeIn(animationSpec = motionScheme.slowEffectsSpec()) +
                        scaleIn(initialScale = 0.96f, animationSpec = motionScheme.slowSpatialSpec())
                }
                enter togetherWith fadeOut(animationSpec = motionScheme.slowEffectsSpec())
            },
            label = "onboardingMainTransition"
        ) { hasCompleted ->
            if (!hasCompleted) {
                OnboardingScreen(
                    viewModel = viewModel,
                    onFinish = { viewModel.setHasCompletedOnboarding(true) }
                )
            } else if (!useNavRail) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = rootSurfaceColor,
                    bottomBar = {
                        ExpressiveNavBar(
                            selectedDestination = selectedDestination,
                            onDestinationSelected = { viewModel.selectDestination(it) }
                        )
                    }
                ) { innerPadding ->
                    AnimatedContent(
                        targetState = selectedDestination,
                        transitionSpec = tabTransitionSpec,
                        label = "screenTransition",
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) { destination ->
                        LumenTabDestination(
                            activity = activity,
                            viewModel = viewModel,
                            settings = settings,
                            destination = destination,
                            pendingPickMediaNonce = pendingPickMediaNonce,
                            showAlbumsScreen = showAlbumsScreen,
                            hasUnreadWhatsNew = hasUnreadWhatsNew,
                            onConsumedPickMedia = onConsumedPickMedia,
                            onOpenAlbums = onOpenAlbums,
                            onOpenDeviceFolders = onOpenDeviceFolders,
                            onOpenDevDiagnostics = onOpenDevDiagnostics,
                            onOpenAbout = onOpenAbout,
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(rootSurfaceColor)
                ) {
                    ExpressiveNavRail(
                        selectedDestination = selectedDestination,
                        onDestinationSelected = { viewModel.selectDestination(it) }
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.End + WindowInsetsSides.Vertical
                                )
                            )
                    ) {
                        AnimatedContent(
                            targetState = selectedDestination,
                            transitionSpec = tabTransitionSpec,
                            label = "screenTransition",
                            modifier = Modifier.fillMaxSize()
                        ) { destination ->
                            LumenTabDestination(
                                activity = activity,
                                viewModel = viewModel,
                                settings = settings,
                                destination = destination,
                                pendingPickMediaNonce = pendingPickMediaNonce,
                                showAlbumsScreen = showAlbumsScreen,
                                hasUnreadWhatsNew = hasUnreadWhatsNew,
                                onConsumedPickMedia = onConsumedPickMedia,
                                onOpenAlbums = onOpenAlbums,
                                onOpenDeviceFolders = onOpenDeviceFolders,
                                onOpenDevDiagnostics = onOpenDevDiagnostics,
                                onOpenAbout = onOpenAbout,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LumenTabDestination(
    activity: Activity,
    viewModel: MainViewModel,
    settings: BackupSettings,
    destination: NavDestination,
    pendingPickMediaNonce: Int,
    showAlbumsScreen: Boolean,
    hasUnreadWhatsNew: Boolean,
    onConsumedPickMedia: () -> Unit,
    onOpenAlbums: () -> Unit,
    onOpenDeviceFolders: () -> Unit,
    onOpenDevDiagnostics: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val selectedAccount by viewModel.selectedAccount.collectAsState()
    val accounts by viewModel.accounts.collectAsState()
    val remoteAlbums by viewModel.remoteAlbums.collectAsState()
    val isUploading by viewModel.isUploading.collectAsState()
    val isPaused by viewModel.isPaused.collectAsState()
    val currentItem by viewModel.currentUploadingItem.collectAsState()
    val queue by viewModel.queue.collectAsState()
    val completedCount by viewModel.completedCount.collectAsState()
    val skippedCount by viewModel.skippedCount.collectAsState()
    val conditionNotice by viewModel.conditionNotice.collectAsState()
    val isMockMode by viewModel.isMockMode.collectAsState()
    val isShowcaseMode by viewModel.isShowcaseMode.collectAsState()
    val isAddingAccount by viewModel.isAddingAccount.collectAsState()
    val addAccountError by viewModel.addAccountError.collectAsState()
    val uploadSpeed by viewModel.uploadSpeed.collectAsState()
    val scanState by viewModel.scanState.collectAsState()
    val accountBlock by viewModel.accountBlock.collectAsState()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val simulateMissingAlbum by viewModel.simulateMissingAlbum.collectAsState()
    val simulateOffline by viewModel.simulateOffline.collectAsState()
    val deviceFolders by viewModel.deviceFolders.collectAsState()
    val albumSyncState by viewModel.albumSyncState.collectAsState()
    val mockSwipeNudgeNonce by viewModel.mockSwipeNudgeNonce.collectAsState()
    val scrollToAccountForNudge by viewModel.scrollToAccountForNudge.collectAsState()
    val mockForcedPunTitle by viewModel.mockForcedPunTitle.collectAsState()
    val mockEmptyStateSubtitle by viewModel.mockEmptyStateSubtitle.collectAsState()
    val mockShakeFlickerNonce by viewModel.mockShakeFlickerNonce.collectAsState()
    val policyCallbacks = com.reiux.lumen.ui.screens.LocalBackupPolicyCallbacks.current

    when (destination) {
        NavDestination.BACKUP -> BackupScreen(
            state = BackupUiState(
                selectedAccount = selectedAccount,
                accounts = accounts,
                remoteAlbums = remoteAlbums,
                isUploading = isUploading,
                isPaused = isPaused,
                isOnline = isOnline,
                simulateOffline = simulateOffline,
                simulateMissingAlbum = simulateMissingAlbum,
                uploadSpeed = uploadSpeed,
                currentUploadingItem = currentItem,
                queue = queue,
                completedCount = completedCount,
                skippedCount = skippedCount,
                storageSaverQuality = settings.storageSaverQuality,
                useQuota = settings.useQuota,
                conditionNotice = conditionNotice,
                scanState = scanState,
                accountBlock = accountBlock,
                isMockMode = isMockMode,
                unlockedPrismTheme = settings.unlockedPrismTheme,
                forcedSeason = settings.forcedSeason,
                triggerPickMediaNonce = pendingPickMediaNonce,
                shouldShowAccountSwipeNudge = !settings.hasShownAccountSwipeNudge,
                accountSwipeNudgeNonce = mockSwipeNudgeNonce,
                scrollToAccountForNudge = scrollToAccountForNudge,
                addAccountError = addAccountError,
                isAddingAccount = isAddingAccount,
                externalForcedPunTitle = mockForcedPunTitle,
                externalEmptyStateSubtitle = mockEmptyStateSubtitle,
                externalShakeFlickerNonce = mockShakeFlickerNonce,
                isAlbumsScreenOpen = showAlbumsScreen,
                activeAlbumOverride = settings.activeAlbumOverride,
            ),
            actions = BackupActions(
                onStartBackup = { viewModel.startBackup() },
                onUploadFilesWithAlbumTarget = { uris, targetAccount, mode, customName, customNickname ->
                    viewModel.uploadSelectedUris(
                        uris = uris,
                        context = activity,
                        targetAlbumMode = mode,
                        customAlbumName = customName,
                        customAlbumNickname = customNickname,
                        targetAccount = targetAccount
                    )
                },
                onAddAlbum = { key, nick, email -> viewModel.addAlbum(key, nick, email) },
                onOpenAlbumManager = onOpenAlbums,
                onPauseBackup = { viewModel.pauseBackup() },
                onResumeBackup = { viewModel.resumeBackup() },
                onCancelBackup = { viewModel.cancelBackup() },
                onCancelScan = { viewModel.cancelScan() },
                onClearCompleted = { viewModel.clearCompleted() },
                onRetryFailed = { viewModel.retryFailedUploads() },
                onRetryItem = { viewModel.retrySingleItem(it) },
                onConsumedPickMedia = onConsumedPickMedia,
                onSelectAccount = { viewModel.selectAccount(it.email) },
                onConsumedScrollToAccountForNudge = { viewModel.consumeScrollToAccountForNudge() },
                onAccountSwipeNudgeShown = { viewModel.markAccountSwipeNudgeShown() },
                onNavigateToAccounts = {
                    if (isMockMode && accountBlock != null) viewModel.clearMockBlock()
                    viewModel.selectDestination(NavDestination.ACCOUNTS)
                },
                onAddAccountToken = { viewModel.addAccountWithToken(it) },
                onAddAccountCredential = { viewModel.addAccountWithCredential(it) },
                onRemoveAccount = { viewModel.removeAccount(it) },
                onClearAddAccountError = { viewModel.clearAddAccountError() },
                onUnlockPrismTheme = { viewModel.unlockPrismTheme() },
                onClearBlock = { viewModel.clearMockBlock() },
                onOpenTripAlbumConfig = policyCallbacks.onOpenTripAlbum,
                onClearTripAlbumOverride = { viewModel.setActiveAlbumOverride(null) },
                onOpenQualitySettings = {
                    val target = com.reiux.lumen.ui.screens.resolveQualityHighlightTarget(
                        storageSaverQuality = settings.storageSaverQuality,
                        useQuota = settings.useQuota
                    )
                    policyCallbacks.onOpenQualitySettings(target)
                },
            )
        )

        NavDestination.FOLDERS -> FoldersScreen(
            folders = settings.folders,
            accounts = accounts,
            activeAccount = selectedAccount,
            remoteAlbums = remoteAlbums,
            discoveredFolders = deviceFolders,
            isMockMode = isMockMode || isShowcaseMode,
            onDiscoverDeviceFolders = { viewModel.discoverDeviceFolders() },
            albumSyncState = albumSyncState,
            onToggleFolder = { path, email, enabled -> viewModel.toggleFolder(path, email, enabled) },
            onSetIncludeSubfolders = { path, email, inc -> viewModel.setIncludeSubfolders(path, email, inc) },
            onAddFolder = { viewModel.addFolder(it) },
            onRemoveFolder = { path, email -> viewModel.removeFolder(path, email) },
            onAddAlbum = { key, nick, email -> viewModel.addAlbum(key, nick, email) },
            onOpenAlbumManager = onOpenAlbums,
            onOpenDeviceFolders = onOpenDeviceFolders,
            onSyncAllAlbums = { viewModel.syncAllAlbums() },
            onSyncFolderToAlbum = { folder -> viewModel.syncFolderToAlbum(folder) },
            onCancelAlbumSync = { viewModel.cancelAlbumSync() },
            onDismissAlbumSync = { viewModel.dismissAlbumSyncState() },
            autoSyncAlbums = settings.autoSyncAlbums,
            isOnline = isOnline && !simulateOffline
        )

        NavDestination.ACCOUNTS -> HardenedAccountsGateHost(
            activity = activity,
            hardenedMode = settings.hardenedMode
        ) {
            AccountsScreen(
                accounts = accounts,
                selectedAccount = selectedAccount,
                folders = settings.folders,
                albums = remoteAlbums,
                onSelectAccount = { viewModel.selectAccount(it) },
                onAddAccountToken = { viewModel.addAccountWithToken(it) },
                onAddAccountCredential = { viewModel.addAccountWithCredential(it) },
                onUpdateDisplayName = { email, name -> viewModel.updateDisplayName(email, name) },
                onUpdateAvatar = { email, uri -> viewModel.updateAccountAvatar(email, uri, activity) },
                onRemoveAccount = { viewModel.removeAccount(it) },
                onClearError = { viewModel.clearAddAccountError() },
                isAddingAccount = isAddingAccount,
                addAccountError = addAccountError,
                isUploading = isUploading,
                hasAcknowledgedAccountRisk = settings.hasAcknowledgedAccountRisk,
                onAcknowledgeRisk = { viewModel.acknowledgeAccountRisk() }
            )
        }

        NavDestination.SETTINGS -> SettingsScreen(
            settings = settings,
            isUploading = isUploading,
            isMockMode = isMockMode,
            isShowcaseMode = isShowcaseMode,
            onToggleMockMode = { viewModel.toggleMockMode() },
            onToggleShowcaseMode = { viewModel.toggleShowcaseMode() },
            onUpdateAutoBackup = { viewModel.updateAutoBackup(it) },
            onUpdateWifiOnly = { viewModel.updateWifiOnly(it) },
            onUpdateChargingOnly = { viewModel.updateChargingOnly(it) },
            onUpdateStorageSaver = { viewModel.updateStorageSaver(it) },
            onUpdateUseQuota = { viewModel.updateUseQuota(it) },
            onUpdateUploadThreads = { viewModel.updateUploadThreads(it) },
            onUpdateColorPreset = { viewModel.updateColorPreset(it) },
            onUpdateNotifications = { viewModel.updateNotifications(it) },
            onUpdateDeleteAfterBackup = { viewModel.updateDeleteAfterBackup(it) },
            onUpdateEnableBlurEffects = { viewModel.updateEnableBlurEffects(it) },
            onUpdateAutoSyncAlbums = { viewModel.updateAutoSyncAlbums(it) },
            onUpdateAutoCheckUpdates = { viewModel.setAutoCheckUpdates(it) },
            onToggleDeveloperMode = { viewModel.updateDeveloperMode(it) },
            onReplayOnboarding = { viewModel.setHasCompletedOnboarding(false) },
            onOpenDevDiagnostics = {
                LumenLogger.i("UI", "Opening Dev Diagnostics")
                onOpenDevDiagnostics()
            },
            onOpenAlbumManager = onOpenAlbums,
            hasUnreadWhatsNew = hasUnreadWhatsNew,
            onNavigateToAbout = {
                LumenLogger.i("Navigation", "Navigating to About screen")
                onOpenAbout()
            }
        )
    }
}

@Composable
private fun LumenLightsOffOverlay(
    visible: Boolean,
    reducedMotion: Boolean,
    onFinished: () -> Unit,
) {
    if (!visible) return
    if (reducedMotion) {
        LaunchedEffect(Unit) { onFinished() }
        return
    }
    val motionScheme = MaterialTheme.motionScheme
    val animProgress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        animProgress.animateTo(targetValue = 1f, animationSpec = motionScheme.slowEffectsSpec())
        onFinished()
    }
    val alpha = if (animProgress.value < 0.5f) {
        animProgress.value * 1.6f
    } else {
        (1f - animProgress.value) * 1.6f
    }.coerceIn(0f, 0.8f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = alpha))
    )
}

@Composable
private fun BoxScope.LumenFullScreenOverlays(
    activity: Activity,
    viewModel: MainViewModel,
    settings: BackupSettings,
    accounts: List<GoogleAccount>,
    selectedAccount: GoogleAccount?,
    remoteAlbums: List<GoogleAlbum>,
    readWhatsNewIds: Set<String>,
    hasUnreadWhatsNew: Boolean,
    isDemoMode: Boolean,
    reducedMotion: Boolean,
    showAboutScreen: Boolean,
    showWhatsNewScreen: Boolean,
    showDeviceFoldersScreen: Boolean,
    showAlbumsScreen: Boolean,
    onProgressUpdate: (Float) -> Unit,
    onSetAbout: (Boolean) -> Unit,
    onSetWhatsNew: (Boolean) -> Unit,
    onSetDeviceFolders: (Boolean) -> Unit,
    onSetAlbums: (Boolean) -> Unit,
) {
    val motionScheme = MaterialTheme.motionScheme
    val overlayEnter = if (reducedMotion) {
        fadeIn(animationSpec = motionScheme.defaultEffectsSpec())
    } else {
        slideInHorizontally(initialOffsetX = { it }, animationSpec = motionScheme.defaultSpatialSpec()) +
            fadeIn(animationSpec = motionScheme.defaultEffectsSpec())
    }
    val overlayExit = if (reducedMotion) {
        fadeOut(animationSpec = motionScheme.defaultEffectsSpec())
    } else {
        slideOutHorizontally(targetOffsetX = { it }, animationSpec = motionScheme.defaultSpatialSpec()) +
            fadeOut(animationSpec = motionScheme.defaultEffectsSpec())
    }
    val deviceFolders by viewModel.deviceFolders.collectAsState()
    val isDiscoveringFolders by viewModel.isDiscoveringFolders.collectAsState()
    val appCtx = activity.applicationContext

    AnimatedVisibility(visible = showAboutScreen, enter = overlayEnter, exit = overlayExit) {
        PredictiveBackScreenContainer(
            enabled = showAboutScreen && !showWhatsNewScreen,
            onProgressUpdate = onProgressUpdate,
            onDismiss = {
                onProgressUpdate(0f)
                LumenLogger.i("Navigation") { "Predictive back: Exiting About screen" }
                onSetAbout(false)
            }
        ) {
            AboutScreen(
                saveLogsEnabled = settings.saveLogsEnabled,
                onToggleSaveLogs = { viewModel.updateSaveLogs(it, activity) },
                selectedAccount = selectedAccount,
                settings = settings,
                developerModeUnlocked = settings.developerModeUnlocked,
                unlockedPrismTheme = settings.unlockedPrismTheme,
                onToggleDeveloperMode = { viewModel.updateDeveloperMode(it) },
                onUnlockPrismTheme = { viewModel.unlockPrismTheme() },
                onUnlockMatrixTheme = { viewModel.unlockMatrixTheme() },
                forcedSeason = settings.forcedSeason,
                hasUnreadWhatsNew = hasUnreadWhatsNew,
                onOpenWhatsNew = { onSetWhatsNew(true) },
                onCheckForUpdates = {
                    viewModel.checkAndShowUpdate(
                        context = appCtx,
                        forceShow = false,
                        onUpToDate = { Toast.makeText(appCtx, appCtx.getString(R.string.update_up_to_date), Toast.LENGTH_SHORT).show() },
                        onError = { Toast.makeText(appCtx, appCtx.getString(R.string.update_check_failed), Toast.LENGTH_SHORT).show() }
                    )
                },
                onForceUpdateDialog = {
                    viewModel.checkAndShowUpdate(
                        context = appCtx,
                        forceShow = true,
                        onError = { Toast.makeText(appCtx, appCtx.getString(R.string.update_check_failed), Toast.LENGTH_SHORT).show() }
                    )
                },
                onNavigateBack = {
                    onProgressUpdate(0f)
                    LumenLogger.i("Navigation") { "Back button: Exiting About screen" }
                    onSetAbout(false)
                }
            )
        }
    }

    AnimatedVisibility(visible = showWhatsNewScreen, enter = overlayEnter, exit = overlayExit) {
        PredictiveBackScreenContainer(
            enabled = showWhatsNewScreen,
            onProgressUpdate = onProgressUpdate,
            onDismiss = {
                onProgressUpdate(0f)
                LumenLogger.i("Navigation") { "Predictive back: Exiting What's New screen" }
                onSetWhatsNew(false)
            }
        ) {
            WhatsNewScreen(
                readItemIds = readWhatsNewIds,
                onMarkItemRead = { viewModel.markWhatsNewItemRead(it) },
                onMarkAllRead = { viewModel.markAllWhatsNewRead() },
                onNavigateBack = {
                    onProgressUpdate(0f)
                    LumenLogger.i("Navigation") { "Back button: Exiting What's New screen" }
                    onSetWhatsNew(false)
                }
            )
        }
    }

    AnimatedVisibility(visible = showDeviceFoldersScreen, enter = overlayEnter, exit = overlayExit) {
        PredictiveBackScreenContainer(
            enabled = showDeviceFoldersScreen && !showAlbumsScreen,
            onProgressUpdate = onProgressUpdate,
            onDismiss = {
                onProgressUpdate(0f)
                LumenLogger.i("Navigation") { "Predictive back: Exiting Device Folders screen" }
                onSetDeviceFolders(false)
            }
        ) {
            DeviceFoldersScreen(
                discoveredFolders = deviceFolders,
                isDiscovering = isDiscoveringFolders,
                configuredFolders = settings.folders,
                accounts = accounts,
                activeAccount = selectedAccount,
                remoteAlbums = remoteAlbums,
                isMockMode = isDemoMode,
                onRefresh = { viewModel.discoverDeviceFolders() },
                onBack = {
                    onProgressUpdate(0f)
                    LumenLogger.i("Navigation") { "Back button: Exiting Device Folders screen" }
                    onSetDeviceFolders(false)
                },
                onToggleDiscoveredFolder = { folder, enabled, email ->
                    viewModel.toggleDiscoveredFolder(folder, enabled, email)
                },
                onAssignAlbum = { folder, mode, customName, customNick, email ->
                    viewModel.assignAlbumToDiscoveredFolder(folder, mode, customName, customNick, email)
                },
                onAddCustomFolder = { viewModel.addFolder(it) },
                onAddAlbum = { key, nick, email -> viewModel.addAlbum(key, nick, email) },
                onOpenAlbumManager = { onSetAlbums(true) }
            )
        }
    }

    AnimatedVisibility(visible = showAlbumsScreen, enter = overlayEnter, exit = overlayExit) {
        PredictiveBackScreenContainer(
            enabled = showAlbumsScreen,
            onProgressUpdate = onProgressUpdate,
            onDismiss = {
                onProgressUpdate(0f)
                LumenLogger.i("Navigation") { "Predictive back: Exiting Album Manager screen" }
                onSetAlbums(false)
            }
        ) {
            AlbumsScreen(
                albums = remoteAlbums,
                accounts = accounts,
                activeAccount = selectedAccount,
                onBack = {
                    onProgressUpdate(0f)
                    LumenLogger.i("Navigation") { "Back button: Exiting Album Manager screen" }
                    onSetAlbums(false)
                },
                onRemoveAlbum = { album -> viewModel.removeAlbum(album) },
                onAddAlbum = { keyOrUrl, nickname, targetEmail -> viewModel.addAlbum(keyOrUrl, nickname, targetEmail) }
            )
        }
    }
}

@Composable
private fun LumenShareBatchHost(
    context: Context,
    viewModel: MainViewModel,
    batch: ShareUploadBatch,
    pendingReplacement: ShareUploadBatch?,
    accounts: List<GoogleAccount>,
    selectedAccount: GoogleAccount?,
    remoteAlbums: List<GoogleAlbum>,
    isOnline: Boolean,
    onOpenAlbumManager: () -> Unit,
    onClearShareIntentExtras: () -> Unit,
) {
    androidx.compose.runtime.key(batch.batchId) {
        var resolvedFileNames by remember(batch.batchId) { mutableStateOf<List<String>>(emptyList()) }
        LaunchedEffect(batch.batchId) {
            resolvedFileNames = withContext(Dispatchers.IO) {
                batch.uris.take(5).map { uri -> MediaFileReader.getFileNameFromUri(context, uri) }
            }
        }
        var replacementFileNames by remember(pendingReplacement?.batchId) { mutableStateOf<List<String>>(emptyList()) }
        LaunchedEffect(pendingReplacement?.batchId) {
            val replacement = pendingReplacement
            replacementFileNames = if (replacement == null) {
                emptyList()
            } else {
                withContext(Dispatchers.IO) {
                    replacement.uris.take(3).map { uri -> MediaFileReader.getFileNameFromUri(context, uri) }
                }
            }
        }

        ManualUploadDestinationDialog(
            itemCount = batch.uris.size,
            fileNames = resolvedFileNames,
            pendingReplacementCount = pendingReplacement?.uris?.size ?: 0,
            pendingReplacementNames = replacementFileNames,
            onSwitchToReplacement = {
                val nextBatch = viewModel.queuedShareReplacement.value
                if (nextBatch != null) {
                    viewModel.setIncomingShareBatch(nextBatch)
                    viewModel.setQueuedShareReplacement(null)
                }
                onClearShareIntentExtras()
            },
            onDiscardReplacement = {
                viewModel.setQueuedShareReplacement(null)
                onClearShareIntentExtras()
            },
            accounts = accounts,
            activeAccount = selectedAccount,
            remoteAlbums = remoteAlbums,
            isOnline = isOnline,
            onAddAlbum = { key, nick, email -> viewModel.addAlbum(key, nick, email) },
            onOpenAlbumManager = onOpenAlbumManager,
            onConfirmWithAccount = { targetAccount, albumMode, customName, customNickname ->
                if (viewModel.incomingShareBatch.value?.batchId == batch.batchId) {
                    viewModel.uploadSelectedUris(
                        uris = batch.uris,
                        context = context,
                        targetAlbumMode = albumMode,
                        customAlbumName = customName,
                        customAlbumNickname = customNickname,
                        targetAccount = targetAccount
                    )
                    viewModel.setIncomingShareBatch(null)
                    viewModel.setQueuedShareReplacement(null)
                    onClearShareIntentExtras()
                }
            },
            onDismiss = {
                viewModel.setIncomingShareBatch(null)
                viewModel.setQueuedShareReplacement(null)
                onClearShareIntentExtras()
            }
        )
    }
}
