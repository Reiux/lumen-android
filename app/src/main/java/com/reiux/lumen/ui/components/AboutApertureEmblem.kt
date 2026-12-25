package com.reiux.lumen.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.reiux.lumen.util.Season
import kotlinx.coroutines.delay
import kotlin.math.sin

private const val OVERDRIVE_DURATION_MS = 10_000L
private const val TAP_MAX_DURATION_MS = 280L

// Dense 10s accelerating haptic schedule (ms): quick singles -> doubles -> triples -> tight crescendo
private val OVERDRIVE_HAPTIC_SCHEDULE_MS = longArrayOf(
    180L, 620L, 1020L, 1380L, 1700L,
    2020L, 2140L,
    2580L, 2695L,
    3100L, 3210L,
    3590L, 3695L,
    4040L, 4140L,
    4460L, 4560L, 4660L,
    5020L, 5115L, 5210L,
    5540L, 5630L, 5720L,
    6020L, 6105L, 6190L,
    6460L, 6540L, 6620L,
    6900L, 6980L, 7060L, 7140L, 7215L, 7290L, 7365L, 7435L, 7505L, 7575L,
    7640L, 7705L, 7770L, 7830L, 7890L, 7950L, 8005L, 8060L, 8115L, 8170L,
    8220L, 8270L, 8320L, 8370L, 8415L, 8460L, 8505L, 8550L, 8595L, 8640L,
    8680L, 8720L, 8760L, 8800L, 8840L, 8880L, 8920L, 8960L, 9000L, 9040L,
    9080L, 9120L, 9160L, 9200L, 9240L, 9280L, 9320L, 9360L, 9400L, 9440L,
    9480L, 9520L, 9555L, 9590L, 9625L, 9660L, 9695L, 9730L, 9765L, 9800L,
    9835L, 9870L, 9905L, 9940L
)

@Composable
internal fun AboutApertureEmblem(
    developerModeUnlocked: Boolean,
    activeSeason: Season,
    onTapBrand: () -> Unit,
    onOverdriveComplete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotion()
    val holdSlopPx = with(LocalDensity.current) { 48.dp.toPx() }
    val currentOnTap by rememberUpdatedState(onTapBrand)
    var manualRotation by remember { mutableFloatStateOf(0f) }
    var isHolding by remember { mutableStateOf(false) }

    val chargeProgress = rememberApertureChargeProgress(
        isHolding = isHolding,
        reducedMotion = reducedMotion,
        onSpinStep = { manualRotation += it },
        onOverdriveComplete = {
            isHolding = false
            onOverdriveComplete()
        }
    )
    val animatedRotation by animateFloatAsState(
        targetValue = manualRotation + (if (developerModeUnlocked) 360f else 0f),
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "logoDevRotation"
    )

    Box(
        modifier = modifier
            .size(138.dp)
            .graphicsLayer { translationX = computeOverdriveTremorX(chargeProgress, reducedMotion) }
            .pointerInput(holdSlopPx) {
                detectScrollSafeHoldOrTap(
                    holdSlopPx = holdSlopPx,
                    onHoldChange = { isHolding = it },
                    onQuickTap = {
                        manualRotation += 360f
                        currentOnTap()
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        ApertureEmblemBackdrop(rotationZ = animatedRotation * 0.15f)
        ApertureOverdriveGlow(progress = chargeProgress)
        DynamicLumenIcon(size = 96.dp, rotationAngle = animatedRotation, activeSeason = activeSeason)
    }
}

private fun computeOverdriveTremorX(chargeProgress: Float, reducedMotion: Boolean): Float {
    if (reducedMotion || chargeProgress <= 0.78f) return 0f
    val intensity = ((chargeProgress - 0.78f) / 0.22f) * 2.5f
    return sin(chargeProgress * 160f) * intensity
}

@Composable
private fun ApertureEmblemBackdrop(rotationZ: Float) {
    val backdropShape = MaterialShapes.SoftBurst.toShape()
    val backdropColor = if (isPrismThemeActive() || isMatrixThemeActive() || isHardenedThemeActive()) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    }
    Surface(
        modifier = Modifier
            .size(124.dp)
            .graphicsLayer { this.rotationZ = rotationZ }
            .prismLuxuryBorder(backdropShape, animated = false)
            .matrixTerminalBorder(backdropShape, emphasized = true)
            .seasonalAccentBorder(backdropShape, emphasized = true)
            .hardenedVaultBorder(backdropShape, emphasized = true),
        shape = backdropShape,
        color = backdropColor
    ) {}
}

private suspend fun PointerInputScope.detectScrollSafeHoldOrTap(
    holdSlopPx: Float,
    onHoldChange: (Boolean) -> Unit,
    onQuickTap: () -> Unit
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val downTime = System.currentTimeMillis()
        val downPos = down.position
        onHoldChange(true)
        var cancelledByDrag = false
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) {
                change.consume()
                break
            }
            if ((change.position - downPos).getDistance() > holdSlopPx) {
                cancelledByDrag = true
                break
            }
            if (System.currentTimeMillis() - downTime > 120L) {
                change.consume()
            }
        }
        onHoldChange(false)
        if (!cancelledByDrag && (System.currentTimeMillis() - downTime) < TAP_MAX_DURATION_MS) {
            onQuickTap()
        }
    }
}

