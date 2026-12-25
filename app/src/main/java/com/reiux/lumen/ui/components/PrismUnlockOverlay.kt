package com.reiux.lumen.ui.components

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.reiux.lumen.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val PrismSpectrumColors: List<Color> = listOf(
    Color(0xFFFF6B8A),
    Color(0xFFFFB84D),
    Color(0xFF4CE0B3),
    Color(0xFF4DA8FF),
    Color(0xFF9B7BFF),
    Color(0xFFE879F9),
    Color(0xFFFF6B8A)
)

private val PrismWordmarkDarkColors: List<Color> = listOf(
    Color(0xFFFF7EB6),
    Color(0xFFFFC857),
    Color(0xFF4CE0B3),
    Color(0xFF5CE1E6),
    Color(0xFFB49BFF)
)

private val PrismWordmarkLightColors: List<Color> = listOf(
    Color(0xFFD62B70),
    Color(0xFFD97706),
    Color(0xFF059669),
    Color(0xFF00839B),
    Color(0xFF7C3AED)
)

private val OpticalEaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

@Composable
internal fun isPrismThemeActive(): Boolean {
    val primary = MaterialTheme.colorScheme.primary
    return primary == com.reiux.lumen.ui.theme.PrismDark.primary ||
        primary == com.reiux.lumen.ui.theme.PrismLight.primary
}

/**
 * Restrained 1dp iridescent hairline border active only when the Prism theme is applied.
 * Gently shifts when [animated] is true (e.g. active upload card) and stays static under reduced motion.
 */
@Composable
internal fun Modifier.prismLuxuryBorder(
    shape: Shape,
    animated: Boolean = false
): Modifier {
    if (!isPrismThemeActive()) return this
    val reducedMotion = rememberReducedMotion()
    val shimmerAlpha = if (animated) 0.55f else 0.36f
    val colors = remember(shimmerAlpha) {
        PrismSpectrumColors.map { it.copy(alpha = shimmerAlpha) }
    }
    val phase = if (animated && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "prismRimSheen")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 8000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "prismRimPhase"
        ).value
    } else {
        0f
    }
    val rotatedColors = remember(colors, phase) {
        val shift = (phase * (colors.size - 1)).toInt() % (colors.size - 1)
        val base = colors.dropLast(1)
        val shifted = base.drop(shift) + base.take(shift)
        shifted + shifted.first()
    }
    return this.border(BorderStroke(1.dp, Brush.sweepGradient(rotatedColors)), shape)
}

@Composable
internal fun rememberLumenWordmarkText(): AnnotatedString {
    val primary = MaterialTheme.colorScheme.primary
    val isPrismDark = primary == com.reiux.lumen.ui.theme.PrismDark.primary
    val isPrismLight = primary == com.reiux.lumen.ui.theme.PrismLight.primary
    val isMatrix = isMatrixThemeActive()
    if (isMatrix) {
        return rememberMatrixWordmarkText(primary)
    }
    return remember(isPrismDark, isPrismLight) {
        val letterColors = when {
            isPrismDark -> PrismWordmarkDarkColors
            isPrismLight -> PrismWordmarkLightColors
            else -> null
        }
        if (letterColors == null) {
            AnnotatedString("Lumen")
        } else {
            buildAnnotatedString {
                "Lumen".forEachIndexed { index, ch ->
                    withStyle(SpanStyle(color = letterColors[index % letterColors.size])) {
                        append(ch)
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberMatrixWordmarkText(primary: Color): AnnotatedString {
    val reducedMotion = rememberReducedMotion()
    val cursorAlpha = if (reducedMotion) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "matrixWordmarkCursor")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
            label = "matrixCursorBlink"
        )
        if (phase < 0.55f) 1f else 0.15f
    }
    return remember(primary, cursorAlpha) {
        buildAnnotatedString {
            withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = primary)) {
                append("LUMEN")
            }
            withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = primary.copy(alpha = cursorAlpha))) {
                append("_")
            }
        }
    }
}

