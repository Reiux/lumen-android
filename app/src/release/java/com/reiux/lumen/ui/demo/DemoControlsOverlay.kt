package com.reiux.lumen.ui.demo

import android.content.Context
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import com.reiux.lumen.ui.MainViewModel
import com.reiux.lumen.util.Season

@Suppress("UnusedParameter")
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
    // No-op in release builds; Mock/Showcase controls are excluded from release APKs.
}