@Composable
private fun rememberApertureChargeProgress(
    isHolding: Boolean,
    reducedMotion: Boolean,
    onSpinStep: (Float) -> Unit,
    onOverdriveComplete: () -> Unit
): Float {
    val view = LocalView.current
    val currentOnSpin by rememberUpdatedState(onSpinStep)
    val currentOnComplete by rememberUpdatedState(onOverdriveComplete)
    val chargeProgress = remember { Animatable(0f) }

    LaunchedEffect(isHolding) {
        if (!isHolding) {
            if (chargeProgress.value > 0f) chargeProgress.animateTo(0f, tween(260, easing = LinearEasing))
            return@LaunchedEffect
        }
        val completed = runApertureOverdriveLoop(
            isStillHolding = { isHolding },
            chargeProgress = chargeProgress,
            view = view,
            onSpinStep = { delta -> if (!reducedMotion) currentOnSpin(delta) }
        )
        if (completed) {
            chargeProgress.snapTo(0f)
            currentOnComplete()
        }
    }
    return chargeProgress.value
}

private suspend fun runApertureOverdriveLoop(
    isStillHolding: () -> Boolean,
    chargeProgress: Animatable<Float, AnimationVector1D>,
    view: View,
    onSpinStep: (Float) -> Unit
): Boolean {
    val startTime = System.currentTimeMillis()
    var scheduleIdx = 0
    while (isStillHolding()) {
        delay(16L)
        val elapsed = System.currentTimeMillis() - startTime
        val progress = (elapsed.toFloat() / OVERDRIVE_DURATION_MS.toFloat()).coerceIn(0f, 1f)
        chargeProgress.snapTo(progress)
        val speedFactor = 1f + (progress * progress) * 11f
        onSpinStep(5.2f * speedFactor)
        while (scheduleIdx < OVERDRIVE_HAPTIC_SCHEDULE_MS.size && elapsed >= OVERDRIVE_HAPTIC_SCHEDULE_MS[scheduleIdx]) {
            fireEscalatingHaptic(view, progress)
            scheduleIdx++
        }
        if (progress >= 1f) {
            fireClimaxHaptic(view)
            return true
        }
    }
    return false
}

private fun fireEscalatingHaptic(view: View, progress: Float) {
    val constant = when {
        progress < 0.35f -> HapticFeedbackConstants.CLOCK_TICK
        progress < 0.65f -> HapticFeedbackConstants.KEYBOARD_TAP
        else -> HapticFeedbackConstants.CONTEXT_CLICK
    }
    try {
        view.performHapticFeedback(constant)
    } catch (_: Exception) {}
}

private fun fireClimaxHaptic(view: View) {
    val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        HapticFeedbackConstants.CONFIRM
    } else {
        HapticFeedbackConstants.LONG_PRESS
    }
    try {
        view.performHapticFeedback(constant)
    } catch (_: Exception) {}
}

@Composable
private fun ApertureOverdriveGlow(progress: Float) {
    if (progress <= 0.60f) return
    val coreGlow = ((progress - 0.60f) / 0.40f).coerceIn(0f, 1f) * 0.46f
    Canvas(modifier = Modifier.size(138.dp)) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = coreGlow), Color.Transparent),
                center = center,
                radius = size.minDimension * 0.52f
            ),
            radius = size.minDimension * 0.52f,
            center = center
        )
    }
}
