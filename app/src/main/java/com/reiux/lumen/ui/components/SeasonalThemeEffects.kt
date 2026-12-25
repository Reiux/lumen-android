package com.reiux.lumen.ui.components

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.reiux.lumen.R
import com.reiux.lumen.ui.theme.NewYrDark
import com.reiux.lumen.ui.theme.NewYrLight
import com.reiux.lumen.ui.theme.SpookyDark
import com.reiux.lumen.ui.theme.SpookyLight
import com.reiux.lumen.ui.theme.XmasDark
import com.reiux.lumen.ui.theme.XmasLight
import com.reiux.lumen.util.EasterEggsManager
import com.reiux.lumen.util.Season
import com.reiux.lumen.util.TrustedClock
import kotlinx.coroutines.launch

@Composable
internal fun activeSeasonalTheme(): Season = when (MaterialTheme.colorScheme.primary) {
    XmasDark.primary, XmasLight.primary -> Season.CHRISTMAS
    SpookyDark.primary, SpookyLight.primary -> Season.HALLOWEEN
    NewYrDark.primary, NewYrLight.primary -> Season.NEW_YEAR
    else -> Season.NONE
}

/**
 * Restrained 1dp signature hairline border active only when a seasonal theme is applied:
 * warm champagne gold (Christmas), lantern amber (Spooky), or champagne-to-silver (New Year).
 */
@Composable
internal fun Modifier.seasonalAccentBorder(
    shape: Shape,
    emphasized: Boolean = false
): Modifier {
    val season = activeSeasonalTheme()
    if (season == Season.NONE) return this
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val stroke = remember(season, isDark, emphasized) {
        buildSeasonalCardStroke(season, isDark, emphasized)
    }
    return this.border(stroke, shape)
}

private fun buildSeasonalCardStroke(season: Season, isDark: Boolean, emphasized: Boolean): BorderStroke {
    val alpha = if (emphasized) 0.54f else 0.34f
    val (primary, secondary) = seasonalBorderColors(season, isDark) ?: return BorderStroke(0.dp, Color.Transparent)
    return if (secondary == null) {
        BorderStroke(1.dp, primary.copy(alpha = alpha))
    } else {
        BorderStroke(
            1.dp,
            Brush.linearGradient(listOf(primary.copy(alpha = alpha), secondary.copy(alpha = alpha * 0.85f)))
        )
    }
}

private fun seasonalBorderColors(season: Season, isDark: Boolean): Pair<Color, Color?>? = when (season) {
    Season.CHRISTMAS -> (if (isDark) Color(0xFFE7C87B) else Color(0xFF8C6A24)) to null
    Season.HALLOWEEN -> (if (isDark) Color(0xFFFF9B4A) else Color(0xFFB35312)) to null
    Season.NEW_YEAR -> {
        val gold = if (isDark) Color(0xFFEBD084) else Color(0xFF8A671F)
        val silver = if (isDark) Color(0xFFB5CCE8) else Color(0xFF47607E)
        gold to silver
    }
    Season.NONE -> null
}

@Composable
internal fun SeasonalUnlockAutoTrigger(
    context: Context,
    activeSeason: Season,
    hasCompletedOnboarding: Boolean,
    isMockMode: Boolean,
    onUnlockReady: (Season) -> Unit
) {
    val verifiedEpochMs by TrustedClock.verifiedEpochMs.collectAsState()
    val currentOnUnlock by rememberUpdatedState(onUnlockReady)
    LaunchedEffect(activeSeason, verifiedEpochMs, hasCompletedOnboarding, isMockMode) {
        if (!hasCompletedOnboarding || isMockMode || activeSeason == Season.NONE) return@LaunchedEffect
        val unlocked = EasterEggsManager.consumeSeasonalUnlockForOverlay(context, activeSeason)
        if (unlocked != null) currentOnUnlock(unlocked)
    }
}

@Immutable
private data class SeasonalUnlockSpec(
    val season: Season,
    val presetName: String,
    val titleRes: Int,
    val bodyRes: Int,
    val cardBg: Color,
    val veilCenter: Color,
    val veilEdge: Color,
    val glowColor: Color,
    val borderBrush: Brush,
    val accentColor: Color,
    val onAccentColor: Color,
    val blade1: Color,
    val blade2: Color,
    val blade3: Color,
    val blade4: Color,
    val bladeCenter: Color,
    val swatch1: Color,
    val swatch2: Color,
    val swatch3: Color
)