internal fun presetCardBorderStroke(
    presetName: String,
    width: Dp,
    fallbackColor: Color
): BorderStroke = when {
    presetName.equals("Prism", ignoreCase = true) ->
        BorderStroke(width, Brush.sweepGradient(PrismSpectrumColors))
    presetName.equals("Matrix", ignoreCase = true) ->
        BorderStroke(width, Color(0xFF00E676).copy(alpha = 0.72f))
    presetName.equals("Christmas", ignoreCase = true) ->
        BorderStroke(width, Color(0xFFE7C87B).copy(alpha = 0.74f))
    presetName.equals("Spooky", ignoreCase = true) ->
        BorderStroke(width, Color(0xFFFF9B4A).copy(alpha = 0.72f))
    presetName.equals("New Year", ignoreCase = true) ->
        BorderStroke(
            width,
            Brush.linearGradient(listOf(Color(0xFFEBD084), Color(0xFFB5CCE8), Color(0xFFF0A6BF)))
        )
    else -> BorderStroke(width, fallbackColor)
}

/** Miniature 60-degree glass prism triangle icon with incident white ray and spectral rim. */
@Composable
internal fun MiniGlassPrismIcon(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    val strokeColor = MaterialTheme.colorScheme.onSurface
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val apex = Offset(w * 0.52f, h * 0.12f)
        val bl = Offset(w * 0.18f, h * 0.86f)
        val br = Offset(w * 0.86f, h * 0.86f)
        val tri = Path().apply {
            moveTo(apex.x, apex.y)
            lineTo(br.x, br.y)
            lineTo(bl.x, bl.y)
            close()
        }
        drawLine(
            color = strokeColor.copy(alpha = 0.75f),
            start = Offset(0f, h * 0.62f),
            end = Offset(w * 0.34f, h * 0.50f),
            strokeWidth = 1.2.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawPath(path = tri, color = strokeColor.copy(alpha = 0.12f))
        drawPath(
            path = tri,
            brush = Brush.linearGradient(PrismSpectrumColors, start = apex, end = br),
            style = Stroke(width = 1.35.dp.toPx(), join = StrokeJoin.Round)
        )
    }
}

@Composable
internal fun ApplyDialogFrostedBlur(blurRadiusPx: Int) {
    val blurEnabled = LocalBlurEffectsEnabled.current
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val radius = if (blurEnabled) blurRadiusPx.coerceIn(0, 80) else 0
            if (radius > 0) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            }
            window.attributes = window.attributes.apply { blurBehindRadius = radius }
        }
    }
}

private data class UnlockAnimState(
    val progress: Float,
    val cardAlpha: Float,
    val cardScale: Float,
    val veilAlpha: Float
)

@Composable
private fun rememberPrismUnlockAnimState(
    reducedMotion: Boolean,
    onFinish: () -> Unit
): UnlockAnimState {
    val haptic = LocalHapticFeedback.current
    val currentOnFinish by rememberUpdatedState(onFinish)
    val progress = remember { Animatable(if (reducedMotion) 0.72f else 0f) }
    val cardAlpha = remember { Animatable(0f) }
    val cardScale = remember { Animatable(if (reducedMotion) 1f else 0.92f) }
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

    LaunchedEffect(reducedMotion) {
        try { haptic.performHapticFeedback(HapticFeedbackType.LongPress) } catch (_: Exception) {}
        if (reducedMotion) {
            cardAlpha.animateTo(1f, tween(220))
            delay(1600L)
            cardAlpha.animateTo(0f, tween(240))
            currentOnFinish()
            return@LaunchedEffect
        }
        val cardJob = launch {
            delay(950L)
            launch { cardAlpha.animateTo(1f, tween(260, easing = OpticalEaseOut)) }
            cardScale.animateTo(1f, spatialSpec)
            delay(1300L)
            launch { cardScale.animateTo(0.96f, tween(280, easing = OpticalEaseOut)) }
            cardAlpha.animateTo(0f, tween(280, easing = OpticalEaseOut))
        }
        progress.animateTo(1f, tween(durationMillis = 2850, easing = LinearEasing))
        cardJob.join()
        currentOnFinish()
    }

    val p = progress.value
    return UnlockAnimState(p, cardAlpha.value, cardScale.value, computeVeilEnvelope(p, reducedMotion, cardAlpha.value))
}

@Composable
fun PrismUnlockOverlay(
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberReducedMotion()
    val currentOnFinish by rememberUpdatedState(onFinish)
    val anim = rememberPrismUnlockAnimState(reducedMotion = reducedMotion, onFinish = currentOnFinish)

    Dialog(
        onDismissRequest = { currentOnFinish() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        ApplyDialogFrostedBlur(blurRadiusPx = (52f * anim.veilAlpha).toInt())
        Box(
            modifier = modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { currentOnFinish() }
                ),
            contentAlignment = Alignment.Center
        ) {
            PrismOpticalCanvas(progress = anim.progress, veilAlpha = anim.veilAlpha, reducedMotion = reducedMotion)
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxSize()) {
                Spacer(modifier = Modifier.weight(1.35f))
                PrismUnlockBannerCard(alpha = anim.cardAlpha, scale = anim.cardScale)
                Spacer(modifier = Modifier.weight(0.65f))
            }
        }
    }
}

private fun computeVeilEnvelope(p: Float, reducedMotion: Boolean, cardAlpha: Float): Float {
    if (reducedMotion) return cardAlpha
    return when {
        p < 0.10f -> OpticalEaseOut.transform((p / 0.10f).coerceIn(0f, 1f))
        p < 0.84f -> 1f
        else -> (1f - ((p - 0.84f) / 0.16f)).coerceIn(0f, 1f)
    }
}

@Composable
private fun PrismOpticalCanvas(
    progress: Float,
    veilAlpha: Float,
    reducedMotion: Boolean
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val sidePx = (minOf(size.width, size.height) * 0.36f).coerceIn(112.dp.toPx(), 168.dp.toPx())
        val prismCenter = Offset(size.width * 0.50f, size.height * 0.43f)
        val geom = computePrismGeometry(prismCenter, sidePx)

        val beamProgress = if (reducedMotion) 1f else OpticalEaseOut.transform(((progress - 0.08f) / 0.18f).coerceIn(0f, 1f))
        val internalProgress = if (reducedMotion) 1f else OpticalEaseOut.transform(((progress - 0.22f) / 0.13f).coerceIn(0f, 1f))
        val fanProgress = if (reducedMotion) 1f else OpticalEaseOut.transform(((progress - 0.31f) / 0.24f).coerceIn(0f, 1f))
        val prismAlpha = if (reducedMotion) veilAlpha else OpticalEaseOut.transform((progress / 0.14f).coerceIn(0f, 1f)) * veilAlpha

        drawDarkroomBackdropAndSpill(geom = geom, veilAlpha = veilAlpha, dispersionProgress = fanProgress * veilAlpha)
        drawIncidentWhiteBeam(geom = geom, beamProgress = beamProgress, fadeAlpha = veilAlpha)
        drawRefractedSpectrumFan(geom = geom, fanProgress = fanProgress, fadeAlpha = veilAlpha)
        drawCrystalPrismBody(geom = geom, prismAlpha = prismAlpha, dispersionProgress = fanProgress)
        drawInternalDispersionWedge(geom = geom, internalProgress = internalProgress, fadeAlpha = veilAlpha)
    }
}

@Composable
private fun PrismUnlockBannerCard(
    alpha: Float,
    scale: Float
) {
    if (alpha <= 0.01f) return
    val spectrumBrush = remember { Brush.sweepGradient(PrismSpectrumColors) }
    Surface(
        modifier = Modifier
            .padding(horizontal = 28.dp)
            .graphicsLayer {
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
            },
        shape = RoundedCornerShape(26.dp),
        color = Color(0xFF141620).copy(alpha = 0.90f),
        border = BorderStroke(1.35.dp, spectrumBrush),
        tonalElevation = 8.dp,
        shadowElevation = 16.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MiniGlassPrismIcon(size = 28.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.toast_unlocked_prism),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF6F8FF)
                )
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = stringResource(R.string.prism_unlock_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFB7C0D6)
                )
            }
        }
    }
}