private fun buildSeasonalUnlockSpec(season: Season): SeasonalUnlockSpec = when (season) {
    Season.CHRISTMAS -> ChristmasUnlockSpec
    Season.HALLOWEEN -> HalloweenUnlockSpec
    else -> NewYearUnlockSpec
}

private val ChristmasUnlockSpec = SeasonalUnlockSpec(
    season = Season.CHRISTMAS,
    presetName = "Christmas",
    titleRes = R.string.seasonal_unlock_title_christmas,
    bodyRes = R.string.seasonal_unlock_body_christmas,
    cardBg = Color(0xFF101914).copy(alpha = 0.94f),
    veilCenter = Color(0xFF0A140F),
    veilEdge = Color(0xFF050907),
    glowColor = Color(0xFFE7C87B),
    borderBrush = Brush.linearGradient(listOf(Color(0xFFE7C87B), Color(0xFF7FD1AE), Color(0xFFFF8A9B))),
    accentColor = Color(0xFFE7C87B),
    onAccentColor = Color(0xFF2B1E00),
    blade1 = Color(0xFFFF8A9B),
    blade2 = Color(0xFF7FD1AE),
    blade3 = Color(0xFFE7C87B),
    blade4 = Color(0xFFD7EBF2),
    bladeCenter = Color(0xFFFFF8EB),
    swatch1 = Color(0xFFC43B4E),
    swatch2 = Color(0xFF2A7A58),
    swatch3 = Color(0xFFE7C87B)
)

private val HalloweenUnlockSpec = SeasonalUnlockSpec(
    season = Season.HALLOWEEN,
    presetName = "Spooky",
    titleRes = R.string.seasonal_unlock_title_halloween,
    bodyRes = R.string.seasonal_unlock_body_halloween,
    cardBg = Color(0xFF16101F).copy(alpha = 0.94f),
    veilCenter = Color(0xFF120B1C),
    veilEdge = Color(0xFF06040A),
    glowColor = Color(0xFFFF9B4A),
    borderBrush = Brush.linearGradient(listOf(Color(0xFFFF9B4A), Color(0xFFCBB2F2), Color(0xFF7EDBBF))),
    accentColor = Color(0xFFFF9B4A),
    onAccentColor = Color(0xFF3A1600),
    blade1 = Color(0xFFFF9B4A),
    blade2 = Color(0xFFCBB2F2),
    blade3 = Color(0xFF7EDBBF),
    blade4 = Color(0xFF7D6CA8),
    bladeCenter = Color(0xFFFFF0D8),
    swatch1 = Color(0xFFFF9B4A),
    swatch2 = Color(0xFF9F7CE0),
    swatch3 = Color(0xFF7EDBBF)
)

private val NewYearUnlockSpec = SeasonalUnlockSpec(
    season = Season.NEW_YEAR,
    presetName = "New Year",
    titleRes = R.string.seasonal_unlock_title_new_year,
    bodyRes = R.string.seasonal_unlock_body_new_year,
    cardBg = Color(0xFF101624).copy(alpha = 0.94f),
    veilCenter = Color(0xFF0A1120),
    veilEdge = Color(0xFF050810),
    glowColor = Color(0xFFEBD084),
    borderBrush = Brush.linearGradient(listOf(Color(0xFFEBD084), Color(0xFFB5CCE8), Color(0xFFF0A6BF))),
    accentColor = Color(0xFFEBD084),
    onAccentColor = Color(0xFF2B1D00),
    blade1 = Color(0xFFEBD084),
    blade2 = Color(0xFFB5CCE8),
    blade3 = Color(0xFFF0A6BF),
    blade4 = Color(0xFFE3E8F2),
    bladeCenter = Color(0xFFFFFAEC),
    swatch1 = Color(0xFFEBD084),
    swatch2 = Color(0xFFB5CCE8),
    swatch3 = Color(0xFFF0A6BF)
)

@Composable
fun SeasonalUnlockOverlay(
    season: Season,
    onApplyTheme: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (season == Season.NONE) return
    val spec = remember(season) { buildSeasonalUnlockSpec(season) }
    val reducedMotion = rememberReducedMotion()
    val haptic = LocalHapticFeedback.current
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val veilAlpha = remember { Animatable(0f) }
    val cardScale = remember { Animatable(if (reducedMotion) 1f else 0.93f) }

    LaunchedEffect(season, reducedMotion) {
        try { haptic.performHapticFeedback(HapticFeedbackType.LongPress) } catch (_: Exception) {}
        launch { veilAlpha.animateTo(1f, tween(if (reducedMotion) 180 else 280)) }
        if (!reducedMotion) {
            cardScale.animateTo(1f, spatialSpec)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        ApplyDialogFrostedBlur(blurRadiusPx = (44f * veilAlpha.value).toInt())
        Box(
            modifier = modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
            SeasonalUnlockBackdrop(spec = spec, veilAlpha = veilAlpha.value, reducedMotion = reducedMotion)
            SeasonalUnlockCard(
                spec = spec,
                alpha = veilAlpha.value,
                scale = cardScale.value,
                onApply = { onApplyTheme(spec.presetName) },
                onDismiss = onDismiss
            )
        }
    }
}

@Composable
private fun SeasonalUnlockBackdrop(
    spec: SeasonalUnlockSpec,
    veilAlpha: Float,
    reducedMotion: Boolean
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.48f)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        spec.veilCenter.copy(alpha = veilAlpha * 0.72f),
                        spec.veilEdge.copy(alpha = veilAlpha * 0.90f)
                    ),
                    center = center,
                    radius = maxOf(size.width, size.height) * 0.75f
                )
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(spec.glowColor.copy(alpha = veilAlpha * 0.16f), Color.Transparent),
                    center = center,
                    radius = size.minDimension * 0.52f
                ),
                radius = size.minDimension * 0.52f,
                center = center
            )
        }
        if (!reducedMotion) {
            when (spec.season) {
                Season.CHRISTMAS -> FallingSnowOverlay(enabled = true)
                Season.HALLOWEEN -> FlyingBatOverlay(enabled = true)
                Season.NEW_YEAR -> NewYearSparkleOverlay(enabled = true)
                Season.NONE -> Unit
            }
        }
    }
}

@Composable
private fun SeasonalUnlockCard(
    spec: SeasonalUnlockSpec,
    alpha: Float,
    scale: Float,
    onApply: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier
            .padding(horizontal = 28.dp)
            .fillMaxWidth()
            .graphicsLayer {
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            ),
        shape = RoundedCornerShape(28.dp),
        color = spec.cardBg,
        border = BorderStroke(1.25.dp, spec.borderBrush),
        tonalElevation = 8.dp,
        shadowElevation = 18.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SeasonalUnlockEmblem(spec = spec)
            Spacer(modifier = Modifier.height(14.dp))
            SeasonalSwatchRow(spec = spec)
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(spec.titleRes),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFF6F7FB),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(spec.bodyRes),
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFC2C8D6),
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(20.dp))
            SeasonalUnlockActions(spec = spec, onApply = onApply, onDismiss = onDismiss)
        }
    }
}

@Composable
private fun SeasonalUnlockEmblem(spec: SeasonalUnlockSpec) {
    Box(
        modifier = Modifier
            .size(76.dp)
            .clip(CircleShape)
            .background(spec.glowColor.copy(alpha = 0.12f))
            .border(1.dp, spec.glowColor.copy(alpha = 0.34f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        DynamicLumenIcon(
            size = 56.dp,
            blade1Color = spec.blade1,
            blade2Color = spec.blade2,
            blade3Color = spec.blade3,
            blade4Color = spec.blade4,
            centerColor = spec.bladeCenter
        )
    }
}

@Composable
private fun SeasonalSwatchRow(spec: SeasonalUnlockSpec) {
    Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
        for (swatch in listOf(spec.swatch1, spec.swatch2, spec.swatch3)) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .border(1.5.dp, spec.cardBg, CircleShape)
                    .background(swatch)
            )
        }
    }
}

@Composable
private fun SeasonalUnlockActions(
    spec: SeasonalUnlockSpec,
    onApply: () -> Unit,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = onDismiss,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            Text(
                text = stringResource(R.string.seasonal_unlock_keep),
                color = Color(0xFFC2C8D6),
                fontWeight = FontWeight.Medium
            )
        }
        Button(
            onClick = onApply,
            modifier = Modifier.weight(1.25f),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = spec.accentColor,
                contentColor = spec.onAccentColor
            ),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            Text(
                text = stringResource(R.string.seasonal_unlock_apply),
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
